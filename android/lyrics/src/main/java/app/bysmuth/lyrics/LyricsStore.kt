package app.bysmuth.lyrics

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.DocumentsContract
import app.bysmuth.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.nio.charset.Charset
import java.util.Locale

/**
 * The lyrics for one song. [yours] when the listener put them there, [online] when they came from the internet. [nudge] is how many
 * milliseconds earlier the lines should come. [asked] when there is no need to look online again for now.
 */
class Found(val songId: Long, val text: String, val lyrics: Lyrics?, val yours: Boolean, val nudge: Long, val online: Boolean = false, val asked: Boolean = false)

/** A folder with .lrc files the listener let the app read. */
class LyricsFolder(val uri: Uri, val name: String)

/** Finds lyrics on the device: what the listener added, then inside the song's file, then an .lrc file, then what was found online before. */
class LyricsStore(private val context: Context) {
    private val own = Own(context.applicationContext)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val old: Charset = when (Locale.getDefault().language) {            // what programs used before Unicode, by language
        "zh" -> "GB18030"; "ja" -> "Shift_JIS"; "ko" -> "EUC-KR"; "ru", "uk", "bg", "be" -> "windows-1251"; "pl", "cs", "sk", "hu" -> "windows-1250"; "el" -> "windows-1253"; "tr" -> "windows-1254"
        else -> "windows-1252"
    }.let { try { Charset.forName(it) } catch (_: Exception) { Charsets.ISO_8859_1 } }

    suspend fun of(song: Song): Found = withContext(Dispatchers.IO) {
        val (text, nudge) = own.read(song.path)
        text?.let { t -> Lyrics.parse(t)?.let { return@withContext Found(song.id, t, it, true, nudge) } }
        var plain: Found? = null
        for (t in inside(song).asSequence() + sequence { beside(song)?.let { yield(it) } }) {
            val l = Lyrics.parse(t) ?: continue
            val f = Found(song.id, t, l, false, nudge)
            if (l.timed) return@withContext f                                    // lines that follow the song beat plain text
            if (plain == null) plain = f
        }
        if (plain != null) return@withContext plain
        val (kept, at) = own.online(song.path) ?: return@withContext Found(song.id, "", null, false, nudge)
        kept?.let { t -> Lyrics.parse(t)?.let { return@withContext Found(song.id, t, it, false, nudge, online = true, asked = true) } }
        Found(song.id, "", null, false, nudge, asked = System.currentTimeMillis() - at < AGAIN)
    }

    /** Keeps what was found online, so that each song is looked up only once. null when there was nothing: then it is worth another look in a week. */
    suspend fun keepOnline(song: Song, text: String?) = withContext(writer) { own.online(song.path, text, System.currentTimeMillis()) }
    /** The lyrics found online belong to another song. They are not looked up again. */
    suspend fun refuse(song: Song) = withContext(writer) { own.online(song.path, null, Long.MAX_VALUE) }

    /** Keeps the listener's own lyrics for this song. Empty text goes back to what the files say. */
    suspend fun save(song: Song, text: String) = withContext(writer) { own.text(song.path, text.ifBlank { null }) }
    suspend fun setNudge(song: Song, ms: Long) = withContext(writer) { own.nudge(song.path, ms) }

    /** The text of a file the listener picked, or null when it isn't text. */
    suspend fun read(uri: Uri): String? = withContext(Dispatchers.IO) { try { load(uri) } catch (_: Exception) { null } }

    val folders: List<LyricsFolder>
        get() = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }.map {
            LyricsFolder(it.uri, DocumentsContract.getTreeDocumentId(it.uri).substringAfter(':').ifEmpty { "All files" })
        }

    fun addFolder(uri: Uri) = context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    fun removeFolder(f: LyricsFolder) = context.contentResolver.releasePersistableUriPermission(f.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private fun inside(song: Song): List<String> = try {
        context.contentResolver.openFileDescriptor(song.uri, "r")?.use { fd -> FileInputStream(fd.fileDescriptor).channel.let { Tags(it, old).lyrics() } }.orEmpty()
    } catch (_: Exception) {
        emptyList()
    }

    /** Android hides .lrc files until the listener points at their folder. Then: the same place as the song, or right in that folder. */
    private fun beside(song: Song): String? {
        val base = song.path.substringBeforeLast('.')
        for (f in folders) {
            val top = DocumentsContract.getTreeDocumentId(f.uri)
            val (volume, folder) = top.split(':', limit = 2).takeIf { it.size == 2 } ?: continue
            val places = listOfNotNull(
                "$volume:$base.lrc".takeIf { folder.isEmpty() || base.startsWith("$folder/", true) },
                "$volume:" + (if (folder.isEmpty()) "" else "$folder/") + base.substringAfterLast('/') + ".lrc",
            )
            for (id in places.distinct()) try { load(DocumentsContract.buildDocumentUriUsingTree(f.uri, id))?.let { return it } } catch (_: Exception) {}
        }
        return null
    }

    private fun load(uri: Uri): String? {
        val out = ByteArrayOutputStream()
        context.contentResolver.openInputStream(uri)?.use { s ->
            val b = ByteArray(16 * 1024)
            while (out.size() < 1_000_000) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n) }
        } ?: return null
        return Tags.decode(out.toByteArray(), old).takeIf { '\u0000' !in it }
    }

    companion object {
        private const val AGAIN = 7 * 24 * 3600_000L

        /** Where the folder picker opens: the top folder this song is in, usually Music. Android refuses Download itself, so there it is the song's own folder. */
        fun startAt(song: Song): Uri {
            val top = song.path.substringBefore('/', "Music")
            return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + if (top == "Download") song.path.substringBeforeLast('/') else top)
        }
    }

    private class Own(context: Context) : SQLiteOpenHelper(context, "lyrics.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE song (path TEXT PRIMARY KEY, text TEXT, nudge INTEGER NOT NULL DEFAULT 0) WITHOUT ROWID")
            onUpgrade(db, 1, 2)
        }
        override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) { if (from < 2) db.execSQL("CREATE TABLE online (path TEXT PRIMARY KEY, text TEXT, at INTEGER NOT NULL) WITHOUT ROWID") }

        /** What an earlier look online brought, and when. null when there was none. */
        fun online(path: String): Pair<String?, Long>? = readableDatabase.rawQuery("SELECT text, at FROM online WHERE path = ?", arrayOf(path)).use { c ->
            if (c.moveToFirst()) (if (c.isNull(0)) null else c.getString(0)) to c.getLong(1) else null
        }
        fun online(path: String, text: String?, at: Long) = writableDatabase.execSQL("INSERT OR REPLACE INTO online (path, text, at) VALUES (?, ?, ?)", arrayOf<Any?>(path, text, at))

        fun read(path: String): Pair<String?, Long> = readableDatabase.rawQuery("SELECT text, nudge FROM song WHERE path = ?", arrayOf(path)).use { c ->
            if (c.moveToFirst()) (if (c.isNull(0)) null else c.getString(0)) to c.getLong(1) else null to 0L
        }

        fun text(path: String, text: String?) = change(path) { it.execSQL("UPDATE song SET text = ?, nudge = 0 WHERE path = ?", arrayOf(text, path)) }     // new lines, new timing
        fun nudge(path: String, ms: Long) = change(path) { it.execSQL("UPDATE song SET nudge = ? WHERE path = ?", arrayOf<Any>(ms, path)) }

        private fun change(path: String, work: (SQLiteDatabase) -> Unit) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.execSQL("INSERT OR IGNORE INTO song (path) VALUES (?)", arrayOf(path))
                work(db)
                db.execSQL("DELETE FROM song WHERE text IS NULL AND nudge = 0")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
    }
}
