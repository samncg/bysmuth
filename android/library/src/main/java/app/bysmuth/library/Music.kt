package app.bysmuth.library

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val albumArtist: String,
    val disc: Int,
    val track: Int,
    val year: Int,
    val durationMs: Long,
    val mime: String,
    val addedAt: Long,
    /** Folder and file name, from the top of the storage. */
    val path: String,
) {
    val uri: Uri get() = uriOf(id)

    companion object {
        fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    }
}

data class Album(val id: Long, val title: String, val artist: String, val year: Int, val songs: List<Song>) {
    val addedAt: Long = songs.maxOf { it.addedAt }
    val durationMs: Long = songs.sumOf { it.durationMs }
    /** Songs without an album tag stand alone, with their own picture. Their album id is the song's id, negated. */
    val isSingle: Boolean get() = id < 0
    val coverUri: Uri get() = coverUriOf(id)

    companion object {
        fun coverUriOf(id: Long): Uri = if (id < 0) Song.uriOf(-id) else ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, id)
    }
}

class Music(val songs: List<Song>, val albums: List<Album>) {
    private val songById = songs.associateBy { it.id }
    private val songByPath by lazy { songs.associateBy { it.path } }
    private val words by lazy { songs.map { "${it.title} ${it.artist} ${it.album}".lowercase() } }
    private val albumById = albums.associateBy { it.id }

    fun song(id: Long): Song? = songById[id]
    fun album(id: Long): Album? = albumById[id]
    fun find(e: Entry): Song? = songByPath[e.path] ?: songById[e.songId]

    /** Songs and albums that contain every word. Reads the whole library, so call it off the main thread. */
    fun search(query: String): Pair<List<Song>, List<Album>> {
        val want = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        if (want.isEmpty()) return emptyList<Song>() to emptyList()
        return songs.filterIndexed { i, _ -> want.all(words[i]::contains) } to
            albums.filter { a -> "${a.title} ${a.artist}".lowercase().let { t -> want.all(t::contains) } }
    }

    override fun equals(other: Any?) = other is Music && other.songs == songs
    override fun hashCode() = songs.hashCode()

    companion object { val Empty = Music(emptyList(), emptyList()) }
}
