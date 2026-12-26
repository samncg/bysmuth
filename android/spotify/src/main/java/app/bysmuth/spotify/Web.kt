package app.bysmuth.spotify

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Why Spotify didn't do what was asked. */
class Trouble(val kind: Kind, detail: String = "") : Exception("$kind $detail") {
    enum class Kind { Offline, SignedOut, Busy, Refused, Missing, Other }
}

/** Who made a song or album. */
data class Artist(val uri: String, val name: String)

/** A playlist, an album, the listener's liked songs, an artist, or a mix of songs that go with another. [picture] is for lists, [cover] is the largest there is. */
data class Shelf(
    val uri: String, val title: String, val by: String, val picture: String?, val kind: Kind, val count: Int = 0, val cover: String? = picture,
    val artists: List<Artist> = emptyList(), val year: String = "",
) {
    enum class Kind { Playlist, Album, Liked, Artist, Mix }
    val id get() = uri.substringAfterLast(':')
}

/** [place] is the track's position in the list it came from, or -1 when it stands alone. [lead] is the first of the artists in [by], where that is known. */
data class Track(
    val uri: String, val title: String, val by: String, val album: String, val picture: String?, val durationMs: Long, val place: Int = -1, val playable: Boolean = true, val lead: String = by,
    val artists: List<Artist> = emptyList(), val cover: String? = picture,
)

/** Part of a longer list. [next] is where the following part starts, or null at the end. */
class Page<T>(val items: List<T>, val next: Int?, val total: Int)

class Found(val tracks: List<Track>, val albums: List<Shelf>, val playlists: List<Shelf>, val artists: List<Shelf>)

/** Reads the listener's library and searches Spotify's. Answers are held in memory only: Spotify doesn't allow keeping them. */
class Web(private val account: Account) {
    suspend fun playlists(from: Int = 0): Page<Shelf> = Read.page(get("me/playlists?limit=50&offset=$from"), Read::playlist)
    suspend fun albums(from: Int = 0): Page<Shelf> = Read.page(get("me/albums?limit=20&offset=$from")) { o, _ -> o.optJSONObject("album")?.let { Read.album(it, 0) } }

    suspend fun tracks(shelf: Shelf, from: Int = 0): Page<Track> = when (shelf.kind) {
        Shelf.Kind.Playlist -> Read.page(get("playlists/${shelf.id}/items?limit=50&offset=$from"), Read::entry)
        Shelf.Kind.Liked -> Read.page(get("me/tracks?limit=50&offset=$from"), Read::entry)
        Shelf.Kind.Album -> Read.page(get("albums/${shelf.id}/tracks?limit=50&offset=$from")) { o, i -> Read.track(o, i, shelf.title, shelf.picture, shelf.cover) }
        Shelf.Kind.Artist, Shelf.Kind.Mix -> Page(emptyList(), null, 0)                  // these are put together elsewhere
    }

    /** Songs by their ids, 50 at most. */
    suspend fun tracks(ids: List<String>): List<Track> {
        if (ids.isEmpty()) return emptyList()
        val list = get("tracks?market=from_token&ids=" + ids.take(50).joinToString(",")).optJSONArray("tracks") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let { Read.track(it, -1) } }
    }

    /** Which of these the listener has saved. */
    suspend fun saved(uris: List<String>): List<Boolean> = uris.chunked(40).flatMap { some ->
        val answer = try { JSONArray(ask("me/library/contains?uris=" + Uri.encode(some.joinToString(",")))) } catch (e: JSONException) { throw Trouble(Trouble.Kind.Other, "saved: ${e.message}") }
        some.indices.map { answer.optBoolean(it) }
    }

    suspend fun artist(id: String): Shelf = Read.artist(get("artists/$id"), 0) ?: throw Trouble(Trouble.Kind.Missing, "artist $id")
    /** An artist's albums, or singles and EPs, newest first. */
    suspend fun releases(artist: Shelf, singles: Boolean, from: Int = 0): Page<Shelf> = Read.page(get("artists/${artist.id}/albums?include_groups=${if (singles) "single" else "album"}&limit=10&offset=$from"), Read::album)

    /**
     * Songs by an artist, best known first. Spotify no longer gives apps an artist's top songs, but its search puts them in much the same order.
     * With [uri] they are by exactly that artist, and otherwise by one of that name.
     */
    suspend fun songsBy(name: String, uri: String? = null, from: Int = 0): List<Track> =
        get("search?type=track&limit=10&offset=$from&q=" + Uri.encode("artist:\"${name.replace("\"", "")}\"")).optJSONObject("tracks")?.let { Read.page(it) { t, _ -> Read.track(t, -1) }.items }.orEmpty()
            .filter { t -> t.artists.any { if (uri != null) it.uri == uri else Pick.plain(it.name) == Pick.plain(name) } }

    suspend fun artistNamed(name: String): Shelf? =
        get("search?type=artist&limit=5&q=" + Uri.encode(name)).optJSONObject("artists")?.let { Read.page(it, Read::artist).items }.orEmpty().firstOrNull { Pick.plain(it.title) == Pick.plain(name) }

    suspend fun search(words: String): Found {
        val o = get("search?type=track,album,playlist,artist&limit=10&q=${Uri.encode(words.take(250))}")
        fun <T> part(name: String, make: (JSONObject, Int) -> T?) = o.optJSONObject(name)?.let { Read.page(it, make).items }.orEmpty()
        return Found(part("tracks") { t, _ -> Read.track(t, -1) }, part("albums", Read::album), part("playlists", Read::playlist), part("artists", Read::artist))
    }

    /** Plays a list of songs from the one at [at], on whatever is playing Spotify now. */
    suspend fun play(uris: List<String>, at: Int) { ask("me/player/play", JSONObject().put("uris", JSONArray(uris)).put("offset", JSONObject().put("position", at)).toString()) }

    /** A cover, exactly as Spotify sends it. */
    suspend fun picture(address: String): Bitmap? = withContext(Dispatchers.IO) {
        try { (URL(address).openConnection() as HttpURLConnection).apply { connectTimeout = WAIT; readTimeout = WAIT }.inputStream.use(BitmapFactory::decodeStream) } catch (_: IOException) { null }
    }

    private suspend fun get(path: String): JSONObject = try { JSONObject(ask(path)) } catch (e: JSONException) { throw Trouble(Trouble.Kind.Other, "$path: ${e.message}") }

    /** Asks for [path], or changes something there when [put] says what. */
    private suspend fun ask(path: String, put: String? = null): String {
        var key = account.key()
        suspend fun once() = withContext(Dispatchers.IO) { send("https://api.spotify.com/v1/$path", put = put, key = key) }
        var answer = once()
        if (answer.first == 401) { key = account.key(stale = key); answer = once() }
        val (code, text) = answer
        return when (code) {
            in 200..299 -> text
            401 -> throw Trouble(Trouble.Kind.SignedOut, path)
            403 -> throw Trouble(Trouble.Kind.Refused, "$path: $text")
            404 -> throw Trouble(Trouble.Kind.Missing, path)
            else -> throw Trouble(if (code == 429 || code >= 500) Trouble.Kind.Busy else Trouble.Kind.Other, "$path: $code $text")
        }
    }

    companion object {
        private const val WAIT = 12_000

        /** The answer's code and text. Posts [form] or the JSON in [post], or puts the JSON in [put], when there is one. */
        internal fun send(address: String, form: String? = null, put: String? = null, key: String? = null, agent: String? = null, post: String? = null, wait: Int = WAIT): Pair<Int, String> = try {
            val c = URL(address).openConnection() as HttpURLConnection
            c.connectTimeout = WAIT; c.readTimeout = wait
            if (key != null) c.setRequestProperty("Authorization", "Bearer $key")
            if (agent != null) c.setRequestProperty("User-Agent", agent)
            (form ?: put ?: post)?.let { body ->
                c.doOutput = true
                if (put != null) c.requestMethod = "PUT"
                c.setRequestProperty("Content-Type", if (form == null) "application/json" else "application/x-www-form-urlencoded")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            code to (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        } catch (e: IOException) { throw Trouble(Trouble.Kind.Offline, e.toString()) }
    }
}

/** Turns Spotify's answers into our own small types. Anything missing or withdrawn is left out. */
internal object Read {
    fun <T> page(o: JSONObject, make: (JSONObject, Int) -> T?): Page<T> {
        val list = o.optJSONArray("items") ?: JSONArray()
        val from = o.optInt("offset")
        val total = o.optInt("total", from + list.length())
        val items = (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let { make(it, from + i) } }
        return Page(items, (from + list.length()).takeIf { list.length() > 0 && it < total }, total)
    }

    fun playlist(o: JSONObject, at: Int): Shelf? {
        val uri = o.text("uri") ?: return null
        val count = (o.optJSONObject("items") ?: o.optJSONObject("tracks"))?.optInt("total") ?: 0
        return Shelf(uri, o.text("name") ?: "Playlist", o.optJSONObject("owner")?.text("display_name").orEmpty(), picture(o), Shelf.Kind.Playlist, count, picture(o, 0))
    }

    fun album(o: JSONObject, at: Int): Shelf? = o.text("uri")?.let { Shelf(it, o.text("name").orEmpty(), artists(o), picture(o), Shelf.Kind.Album, o.optInt("total_tracks"), picture(o, 0), people(o), o.text("release_date").orEmpty().take(4)) }

    fun artist(o: JSONObject, at: Int): Shelf? = o.text("uri")?.let { Shelf(it, o.text("name").orEmpty(), "", picture(o), Shelf.Kind.Artist, cover = picture(o, 0)) }

    /** A row of a playlist or of the liked songs. The song sits under "item", in older answers under "track". */
    fun entry(o: JSONObject, at: Int): Track? = (o.optJSONObject("item") ?: o.optJSONObject("track"))?.let { track(it, at) }

    fun track(o: JSONObject, at: Int, album: String? = null, picture: String? = null, cover: String? = picture): Track? {
        val uri = o.text("uri") ?: return null
        val of = o.optJSONObject("album")
        val by = artists(o).ifEmpty { o.optJSONObject("show")?.text("name").orEmpty() }
        return Track(
            uri, o.text("name").orEmpty(), by, album ?: of?.text("name").orEmpty(), picture ?: picture(of) ?: picture(o), o.optLong("duration_ms"), at,
            o.optBoolean("is_playable", true) && !o.optBoolean("is_local") && !uri.startsWith("spotify:local"),
            o.optJSONArray("artists")?.optJSONObject(0)?.text("name") ?: by, people(o), cover ?: picture(of, 0) ?: picture(o, 0),
        )
    }

    /** The artists that have a page of their own. */
    private fun people(o: JSONObject) = o.optJSONArray("artists")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { p -> Artist(p.text("uri") ?: return@mapNotNull null, p.text("name") ?: return@mapNotNull null) } } }.orEmpty()
    private fun artists(o: JSONObject) = o.optJSONArray("artists")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.text("name") } }.orEmpty().joinToString(", ")

    /** They come largest first. The middle one of three, about 300 pixels, is right for lists. */
    private fun picture(o: JSONObject?, size: Int = 1): String? = o?.optJSONArray("images")?.let { a -> a.optJSONObject(minOf(size, a.length() - 1))?.text("url") }

    /** optString turns a null into the word "null". */
    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifEmpty { null }
}
