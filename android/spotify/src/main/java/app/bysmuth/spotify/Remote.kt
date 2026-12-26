package app.bysmuth.spotify

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.Image
import com.spotify.protocol.types.ImageUri
import com.spotify.protocol.types.PlayerRestrictions
import com.spotify.protocol.types.PlayerState
import com.spotify.protocol.types.Repeat
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** What the Spotify app is playing. */
data class Now(
    val track: Track,
    val albumUri: String,
    val art: String?,                       // Spotify's own name for the cover, see [Remote.cover]
    val playing: Boolean,
    private val position: Long,
    private val since: Long,
    private val speed: Float,
    val shuffle: Boolean,
    val repeat: Int,                        // 0 off, 1 this track, 2 everything
    val can: Can,
) {
    val positionMs: Long get() = (if (playing) position + ((SystemClock.elapsedRealtime() - since) * speed).toLong() else position).coerceIn(0, track.durationMs.coerceAtLeast(0))
}

/** What this account may do with the current track. Spotify wants everything else switched off. */
data class Can(val next: Boolean, val previous: Boolean, val seek: Boolean, val shuffle: Boolean, val repeatAll: Boolean, val repeatOne: Boolean)

/** Controls the Spotify app on this device. Spotify plays the music itself; only commands and titles pass through here. Main thread only. */
class Remote(private val context: Context) {
    enum class Link { Off, Joining, On }
    enum class Why { NoApp, LoggedOut, NotAllowed, Rejected, OfflineMode, TooOld, NoAnswer, Lost }

    private val main = Handler(Looper.getMainLooper())
    private var app: SpotifyAppRemote? = null
    private var attempt = 0                  // answers to an earlier attempt are ignored
    private var retried = false

    private val _link = MutableStateFlow(Link.Off)
    private val _why = MutableStateFlow<Why?>(null)
    private val _now = MutableStateFlow<Now?>(null)
    private val _saved = MutableStateFlow<Boolean?>(null)
    private val _refused = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val link: StateFlow<Link> = _link
    /** Why there is no connection, when there should be one. */
    val why: StateFlow<Why?> = _why
    val now: StateFlow<Now?> = _now
    /** Whether the current track is among the liked songs. null while unknown, or when it can't be saved. */
    val saved: StateFlow<Boolean?> = _saved
    /** Commands that Spotify turned down. */
    val refused: SharedFlow<String> = _refused

    val installed get() = SpotifyAppRemote.isSpotifyInstalled(context)

    fun join() {
        if (_link.value != Link.Off) return
        if (!installed) { _why.value = Why.NoApp; return }
        val mine = ++attempt
        _link.value = Link.Joining
        main.postDelayed({ if (mine == attempt && _link.value == Link.Joining) fail(Why.NoAnswer) }, 12_000)       // on some phones Spotify's library never answers at all
        val how = ConnectionParams.Builder(BuildConfig.CLIENT_ID).setRedirectUri(Account.RETURN).showAuthView(false).build()
        SpotifyAppRemote.connect(context, how, object : Connector.ConnectionListener {
            override fun onConnected(remote: SpotifyAppRemote) {
                if (mine != attempt) return SpotifyAppRemote.disconnect(remote)
                app = remote
                retried = false
                _why.value = null
                _link.value = Link.On
                remote.playerApi.subscribeToPlayerState().setEventCallback { if (mine == attempt) take(it) }.setErrorCallback { Log.w(TAG, "player state", it) }
            }

            override fun onFailure(error: Throwable) {
                if (mine != attempt) return
                Log.w(TAG, "no connection", error)
                fail(when (error) {
                    is CouldNotFindSpotifyApp -> Why.NoApp
                    is NotLoggedInException -> Why.LoggedOut
                    is UserNotAuthorizedException -> Why.NotAllowed
                    is AuthenticationFailedException -> Why.Rejected
                    is OfflineModeException -> Why.OfflineMode
                    is UnsupportedFeatureVersionException -> Why.TooOld
                    // some phones don't let one app start another in the background, so once Spotify is closed only the listener can open it
                    else -> if (_link.value == Link.On || !retried) Why.Lost else Why.NoAnswer
                })
            }
        })
    }

    fun leave() {
        attempt++
        app?.let(SpotifyAppRemote::disconnect)
        app = null
        _link.value = Link.Off
    }

    /** Forgets what was on screen as well, for when the listener disconnects their account. */
    fun forget() { leave(); _now.value = null; _saved.value = null; _why.value = null }

    private fun fail(why: Why) {
        leave()
        _why.value = why
        if (why == Why.Lost && !retried) { retried = true; val mine = attempt; main.postDelayed({ if (mine == attempt) join() }, 900) }      // Spotify was closed or restarted
    }

    private fun take(s: PlayerState) {
        val t = s.track ?: run { _now.value = null; _saved.value = null; return }
        val new = t.uri != _now.value?.track?.uri
        val may = s.playbackRestrictions ?: PlayerRestrictions.DEFAULT
        _now.value = Now(
            Track(t.uri, t.name.orEmpty(), t.artists?.mapNotNull { it.name }?.joinToString(", ").orEmpty().ifEmpty { t.artist?.name.orEmpty() }, t.album?.name.orEmpty(), t.imageUri?.raw?.takeIf { it.startsWith("spotify:image:") }?.let { "https://i.scdn.co/image/" + it.substringAfterLast(':') }, t.duration, lead = t.artist?.name.orEmpty(),
                artists = (t.artists ?: listOfNotNull(t.artist)).mapNotNull { a -> Artist(a.uri?.takeIf { it.startsWith("spotify:artist:") } ?: return@mapNotNull null, a.name ?: return@mapNotNull null) }),
            t.album?.uri.orEmpty(), t.imageUri?.raw, !s.isPaused, s.playbackPosition, SystemClock.elapsedRealtime(), s.playbackSpeed.takeIf { it > 0 } ?: 1f,
            s.playbackOptions?.isShuffling == true, s.playbackOptions?.repeatMode ?: Repeat.OFF,
            Can(may.canSkipNext, may.canSkipPrev, may.canSeek, may.canToggleShuffle, may.canRepeatContext, may.canRepeatTrack),
        )
        if (new) { _saved.value = null; askSaved(t.uri) }
    }

    private fun askSaved(uri: String) {
        app?.userApi?.getLibraryState(uri)?.setResultCallback { if (_now.value?.track?.uri == uri) _saved.value = if (it.canAdd || it.isAdded) it.isAdded else null }
            ?.setErrorCallback { Log.w(TAG, "library state", it) }
    }

    private fun <T> CallResult<T>.told(what: String): CallResult<T> { setErrorCallback { Log.w(TAG, what, it); _refused.tryEmit(what) }; return this }

    /** Plays an album or playlist from [at], or a single track. */
    fun play(uri: String, at: Int = -1) { app?.playerApi?.run { if (at >= 0) skipToIndex(uri, at) else play(uri) }?.told("play") }
    fun queue(uri: String, done: () -> Unit) { app?.playerApi?.queue(uri)?.setResultCallback { done() }?.told("queue") }
    fun toggle() { app?.playerApi?.run { if (_now.value?.playing == true) pause() else resume() }?.told("play") }
    fun pause() { if (_now.value?.playing == true) app?.playerApi?.pause()?.told("pause") }
    fun next() { app?.playerApi?.skipNext()?.told("next") }
    fun previous() { app?.playerApi?.skipPrevious()?.told("previous") }
    fun seek(ms: Long) {
        app?.playerApi?.seekTo(ms)?.told("seek") ?: return
        _now.value = _now.value?.copy(position = ms, since = SystemClock.elapsedRealtime())          // Spotify's own answer takes a moment, and the slider shouldn't jump back meanwhile
    }
    fun setShuffle(on: Boolean) { app?.playerApi?.setShuffle(on)?.told("shuffle") }
    fun setRepeat(mode: Int) { app?.playerApi?.setRepeat(mode)?.told("repeat") }

    /** Saves the current track to the liked songs in Spotify, or takes it out. */
    fun setSaved(on: Boolean) {
        val uri = _now.value?.track?.uri ?: return
        app?.userApi?.run { if (on) addToLibrary(uri) else removeFromLibrary(uri) }?.setResultCallback { if (_now.value?.track?.uri == uri) _saved.value = on }?.told("save")
    }

    /** The current track's cover, exactly as Spotify has it. */
    suspend fun cover(art: String): Bitmap? = withTimeoutOrNull(8_000) {
        suspendCancellableCoroutine { answer ->
            val ask = app?.imagesApi?.getImage(ImageUri(art), Image.Dimension.LARGE)
            if (ask == null) answer.resume(null)
            else ask.setResultCallback { if (answer.isActive) answer.resume(it) }.setErrorCallback { Log.w(TAG, "cover", it); if (answer.isActive) answer.resume(null) }
        }
    }

    private companion object { const val TAG = "Spotify" }
}
