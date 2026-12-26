package app.bysmuth.spotify

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The browser comes back here after signing in, and the app takes over again. */
class SignedInActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Account.answer.value = intent?.data
        packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        finish()
    }
}

/**
 * The listener's permission to use their Spotify account. Signing in happens on Spotify's own page in the browser, so
 * Bysmuth never sees a password. What comes back is a key, kept encrypted on this device and left out of backups.
 */
class Account(private val context: Context) {
    private val kept = File(context.noBackupFilesDir, "spotify")
    private val asked = File(context.noBackupFilesDir, "spotify-asked")            // the open question to the browser; the app may be closed meanwhile
    private val one = Mutex()
    private var keys: JSONObject? = null                                          // read when first needed: unlocking takes a moment
    private val _signedIn = MutableStateFlow(kept.exists())

    val signedIn: StateFlow<Boolean> = _signedIn

    /** Spotify's page that asks the listener for permission. */
    fun question(): Intent {
        val verifier = random(64)
        val state = random(16)
        write(asked, JSONObject().put("verifier", verifier).put("state", state))
        val page = "https://accounts.spotify.com/authorize".toUri().buildUpon()
            .appendQueryParameter("client_id", BuildConfig.CLIENT_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", RETURN)
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge(verifier)).build()
        // the extra asks the browser for a small window of its own instead of a tab among the others
        return Intent(Intent.ACTION_VIEW, page).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
    }

    /** False when the listener said no. Anyone can send an address to this app, so only the answer to our own question counts. */
    suspend fun finish(answer: Uri): Boolean = one.withLock {
        val open = withContext(Dispatchers.IO) { read(asked) }
        if (open == null || answer.getQueryParameter("state") != open.getString("state")) throw Trouble(Trouble.Kind.Other, "answer to another question")
        asked.delete()
        val code = answer.getQueryParameter("code") ?: return false
        keep(ask("grant_type" to "authorization_code", "code" to code, "redirect_uri" to RETURN, "client_id" to BuildConfig.CLIENT_ID, "code_verifier" to open.getString("verifier")))
        true
    }

    /** A key that works for the next minutes. [stale] is one that was just refused. */
    suspend fun key(stale: String? = null): String = one.withLock {
        val now = keys ?: withContext(Dispatchers.IO) { read(kept) }?.also { keys = it }
        if (now == null) { forget(); throw Trouble(Trouble.Kind.SignedOut) }
        val key = now.getString("access")
        if (key != stale && System.currentTimeMillis() < now.getLong("until")) return key
        try {
            keep(ask("grant_type" to "refresh_token", "refresh_token" to now.getString("refresh"), "client_id" to BuildConfig.CLIENT_ID))
        } catch (t: Trouble) {
            if (t.kind == Trouble.Kind.SignedOut) forget()                             // Spotify ends every permission after six months
            throw t
        }
        keys!!.getString("access")
    }

    fun forget() {
        keys = null
        kept.delete(); asked.delete()
        _signedIn.value = false
    }

    private suspend fun ask(vararg form: Pair<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val (code, text) = Web.send("https://accounts.spotify.com/api/token", form.joinToString("&") { (k, v) -> "$k=${Uri.encode(v)}" })
        when {
            code == 200 && "access_token" in text -> JSONObject(text)
            code == 400 && "invalid_grant" in text -> throw Trouble(Trouble.Kind.SignedOut, text)
            else -> throw Trouble(if (code == 429 || code >= 500) Trouble.Kind.Busy else Trouble.Kind.Refused, "$code $text")
        }
    }

    private suspend fun keep(new: JSONObject) {
        val k = JSONObject()
            .put("access", new.getString("access_token"))
            .put("refresh", new.optString("refresh_token").ifEmpty { keys?.optString("refresh").orEmpty() })     // the old one stays valid when none is sent
            .put("until", System.currentTimeMillis() + (new.optLong("expires_in", 3600) - 60) * 1000)
        withContext(Dispatchers.IO) { write(kept, k) }
        keys = k
        _signedIn.value = true
    }

    private fun write(f: File, o: JSONObject) {
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, lock()) }
        f.writeBytes(c.iv + c.doFinal(o.toString().toByteArray()))
    }

    private fun read(f: File): JSONObject? = try {
        val b = f.takeIf { it.exists() }?.readBytes()
        b?.let { JSONObject(String(Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, lock(), GCMParameterSpec(128, it, 0, 12)) }.doFinal(it, 12, it.size - 12))) }
    } catch (_: Exception) { f.delete(); null }                                        // unreadable means signing in again, nothing worse

    private fun lock(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("spotify", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("spotify", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    companion object {
        const val RETURN = "bysmuth://callback"
        /** Control the Spotify app, start a list of songs in it, and read the listener's playlists and library. Nothing else is asked for. */
        const val SCOPES = "app-remote-control user-modify-playback-state playlist-read-private playlist-read-collaborative user-library-read"
        private const val CIPHER = "AES/GCM/NoPadding"
        /** What the browser brought back, until the app has looked at it. */
        val answer = MutableStateFlow<Uri?>(null)
        val registered get() = BuildConfig.CLIENT_ID.isNotEmpty()

        private fun random(bytes: Int) = encode(ByteArray(bytes).also { SecureRandom().nextBytes(it) })
        private fun challenge(verifier: String) = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        private fun encode(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }
}
