package app.bysmuth.library

import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.delay

/** The songs Android's media index knows about. Needs the audio permission; without it the list is empty. */
class MusicLibrary(private val context: Context) {
    companion object {
        const val UNKNOWN = "Unknown artist"
        /** Tests can add songs that aren't on the phone. */
        @Volatile var extra: List<Song> = emptyList()
    }

    /** The library now, and again whenever files are added, changed or removed. */
    val music: Flow<Music> = callbackFlow {
        val watcher = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        context.contentResolver.registerContentObserver(Media.EXTERNAL_CONTENT_URI, true, watcher)
        trySend(Unit)
        awaitClose { context.contentResolver.unregisterContentObserver(watcher) }
    }.conflate().map { read() }.onEach { delay(500) }.flowOn(Dispatchers.IO)     // a copied album sends many changes at once
        .distinctUntilChanged()

    /** Takes a moment with a big library: call it off the main thread. */
    fun read(): Music {
        val modern = Build.VERSION.SDK_INT >= 30
        val columns = buildList {
            addAll(listOf(Media._ID, Media.TITLE, Media.ARTIST, Media.ALBUM, Media.ALBUM_ID, Media.TRACK, Media.YEAR, Media.DURATION, Media.MIME_TYPE, Media.DATE_ADDED, Media.RELATIVE_PATH, Media.DISPLAY_NAME))
            if (modern) addAll(listOf(Media.ALBUM_ARTIST, Media.DISC_NUMBER))
        }
        val songs = ArrayList<Song>()
        val cursor = try {
            context.contentResolver.query(Media.EXTERNAL_CONTENT_URI, columns.toTypedArray(), "${Media.IS_MUSIC} != 0", null, null)
        } catch (e: SecurityException) {
            null
        }
        cursor?.use { c ->
            val at = columns.associateWith { c.getColumnIndexOrThrow(it) }
            fun text(column: String) = at[column]?.let { c.getString(it) }?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING }
            fun number(column: String) = at[column]?.let { c.getLong(it) } ?: 0L
            while (c.moveToNext()) {
                val track = number(Media.TRACK).toInt()                          // older versions store disc 2, track 3 as 2003
                val artist = text(Media.ARTIST) ?: UNKNOWN
                val id = number(Media._ID)
                val title = text(Media.TITLE) ?: "Untitled"
                // Without an album tag Android files a song under its folder's name, which would lump all downloads together.
                val folders = text(Media.RELATIVE_PATH).orEmpty().trim('/').split('/')
                val album = text(Media.ALBUM)?.takeUnless { it == folders.last() && (folders.size == 1 || artist == UNKNOWN) }
                val durationMs = number(Media.DURATION)
                if (album == null && artist == UNKNOWN && durationMs < 45_000) continue        // voice messages and sound effects
                songs += Song(
                    id = id,
                    title = title,
                    artist = artist,
                    album = album ?: title,
                    albumId = if (album == null) -id else number(Media.ALBUM_ID),
                    albumArtist = text(Media.ALBUM_ARTIST) ?: artist,
                    disc = (if (modern) text(Media.DISC_NUMBER)?.substringBefore('/')?.toIntOrNull() else null) ?: (track / 1000).coerceAtLeast(1),
                    track = track % 1000,
                    year = number(Media.YEAR).toInt(),
                    durationMs = durationMs,
                    mime = text(Media.MIME_TYPE) ?: "",
                    addedAt = number(Media.DATE_ADDED),
                    path = text(Media.RELATIVE_PATH).orEmpty() + text(Media.DISPLAY_NAME).orEmpty(),
                )
            }
        }
        songs += extra
        val order = compareBy(String.CASE_INSENSITIVE_ORDER, Song::title)
        val albums = songs.groupBy { it.albumId }.map { (id, list) ->
            val sorted = list.sortedWith(compareBy<Song> { it.disc }.thenBy { it.track }.then(order))
            val first = sorted.first()
            val artist = sorted.map { it.albumArtist }.distinct().singleOrNull() ?: "Various artists"
            Album(id, first.album, artist, sorted.maxOf { it.year }, sorted)
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        return Music(songs.sortedWith(order), albums)
    }
}
