package app.bysmuth.spotify

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Finds songs and artists on Spotify that go with others. Spotify closed its own recommendations to new apps, so ListenBrainz says what
 * people play together, and Spotify's catalogue supplies the songs.
 */
class Discovery(private val web: Web) {
    private val similar = Similar()
    private val few = Semaphore(4)                                         // Spotify limits how much it may be asked at once

    /** Up to [count] songs like [seeds], taking turns between them. With [unheard], none that the listener has saved already. */
    suspend fun like(seeds: List<Track>, unheard: Boolean, count: Int = 20): List<Track> = coroutineScope {
        val known = seeds.map { s -> async { similar.find(s.title, s.lead) } }.awaitAll()
        val lists = known.map { id -> async { id?.let { similar.songs(it) }.orEmpty() } }.awaitAll()
        val songs = Blend.turns(lists, seeds.map { it.title to it.lead }, if (seeds.size > 1) 2 else 3, 50)
        var found = web.tracks(similar.onSpotify(songs))
        if (found.size < count / 2) {                                      // little is known about the song, so go by who else its listeners play
            val names = seeds.zip(known).map { (s, id) -> async { around(id, s.lead, s.artists.firstOrNull { it.name == s.lead }?.uri) } }.awaitAll()
            found = found + Blend.turns(names).take(8).map { name -> async { few.withPermit { web.songsBy(name).take(2) } } }.awaitAll().flatten()
        }
        found = found.filter { it.playable }.distinctBy { Blend.key(it.title, it.lead) }.filter { t -> seeds.none { it.uri == t.uri } }
        if (unheard && found.isNotEmpty()) { val saved = web.saved(found.map { it.uri }); found = found.filterIndexed { i, _ -> !saved[i] } }
        found.take(count)
    }

    /** Artists whose listeners also play [artist]. [song] is one of theirs, and tells apart artists with the same name. */
    suspend fun artists(artist: Shelf, song: String, count: Int = 12): List<Shelf> = coroutineScope {
        val names = around(similar.find(song, artist.title), artist.title, artist.uri)
        names.take(count).map { name -> async { few.withPermit { web.artistNamed(name) } } }.awaitAll().filterNotNull().distinctBy { it.uri }.filter { it.uri != artist.uri }
    }

    /**
     * Names of artists near the one called [name], who made the song with ListenBrainz's [id]. When too few people play them to tell, these
     * are the artists they make songs with, and the ones near those.
     */
    private suspend fun around(id: String?, name: String, uri: String?): List<String> = coroutineScope {
        val near = (id ?: similar.find("", name))?.let { similar.artists(it, name) }.orEmpty()
        if (near.size >= 5) return@coroutineScope near
        val company = Blend.company(listOf(0, 10).map { from -> async { few.withPermit { web.songsBy(name, uri, from) } } }.awaitAll().flatten(), name)
        val beyond = company.take(2).map { other -> async { similar.find("", other)?.let { similar.artists(it, other) }.orEmpty() } }.awaitAll()
        (near + company.take(6) + Blend.turns(beyond)).distinctBy(Pick::plain).filter { Pick.plain(it) != Pick.plain(name) }
    }
}

/** ListenBrainz, an open database of what people listen to. It is told titles and names of artists, and nothing about the listener. */
internal class Similar {
    data class Song(val id: String, val title: String, val artist: String, val album: String)

    /** ListenBrainz's name for a song, or for another one by the same artist when it doesn't know this one. */
    suspend fun find(title: String, artist: String): String? {
        val by = Pick.plain(Pick.first(artist))
        val same = ask("recording-search/json?query=" + Uri.encode("${Pick.bare(title)} ${Pick.first(artist)}".trim())).filter { o -> Pick.plain(o.text("artist_credit_name").orEmpty()).let { it.isNotEmpty() && (by in it || it in by) } }
        return (same.firstOrNull { Pick.plain(Pick.bare(it.text("recording_name").orEmpty())) == Pick.plain(Pick.bare(title)) } ?: same.firstOrNull())?.text("recording_mbid")
    }

    suspend fun songs(id: String): List<Song> = ask("similar-recordings/json", JSONObject().put("recording_mbids", JSONArray().put(id)).put("algorithm", SONGS))
        .mapNotNull { o -> Song(o.text("recording_mbid") ?: return@mapNotNull null, o.text("recording_name") ?: return@mapNotNull null, o.text("artist_credit_name").orEmpty(), o.text("release_name").orEmpty()) }
        .filter { it.id != id }

    /** Spotify's ids for these songs. Those it doesn't have are left out. */
    suspend fun onSpotify(songs: List<Song>): List<String> {
        if (songs.isEmpty()) return emptyList()
        fun ids(o: JSONObject) = o.optJSONArray("spotify_track_ids")?.optString(0)?.ifEmpty { null }
        val known = HashMap<String, String>()
        for (o in ask("spotify-id-from-mbid/json", *songs.map { JSONObject().put("recording_mbid", it.id) }.toTypedArray())) ids(o)?.let { known[o.text("recording_mbid").orEmpty()] = it }
        val rest = songs.filter { it.id !in known }
        if (rest.isNotEmpty()) {
            val more = ask("spotify-id-from-metadata/json", *rest.map { JSONObject().put("artist_name", it.artist).put("release_name", it.album).put("track_name", it.title) }.toTypedArray())
            for (o in more) ids(o)?.let { id -> rest.firstOrNull { it.title == o.text("track_name") && it.artist == o.text("artist_name") }?.let { known[it.id] = id } }
        }
        return songs.mapNotNull { known[it.id] }.distinct()
    }

    /** The names of artists like the one called [name], who made the song with this [id]. */
    suspend fun artists(id: String, name: String): List<String> {
        val by = ask("recording-mbid-lookup/json", JSONObject().put("recording_mbid", id)).firstOrNull()?.optJSONArray("artists")?.objects().orEmpty()
        val one = (by.firstOrNull { Pick.plain(it.text("artist_credit_name").orEmpty()) == Pick.plain(name) } ?: by.firstOrNull())?.text("artist_mbid") ?: return emptyList()
        return ask("similar-artists/json", JSONObject().put("artist_mbids", JSONArray().put(one)).put("algorithm", ARTISTS)).filter { it.text("artist_mbid") != one }.mapNotNull { it.text("name") }
    }

    /** Asks about one or more things at once. Every answer is a list. */
    private suspend fun ask(path: String, vararg about: JSONObject): List<JSONObject> = withContext(Dispatchers.IO) {
        val (code, text) = Web.send("https://labs.api.listenbrainz.org/$path", post = if (about.isEmpty()) null else JSONArray(about.toList()).toString(), agent = "music-player", wait = 25_000)
        when {
            code in 200..299 -> try { JSONArray(text).objects() } catch (_: JSONException) { emptyList() }
            code == 429 || code >= 500 -> throw Trouble(Trouble.Kind.Busy, "similar: $code")
            else -> emptyList()
        }
    }

    private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifBlank { null }

    private companion object {
        const val SONGS = "session_based_days_7500_session_300_contribution_5_threshold_15_limit_50_skip_30"
        const val ARTISTS = "session_based_days_7500_session_300_contribution_5_threshold_10_limit_100_filter_True_skip_30"
    }
}

/** Puts several lists together. */
internal object Blend {
    /** The same for every version of a song: its bare title and first artist. */
    fun key(title: String, artist: String) = Pick.plain(Pick.bare(title)) + "|" + Pick.plain(Pick.first(artist))

    /** The other artists on these songs, those who are on most of them first. */
    fun company(songs: List<Track>, name: String): List<String> =
        songs.distinctBy { it.uri }.flatMap { it.artists }.map { it.name }.filter { Pick.plain(it) != Pick.plain(name) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }

    /** One from each list in turn. */
    fun <T> turns(lists: List<List<T>>): List<T> = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }.distinct()

    /** At most [most] songs, each once and no more than [each] by one artist, without those in [not]. */
    fun turns(lists: List<List<Similar.Song>>, not: List<Pair<String, String>>, each: Int, most: Int): List<Similar.Song> {
        val seen = not.mapTo(HashSet()) { (t, a) -> key(t, a) }
        val times = HashMap<String, Int>()
        return turns(lists).filter { s -> seen.add(key(s.title, s.artist)) && times.merge(Pick.plain(Pick.first(s.artist)), 1, Int::plus)!! <= each }.take(most)
    }
}
