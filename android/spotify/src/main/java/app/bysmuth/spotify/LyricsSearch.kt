package app.bysmuth.spotify

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Lyrics as LRC or plain text. Without [text] there are none: nobody sings when [instrumental], or nobody has added them yet. */
data class Words(val text: String?, val instrumental: Boolean = false)

/** The song whose lyrics are wanted. */
data class Wanted(val title: String, val artist: String, val album: String, val durationMs: Long) {
    companion object {
        /**
         * What a song file's tags may mean, likeliest first. Downloads often have the artist in the title, and a channel's name as the artist.
         * Empty when no artist can be found, because a title alone fits too many songs.
         */
        fun guesses(title: String, artist: String?, album: String, durationMs: Long): List<Wanted> {
            val by = artist?.removeSuffix(" - Topic")?.trim()?.ifEmpty { null }
            val parts = title.split(" - ", limit = 2).map { it.trim() }.takeIf { p -> p.size == 2 && p.none { it.isEmpty() } }
            val split = parts?.let { (a, t) -> Wanted(t, a, album, durationMs) }
            if (by == null || parts != null && parts[0].equals(by, true)) return listOfNotNull(split)
            return listOfNotNull(Wanted(title, by, album, durationMs), split)
        }
    }
}

/**
 * Looks up lyrics in LRCLIB, a free database that anyone can add to.
 * It is told the song's title, artist, album and length, and nothing about the listener.
 */
class LyricsSearch {
    suspend fun of(song: Wanted): Words = withContext(Dispatchers.IO) {
        val exact = ask("get", "track_name" to song.title, "artist_name" to song.artist, "album_name" to song.album, "duration" to "${(song.durationMs + 500) / 1000}") { JSONObject(it) }
        if (exact != null && Pick.timed(exact)) return@withContext Pick.words(exact)
        var best = Pick.best(song, listOfNotNull(exact))
        for (artist in listOf(song.artist, Pick.first(song.artist)).distinct()) {
            val more = try {
                ask("search", "track_name" to Pick.bare(song.title), "artist_name" to artist) { JSONArray(it) }
            } catch (t: Trouble) { if (exact == null) throw t else null }
            best = Pick.best(song, listOfNotNull(exact) + (0 until (more?.length() ?: 0)).mapNotNull { more?.optJSONObject(it) })
            if (best.text != null || best.instrumental) break
        }
        best
    }

    /** null when there is no such song. */
    private fun <T> ask(what: String, vararg about: Pair<String, String>, read: (String) -> T): T? {
        val (code, text) = Web.send("https://lrclib.net/api/$what?" + about.filter { it.second.isNotBlank() }.joinToString("&") { (k, v) -> "$k=${Uri.encode(v)}" }, agent = "music-player")     // Android would send the phone's model
        return when {
            code in 200..299 -> try { read(text) } catch (_: JSONException) { null }
            code == 429 || code >= 500 -> throw Trouble(Trouble.Kind.Busy, "lyrics: $code")
            else -> null
        }
    }
}

/** Chooses among LRCLIB's answers. */
internal object Pick {
    private val added = Regex("""\s*[(\[](feat|ft|with|prod|from|remaster(ed)?|\d{4} remaster(ed)?|explicit|clean|bonus|official|audio|lyrics?|(music )?video|visuali[sz]er|mv|hd|hq|4k)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
    private val behind = Regex("""\s+-\s+[^-]*\b(remaster(ed)?|version|edit|mono|stereo|mix|deluxe|bonus|live|feat|from)\b.*$""", RegexOption.IGNORE_CASE)

    private val several = Regex("""\s*[;,]\s*|\s+(feat|ft|featuring)\b\.?\s*""", RegexOption.IGNORE_CASE)

    /** The first of several artists. */
    fun first(artists: String) = artists.split(several).first().trim().ifEmpty { artists }

    /** A title without what gets added to it, such as "(feat. …)", "- 2011 Remaster" or "(Official Video)". */
    fun bare(title: String) = title.replace(added, "").replace(behind, "").trim().ifEmpty { title }

    /** Only letters and digits, without accents or capitals. */
    fun plain(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }.ifEmpty { s.lowercase(Locale.ROOT) }

    fun timed(o: JSONObject) = o.text("syncedLyrics") != null

    fun best(song: Wanted, all: List<JSONObject>): Words {
        val title = plain(bare(song.title))
        val artist = plain(song.artist)
        val same = all.filter { o ->
            val by = plain(o.text("artistName").orEmpty())
            plain(bare(o.text("trackName").orEmpty())) == title && (artist in by || by.isNotEmpty() && by in artist)
        }
        fun off(o: JSONObject) = abs(o.optDouble("duration", 1e6) - song.durationMs / 1000.0)
        // times only fit the same recording, and those of another length are most likely not that
        same.filter { timed(it) && off(it) <= 3 }.minByOrNull(::off)?.let { return words(it) }
        same.filter { it.text("plainLyrics") != null && off(it) <= 30 }.minByOrNull(::off)?.let { return Words(it.text("plainLyrics")) }
        return Words(null, same.any { it.optBoolean("instrumental") && off(it) <= 3 })
    }

    fun words(o: JSONObject) = Words((if (o.optBoolean("hasWordSync")) o.text("lyricsfile")?.let(::everyWord) else null) ?: o.text("syncedLyrics"))

    private val row = Regex("""^( *)(- )?(text|start_ms|end_ms|lines|words): ?(.*)$""")

    /**
     * Turns LRCLIB's file with a time for every word into LRC. It is YAML, always written the same way: lines at the margin, their words
     * two spaces further in. null if it holds anything unexpected, because then the times for whole lines are the safer choice.
     */
    fun everyWord(file: String): String? {
        val out = StringBuilder()
        var inWord = false
        var text: String? = null
        var lines = 0
        fun mark(ms: Long) = "%02d:%02d.%03d".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms % 1000)
        for (l in file.substringAfter("\nlines:", "").lineSequence()) {
            val m = row.matchEntire(l) ?: if (l.isBlank()) continue else return null
            val (space, dash, name, value) = m.destructured
            if (dash.isNotEmpty()) inWord = space.isNotEmpty()
            when (name) {
                "text" -> text = if (value.startsWith('"')) try { JSONTokener(value).nextValue() as? String } catch (_: JSONException) { null } ?: return null else if (value.firstOrNull() in setOf('|', '>', '\'')) return null else value
                "start_ms" -> {
                    val at = value.toLongOrNull() ?: return null
                    if (inWord) out.append('<').append(mark(at)).append('>').append(text ?: return null)
                    else { if (lines++ > 0) out.append('\n'); out.append('[').append(mark(at)).append(']') }
                }
                "end_ms" -> if (inWord) out.append('<').append(mark(value.toLongOrNull() ?: return null)).append('>')
            }
        }
        return out.toString().takeIf { '<' in it }
    }

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifBlank { null }
}
