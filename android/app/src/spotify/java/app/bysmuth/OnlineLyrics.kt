package app.bysmuth

import app.bysmuth.library.MusicLibrary
import app.bysmuth.library.Song
import app.bysmuth.spotify.LyricsSearch
import app.bysmuth.spotify.Trouble
import app.bysmuth.spotify.Wanted
import java.io.IOException

/** Private builds look for missing lyrics in LRCLIB. */
fun lyricsFinder(): LyricsFinder? = object : LyricsFinder {
    private val search = LyricsSearch()

    private fun guesses(song: Song) = Wanted.guesses(song.title, song.artist.takeIf { it != MusicLibrary.UNKNOWN }, song.album, song.durationMs)
    override fun knows(song: Song) = guesses(song).isNotEmpty()
    override suspend fun find(song: Song): String? = try {
        guesses(song).firstNotNullOfOrNull { search.of(it).text }
    } catch (t: Trouble) { throw IOException(t) }
}
