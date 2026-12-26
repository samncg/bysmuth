package app.bysmuth

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import app.bysmuth.library.Song
import app.bysmuth.lyrics.Found
import app.bysmuth.lyrics.Lyrics
import app.bysmuth.lyrics.LyricsFolder
import app.bysmuth.lyrics.LyricsStore
import app.bysmuth.player.MusicPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale
import kotlin.math.max

/** The listener taps once for every line while the song plays. */
@Stable
class TapAlong(val song: Song, val lines: List<String>) { val times = mutableStateListOf<Long>() }

/** Looks for lyrics on the internet. Only private builds have one, see [lyricsFinder]. */
interface LyricsFinder {
    /** Whether there is enough to go by. */
    fun knows(song: Song): Boolean
    /** null when nobody has added this song. Throws an IOException when there is no answer. */
    suspend fun find(song: Song): String?
}

/** What the player's lyrics part shows, and everything that can be done with lyrics. */
@Stable
class LyricsDesk(
    private val store: LyricsStore, private val finder: LyricsFinder?, private val player: MusicPlayer, private val scope: CoroutineScope, private val overlay: Overlay, private val say: (String) -> Unit,
) {
    /** Whether this build can look for lyrics on the internet, and whether the listener wants that. */
    val canLook = finder != null
    var mayLook by mutableStateOf(true)
    val online: LyricsFinder? get() = finder.takeIf { mayLook }

    var open by mutableStateOf(false)
        private set
    var found by mutableStateOf<Found?>(null)
        private set
    /** The song has no lyrics on this device, and the answer from the internet isn't there yet. */
    var looking by mutableStateOf(false)
        private set
    /** There was no answer. */
    var missed by mutableStateOf(false)
        private set
    private var look: Any? = null
    /** Milliseconds the lines come earlier than the file says. */
    var nudge by mutableLongStateOf(0)
        private set
    var nudging by mutableStateOf(false)
    var tapping by mutableStateOf<TapAlong?>(null)
        private set
    /** The listener scrolls through the lines. */
    var browsing by mutableStateOf(false)
    var folders by mutableStateOf(store.folders)
        private set

    /** Android's own pickers, set by the screen. */
    var pickFile: () -> Unit = {}
    var pickFolder: () -> Unit = {}
    private var target: Song? = null

    suspend fun load(song: Song) {
        if (found?.songId != song.id) { nudging = false; browsing = false; if (tapping != null) { tapping = null; say("Another song started, so the lines weren't saved") } }
        val mine = Any()
        look = mine
        val f = store.of(song)
        val ask = online?.takeIf { f.lyrics == null && !f.asked && it.knows(song) }
        missed = false
        looking = ask != null
        nudge = f.nudge
        found = f
        if (ask != null) try {
            store.keepOnline(song, ask.find(song))
            val g = store.of(song)
            nudge = g.nudge
            found = g
        } catch (e: IOException) {
            Log.w("Lyrics", "looking online", e)
            missed = true
        } finally { if (look === mine) looking = false }
    }

    fun again(song: Song) { scope.launch { load(song) } }

    fun choices(song: Song, from: Rect): List<Choice> {
        val f = found?.takeIf { open && it.songId == song.id } ?: return emptyList()
        return buildList {
            if (f.lyrics?.timed == true) add(Choice(Icons.Clock, "Adjust timing") { nudging = true })
            add(Choice(Icons.Pencil, if (f.lyrics == null) "Add lyrics" else "Change lyrics") { overlay.menu = Menu(changes(song, f), from) })
        }
    }

    private fun changes(song: Song, f: Found) = buildList {
        add(Choice(Icons.Pencil, if (f.lyrics == null) "Write or paste" else "Edit the text") { write(song) })
        add(Choice(Icons.File, "Open a lyrics file") { openFile(song) })
        if (f.lyrics != null) add(Choice(Icons.Clock, if (f.lyrics!!.timed) "Time the lines again" else "Time the lines") { startTapping(song) })
        if (f.yours) add(Choice(Icons.Trash, "Remove my lyrics") { keep(song, "") })
        if (f.online) add(Choice(Icons.Trash, "Remove, wrong song") { scope.launch { store.refuse(song); if (found?.songId == song.id) load(song) } })
    }

    fun write(song: Song) {
        val had = found?.takeIf { it.songId == song.id }?.text.orEmpty()
        overlay.sheet = Sheet("Lyrics", "Save", "One line per row. Rows that start with a time, such as [01:24.50], follow the song.", name = had, long = true) { text, _ -> if (text != had.trim()) keep(song, text) }
    }

    fun openFile(song: Song) { target = song; pickFile() }

    fun fileChosen(uri: Uri) {
        val song = target ?: return
        scope.launch { keep(song, store.read(uri)?.takeIf { Lyrics.parse(it) != null } ?: return@launch say("There are no lyrics in that file")) }
    }

    fun folderChosen(uri: Uri, playing: Song?) {
        store.addFolder(uri)
        folders = store.folders
        scope.launch {
            if (playing == null || !open) return@launch
            load(playing)
            if (found?.lyrics == null) say("No .lrc file for this song in there")
        }
    }

    fun removeFolder(f: LyricsFolder) { store.removeFolder(f); folders = store.folders }

    private fun keep(song: Song, text: String) {
        scope.launch {
            if (text.isNotBlank() && Lyrics.parse(text) == null) return@launch say("There are no lines in that text")
            store.save(song, text)
            if (found?.songId == song.id) load(song)
        }
    }

    fun moveBy(ms: Long) {
        val id = found?.songId ?: return
        nudge = (nudge + ms).coerceIn(-10_000, 10_000)
        val to = nudge
        scope.launch { nudged(id, to) }
    }

    /** Set by the screen, which knows the songs. */
    var song: Song? = null
    private suspend fun nudged(id: Long, to: Long) { song?.takeIf { it.id == id }?.let { store.setNudge(it, to) } }

    fun startTapping(song: Song) {
        val lines = found?.takeIf { it.songId == song.id }?.lyrics?.lines?.map { it.text }?.filter { it.isNotEmpty() } ?: return
        nudging = false
        browsing = false
        tapping = TapAlong(song, lines)
        player.seekTo(0)
        player.resume()
    }

    fun tap() {
        val t = tapping ?: return
        t.times += max(player.heardMs, (t.times.lastOrNull() ?: -10) + 10)
        if (t.times.size < t.lines.size) return
        tapping = null
        keep(t.song, t.lines.zip(t.times).joinToString("\n") { (line, ms) -> "[%02d:%02d.%03d]%s".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms % 1000, line) })
        say("Lyrics saved")
    }

    /** Takes back the last tap and plays the bit before it again. */
    fun untap() {
        val t = tapping ?: return
        val last = t.times.removeLastOrNull() ?: 0
        player.seekTo(max(0, last - 3000))
        player.resume()
    }

    fun stop() { tapping = null; nudging = false }
    fun toggle() { open = !open; stop() }
}
