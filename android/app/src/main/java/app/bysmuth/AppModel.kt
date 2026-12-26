package app.bysmuth

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.ui.graphics.toArgb
import app.bysmuth.glass.CoverColors
import app.bysmuth.glass.Disc
import app.bysmuth.glass.MeltArt
import app.bysmuth.library.Album
import app.bysmuth.library.Covers
import app.bysmuth.library.Entry
import app.bysmuth.library.Music
import app.bysmuth.library.MusicLibrary
import app.bysmuth.library.Playlist
import app.bysmuth.library.Playlists
import app.bysmuth.library.Song
import app.bysmuth.lyrics.LyricsStore
import app.bysmuth.player.Equalizer
import app.bysmuth.player.MusicPlayer
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap

enum class Look { Auto, Light, Dark }

class AppModel(app: Application) : AndroidViewModel(app) {
    private val kept = app.getSharedPreferences("bysmuth", Context.MODE_PRIVATE)
    private val library = MusicLibrary(app)
    val covers = Covers(app)
    val player = MusicPlayer(app)
    val lyrics = LyricsStore(app)

    private val allowed = MutableStateFlow(false)

    /** null until the first scan has finished. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val music: StateFlow<Music?> = allowed.flatMapLatest { if (it) library.music else emptyFlow() }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val look = MutableStateFlow(Look.entries.getOrElse(kept.getInt("look", 0)) { Look.Auto })
    /** The cover on a spinning disc instead of melting into the player. */
    val cd = MutableStateFlow(kept.getBoolean("cd", false))
    /** The light on the disc has been worked out, so it can be drawn without a pause. */
    val discReady = MutableStateFlow(false)
    val taste = MutableStateFlow(Taste.of(kept))
    val equalizer = Equalizer.of(app)
    /** Lives as long as the process, so a change made just before leaving is still written. */
    private val always = MainScope()
    val playlists = Playlists(app, always)
    val spotify = Spotify(app, always).also { it.takeOver = player::pause; it.mine = { player.state.value.playing } }
    val favorites: StateFlow<Set<Long>> = playlists.all.map { all -> all?.firstOrNull()?.entries?.mapTo(HashSet()) { it.songId }.orEmpty() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        player.connect()
        viewModelScope.launch(Dispatchers.Default) { cd.first { it }; Disc.prepare(); discReady.value = true }
        viewModelScope.launch {                     // favorites from before there were playlists
            val old = kept.getStringSet("favorites", null)?.mapNotNull { it.toLongOrNull() } ?: return@launch
            val list = playlists.all.first { it != null }!!.first()
            playlists.setEntries(list.id, (list.entries + old.map { Entry(it, "") }).distinctBy { it.songId })
            kept.edit { remove("favorites") }
        }
    }

    fun allowMusic() { allowed.value = true }

    fun setLook(l: Look) { look.value = l; kept.edit { putInt("look", l.ordinal) } }

    fun setCd(on: Boolean) { cd.value = on; kept.edit { putBoolean("cd", on) } }

    fun setTaste(t: Taste) { taste.value = t; t.keep(kept) }

    fun toggleFavorite(song: Song) {
        if (song.id in favorites.value) playlists.remove(Playlist.FAVORITES, song) else playlists.add(Playlist.FAVORITES, listOf(song))
    }

    // Main thread only, so two screens asking for the same cover share the work.
    private val full = LruCache<String, Deferred<MeltArt>>(5)
    private val cards = LruCache<String, Deferred<MeltArt>>(12)
    private val small = LruCache<String, Bitmap>(300)              // stand-ins and washes, 64 KB each at most

    suspend fun art(album: Album): MeltArt = prepare(full, "${album.id}") { MeltArt.of(covers.full(album, 1024) ?: standIn(album, 512)) }
    suspend fun cardArt(album: Album): MeltArt = prepare(cards, "${album.id}") { MeltArt.of(covers.thumb(album) ?: standIn(album, 256), 384) }
    suspend fun art(list: Playlist, songs: List<Song>): MeltArt = prepare(full, washKey(list, songs)) { MeltArt.of(wash(list, songs, 512)) }

    fun cachedThumb(album: Album): Bitmap? = covers.cachedThumb(album) ?: small["${album.id}"]
    suspend fun thumb(album: Album): Bitmap = covers.thumb(album) ?: small["${album.id}"] ?: withContext(Dispatchers.Default) { standIn(album, 128) }.also { small.put("${album.id}", it) }

    fun cachedThumb(list: Playlist, songs: List<Song>): Bitmap? = small[washKey(list, songs)]
    suspend fun thumb(list: Playlist, songs: List<Song>): Bitmap = washKey(list, songs).let { key -> small[key] ?: withContext(Dispatchers.Default) { wash(list, songs, 128) }.also { small.put(key, it) } }

    private suspend fun prepare(cache: LruCache<String, Deferred<MeltArt>>, key: String, make: suspend () -> MeltArt): MeltArt =
        (cache[key] ?: viewModelScope.async(Dispatchers.Default) { make() }.also { cache.put(key, it) }).await()

    /** The screen is gone: keep only what the player needs to come back quickly. */
    fun trim() {
        cards.evictAll(); covers.trim(); full.trimToSize(2)
        // Pictures live outside the app's own heap, so a quiet app in the background would hold on to old ones for long.
        viewModelScope.launch(Dispatchers.Default) { delay(400); Runtime.getRuntime().gc() }
    }

    private fun washKey(list: Playlist, songs: List<Song>) = "list ${list.id} ${list.name} ${songs.firstOrNull()?.albumId} ${songs.lastOrNull()?.albumId}"

    /** A playlist has no cover of its own, so it gets a soft wash in the colours of its first and last song. */
    private suspend fun wash(list: Playlist, songs: List<Song>, n: Int): Bitmap {
        if (list.isFavorites) return paint(n, 0xFFE8476B.toInt(), 0xFF7A1F4C.toInt(), 0xFFFF9C8A.toInt()).also { b ->
            val star = PathParser.createPathFromPathData(Icons.STAR)
            val k = n * .5f / 24
            star.transform(Matrix().apply { setScale(k, k); postTranslate(n * .25f, n * .25f) })
            Canvas(b).drawPath(star, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; alpha = 235 })
        }
        suspend fun colors(s: Song?) = s?.let { music.value?.album(it.albumId) }?.let { CoverColors.of(covers.thumb(it) ?: standIn(it, 64)) }
        val first = colors(songs.firstOrNull())
        val last = colors(songs.lastOrNull { it.albumId != songs.first().albumId }) ?: first
        if (first == null || last == null) return hued(list.name.hashCode(), n)
        return paint(n, first.tone.toArgb(), last.ink.toArgb(), last.tone.toArgb())
    }

    override fun onCleared() = player.disconnect()

    companion object {
        /** A soft two-colour picture for albums that have none. The same album always gets the same one. */
        fun standIn(album: Album, n: Int): Bitmap = hued((album.title + album.artist).hashCode(), n)

        private fun hued(seed: Int, n: Int): Bitmap {
            val hue = seed.mod(360).toFloat()
            fun c(shift: Float, s: Float, l: Float) = ColorUtils.HSLToColor(floatArrayOf((hue + shift).mod(360f), s, l))
            return paint(n, c(0f, .55f, .52f), c(46f, .6f, .30f), c(-30f, .7f, .68f))
        }

        private fun paint(n: Int, from: Int, to: Int, glow: Int): Bitmap {
            val b = createBitmap(n, n)
            val canvas = Canvas(b)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
            p.shader = LinearGradient(0f, 0f, n * .4f, n.toFloat(), from, to, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, n.toFloat(), n.toFloat(), p)
            p.shader = RadialGradient(n * .74f, n * .30f, n * .55f, glow, glow and 0xFFFFFF, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, n.toFloat(), n.toFloat(), p)
            return b
        }
    }
}
