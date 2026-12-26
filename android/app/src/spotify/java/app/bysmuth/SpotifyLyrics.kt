package app.bysmuth

import android.util.Log
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.bysmuth.lyrics.Lyrics
import app.bysmuth.spotify.LyricsSearch
import app.bysmuth.spotify.Now
import app.bysmuth.spotify.Track
import app.bysmuth.spotify.Trouble
import app.bysmuth.spotify.Wanted
import kotlinx.coroutines.delay
import kotlin.math.max

/**
 * Lyrics beside a Spotify song. They come from LRCLIB and are only looked up while the listener has them open. Spotify's policy forbids
 * showing lyrics from elsewhere with its music; these private builds do it all the same (see PLAN.md).
 */
@Stable
internal class SpotifyLyrics {
    class Found(val uri: String, val lyrics: Lyrics?, val instrumental: Boolean = false, val trouble: Trouble.Kind? = null)

    private val search = LyricsSearch()
    private val kept = LruCache<String, Found>(30)                                   // in memory only
    private val nudges = HashMap<String, Long>()

    var open by mutableStateOf(false); private set
    var found by mutableStateOf<Found?>(null); private set
    /** Milliseconds the lines come earlier than the database says. */
    var nudge by mutableLongStateOf(0); private set
    var nudging by mutableStateOf(false)
    var browsing by mutableStateOf(false)
    /** Goes up when the listener wants to try again. */
    var tries by mutableIntStateOf(0); private set

    fun toggle() { open = !open; nudging = false; browsing = false }
    fun again() { tries++ }
    fun moveBy(ms: Long) { val uri = found?.uri ?: return; nudge = (nudge + ms).coerceIn(-10_000, 10_000); nudges[uri] = nudge }
    fun clear() { open = false; found = null; nudging = false; browsing = false; kept.evictAll(); nudges.clear() }

    suspend fun load(track: Track) {
        if (found?.uri == track.uri && found?.trouble == null) return
        nudging = false; browsing = false
        nudge = nudges[track.uri] ?: 0
        found = kept[track.uri]
        if (found != null) return
        delay(300)                                                                   // someone skipping through songs doesn't need all of them
        found = try {
            val w = search.of(Wanted(track.title, track.lead, track.album, track.durationMs))
            Found(track.uri, w.text?.let(Lyrics::parse), w.instrumental).also { kept.put(track.uri, it) }
        } catch (t: Trouble) { Log.w("Spotify", "lyrics", t); Found(track.uri, null, trouble = t.kind) }
    }
}

/** The lyrics, in the place of the cover. [live] is false while nobody can see them. */
@Composable
internal fun SpotifyLyricsPane(spotify: Spotify, now: Now, live: Boolean) {
    val words = spotify.words
    val remote = spotify.remote
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val tall = maxHeight
            AnimatedContent(
                words.found?.takeIf { it.uri == now.track.uri }, Modifier.fillMaxSize(), label = "lyrics", contentKey = { f -> "${f?.uri} ${f?.trouble}" },
                transitionSpec = { fadeIn(tween(320, 120)) togetherWith fadeOut(tween(160)) },
            ) { f ->
                val l = f?.lyrics
                when {
                    f == null -> Looking()
                    f.trouble != null -> Message("Lyrics didn't load", if (f.trouble == Trouble.Kind.Offline) "There is no internet connection." else "The lyrics database isn't answering right now.") { PaneButton("Try again") { words.again() } }
                    l == null && f.instrumental -> Message("Instrumental", "Nobody sings in this song.")
                    l == null -> Message("No lyrics yet", "Nobody has added this song to LRCLIB, the free database these lyrics come from.")
                    l.timed -> Timed(
                        l, PaddingValues(top = tall * .24f, bottom = tall * .62f), now.playing, live && f.uri == now.track.uri, words.browsing, { words.browsing = it },
                        heard = { (remote.now.value?.positionMs ?: 0) + words.nudge }, seek = if (now.can.seek) { ms -> remote.seek(max(0, ms - words.nudge)) } else null,
                    ) { Box(Modifier.padding(top = 26.dp)) { Source() } }
                    else -> Plain(l, tall.value, { words.browsing = it }) { Source("These lines have no times, so they don't follow the song. ") }
                }
            }
        }
        if (words.nudging) NudgeBar(words.nudge, words::moveBy) { words.nudging = false }
    }
}
