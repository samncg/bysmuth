package app.bysmuth.library

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * A song in a playlist. Android can give a file a new id (after moving to a new phone, say), so the file's path is kept
 * as well. Songs that can't be found stay in the list, unseen, and come back when their file does.
 */
data class Entry(val songId: Long, val path: String)

data class Playlist(val id: Long, val name: String, val entries: List<Entry>) {
    val isFavorites: Boolean get() = id == FAVORITES

    fun songs(music: Music): List<Song> = entries.mapNotNull { music.find(it) }.distinctBy { it.id }        // the pages can't show one song twice

    companion object { const val FAVORITES = 1L }
}

fun Song.entry() = Entry(id, path)

/** The listener's playlists. Changes show at once and are written behind the scenes, in order. Main thread only. */
class Playlists(context: Context, private val scope: CoroutineScope) {
    private val file = Store(context.applicationContext)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val _all = MutableStateFlow<List<Playlist>?>(null)

    /** Favorites first, then the newest. null until they have been read. */
    val all: StateFlow<List<Playlist>?> = _all

    init { scope.launch { _all.value = kotlinx.coroutines.withContext(writer) { file.read() } } }

    fun get(id: Long): Playlist? = _all.value?.firstOrNull { it.id == id }

    fun create(name: String, songs: List<Song>): Playlist {
        val list = Playlist((_all.value.orEmpty().maxOfOrNull { it.id } ?: Playlist.FAVORITES) + 1, name, songs.map { it.entry() })
        set(_all.value.orEmpty().let { it.take(1) + list + it.drop(1) }, list)
        return list
    }

    fun rename(id: Long, name: String) = change(id) { it.copy(name = name) }
    fun setEntries(id: Long, entries: List<Entry>) = change(id) { it.copy(entries = entries.distinctBy { e -> e.songId }) }

    /** Adds the songs that aren't in the list yet, and says how many that were. */
    fun add(id: Long, songs: List<Song>): Int {
        val had = get(id)?.entries?.mapTo(HashSet()) { it.songId } ?: return 0
        val new = songs.filter { had.add(it.id) }
        if (new.isNotEmpty()) change(id) { it.copy(entries = it.entries + new.map { s -> s.entry() }) }
        return new.size
    }

    fun remove(id: Long, song: Song) = change(id) { l -> l.copy(entries = l.entries.filterNot { it.songId == song.id || it.path == song.path }) }

    fun delete(id: Long) {
        _all.value = _all.value?.filterNot { it.id == id }
        scope.launch(writer) { file.delete(id) }
    }

    private fun change(id: Long, how: (Playlist) -> Playlist) {
        val new = get(id)?.let(how) ?: return
        set(_all.value!!.map { if (it.id == id) new else it }, new)
    }

    private fun set(all: List<Playlist>, changed: Playlist) {
        _all.value = all
        scope.launch(writer) { file.write(changed) }
    }

    private class Store(context: Context) : SQLiteOpenHelper(context, "playlists.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE list (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
            db.execSQL("CREATE TABLE entry (list INTEGER NOT NULL, place INTEGER NOT NULL, song INTEGER NOT NULL, path TEXT NOT NULL, PRIMARY KEY (list, place)) WITHOUT ROWID")
            db.execSQL("INSERT INTO list VALUES (${Playlist.FAVORITES}, 'Favorite songs')")
        }

        override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {}

        fun read(): List<Playlist> {
            val entries = HashMap<Long, MutableList<Entry>>()
            readableDatabase.rawQuery("SELECT list, song, path FROM entry ORDER BY list, place", null).use { c ->
                while (c.moveToNext()) entries.getOrPut(c.getLong(0)) { ArrayList() } += Entry(c.getLong(1), c.getString(2))
            }
            val lists = readableDatabase.rawQuery("SELECT id, name FROM list ORDER BY id DESC", null).use { c ->
                buildList { while (c.moveToNext()) add(Playlist(c.getLong(0), c.getString(1), entries[c.getLong(0)].orEmpty())) }
            }
            return lists.sortedByDescending { it.isFavorites }
        }

        fun write(l: Playlist) = change { db ->
            db.execSQL("INSERT OR REPLACE INTO list VALUES (?, ?)", arrayOf<Any>(l.id, l.name))
            db.execSQL("DELETE FROM entry WHERE list = ?", arrayOf<Any>(l.id))
            db.compileStatement("INSERT INTO entry VALUES (?, ?, ?, ?)").use { s ->
                l.entries.forEachIndexed { i, e -> s.bindLong(1, l.id); s.bindLong(2, i.toLong()); s.bindLong(3, e.songId); s.bindString(4, e.path); s.executeInsert() }
            }
        }

        fun delete(id: Long) = change { db ->
            db.execSQL("DELETE FROM entry WHERE list = ?", arrayOf<Any>(id))
            db.execSQL("DELETE FROM list WHERE id = ?", arrayOf<Any>(id))
        }

        private fun change(work: (SQLiteDatabase) -> Unit) {
            val db = writableDatabase
            db.beginTransaction()
            try { work(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
        }
    }
}
