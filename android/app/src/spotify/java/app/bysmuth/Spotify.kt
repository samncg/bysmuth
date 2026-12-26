package app.bysmuth

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import app.bysmuth.glass.CoverColors
import app.bysmuth.glass.MeltArt
import app.bysmuth.spotify.Account
import app.bysmuth.spotify.Artist
import app.bysmuth.spotify.Discovery
import app.bysmuth.spotify.Page
import app.bysmuth.spotify.Remote
import app.bysmuth.spotify.Shelf
import app.bysmuth.spotify.Track
import app.bysmuth.spotify.Trouble
import app.bysmuth.spotify.Web
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A list that arrives in parts. It lives in memory only and is asked for again after a while. */
@Stable
internal class Rows<T>(private val scope: CoroutineScope, private val part: suspend (from: Int) -> Page<T>) {
    val items = mutableStateListOf<T>()
    var total by mutableIntStateOf(-1); private set
    var trouble by mutableStateOf<Trouble.Kind?>(null); private set
    var busy by mutableStateOf(false); private set
    private var next: Int? = 0
    private var job: Job? = null
    private var asOf = 0L

    fun more() {
        val from = next ?: return
        if (job?.isActive == true) return
        busy = true
        job = scope.launch {
            try {
                val p = part(from)
                if (from == 0) { items.clear(); asOf = System.currentTimeMillis() }
                items += p.items; total = p.total; next = p.next; trouble = null
            } catch (t: Trouble) { android.util.Log.w("Spotify", "list", t); trouble = t.kind }
            busy = false
        }
    }

    /** Asks only when nothing has been asked yet, or it went wrong. */
    fun once() { if (total < 0 && !busy) more() }

    /** Asks again from the start once the answer is five minutes old. What is there stays on screen meanwhile. */
    fun fresh(now: Boolean = false) { if (now || trouble != null || System.currentTimeMillis() - asOf > 300_000) { if (job?.isActive != true) next = 0; more() } }
    fun clear() { job?.cancel(); busy = false; items.clear(); total = -1; trouble = null; next = 0; asOf = 0 }
}

/** What an artist's page shows besides their songs. */
internal class Works(val albums: Rows<Shelf>, val singles: Rows<Shelf>, val alike: Rows<Shelf>)

/** A page within the Spotify page: one album, playlist or artist, or everything of a kind. [depth] is how many pages it is from the front. */
internal class Inside(val depth: Int, shelf: Shelf? = null, val tracks: Rows<Track>? = null, val all: Shelf.Kind? = null, private val first: CoverColors? = null, val works: Works? = null) {
    var shelf by mutableStateOf(shelf)
    val key = "$depth ${shelf?.uri ?: all?.name}"
    val list = LazyListState()
    val cover get() = shelf?.cover ?: shelf?.picture
    /** Whether all of an artist's songs are shown, instead of the first few. */
    var every by mutableStateOf(false)
    /** Whether everything about the artist has arrived, or won't. */
    var known by mutableStateOf(shelf?.kind != Shelf.Kind.Artist)
    /** Whether the page begins with a picture. An artist's may still be on its way. */
    val pictured get() = cover != null || shelf?.kind == Shelf.Kind.Artist
    var art by mutableStateOf<MeltArt?>(null)
    val colors: CoverColors? get() = art?.colors ?: first                    // the small cover in the list already knows them
}

/**
 * The Spotify part, kept apart from the listener's own music. The Spotify app plays; Bysmuth only controls it.
 * Builds for the store have an empty stand-in under the same name, in src/store.
 */
@Stable
class Spotify(app: Application, private val scope: CoroutineScope) {
    private val account = Account(app)
    internal val web = Web(account)
    internal val remote = Remote(app)
    internal val words = SpotifyLyrics()

    val offered get() = Account.registered
    val linked: StateFlow<Boolean> = account.signedIn
    /** The last music that played came from Spotify, so the bar belongs to Spotify. */
    var inFront by mutableStateOf(false); private set
    val deep: Boolean get() = inside != null
    /** Whether going back stays within the Spotify page: to the page before, or from a search to the front. */
    val hasBack: Boolean get() = deep || query.isNotEmpty()
    /** The listener scrolls through lyrics or songs. */
    val browsing: Boolean get() = words.browsing || inside?.list?.isScrollInProgress == true
    /** How far the open album or playlist is scrolled. */
    fun at(): Int = inside?.list?.at() ?: 0
    /** The colours of the open album or playlist, if it has a cover. */
    val colors: CoverColors? get() = inside?.colors

    /** Pauses the listener's own music, and tells whether it is playing. */
    var takeOver: () -> Unit = {}
    var mine: () -> Boolean = { false }

    // the pages that are open on top of the front page, and what is being searched there, so that going back finds everything as it was
    private val pages = mutableStateListOf<Inside>()
    internal val inside: Inside? get() = pages.lastOrNull()
    internal var query by mutableStateOf("")
    /** The words that were searched, with a [Found] or the [Trouble.Kind] that came of it. */
    internal var answer by mutableStateOf<Pair<String, Any?>>("" to null)
    internal suspend fun search(words: String) { answer = words to try { web.search(words) } catch (t: Trouble) { t.kind } }

    private val discovery = Discovery(web)
    /** Songs the listener may not know yet, and the liked songs they go with. */
    internal val finds: Rows<Track> = Rows(scope) { discover() }
    internal var because by mutableStateOf<List<Track>>(emptyList()); private set

    private suspend fun discover(): Page<Track> {
        val first = web.tracks(Liked)
        val some = if (first.total > 50) web.tracks(Liked, (0..first.total - 50).random()).items else emptyList()
        val seeds = (first.items + some).filter { it.playable }.distinctBy { it.uri }.shuffled().distinctBy { it.lead }.take(9).chunked(3)
        var best = emptyList<Track>()
        for (three in seeds) {                                                // songs that few people play may lead nowhere, so try others then
            val found = discovery.like(three, unheard = true)
            if (found.size > best.size) { best = found; because = three }
            if (best.size >= 8) break
        }
        return Page(best, null, best.size)
    }
    internal var problem by mutableStateOf<String?>(null)                    // why signing in didn't work
    internal val playlists = Rows(scope, web::playlists)
    internal val albums = Rows(scope, web::albums)
    private var shown = false

    init {
        scope.launch { Account.answer.collect { if (it != null) { Account.answer.value = null; signedIn(it) } } }
        scope.launch { remote.now.map { it?.playing == true }.distinctUntilChanged().collect { if (it && !mine()) inFront = true } }
        scope.launch { remote.now.collect { if (it == null) inFront = false } }                // Spotify was closed, or has nothing loaded
        scope.launch { linked.collect { if (!it) clear() } }
    }

    fun start() { shown = true; if (linked.value) remote.join() }
    /** Spotify asks apps to let go when they leave the screen. The music goes on, with Spotify's own notification. */
    fun stop() { shown = false; remote.leave() }
    fun mineStarted() { inFront = false }
    fun back() { if (deep) pages.removeAt(pages.lastIndex) else query = "" }
    fun toFront() = pages.clear()
    /** Whether going back closed something within the player, instead of the player itself. */
    fun backInPlayer(): Boolean = words.nudging.also { words.nudging = false }

    internal fun signIn(context: Context) { problem = null; if (!open(context, account.question())) problem = "Signing in needs a browser, and this device has none." }

    private suspend fun signedIn(answer: android.net.Uri) {
        try {
            if (account.finish(answer)) { problem = null; if (shown) remote.join() } else problem = "Spotify wasn't connected, because access wasn't given."
        } catch (t: Trouble) {
            android.util.Log.w("Spotify", "signing in", t)
            problem = if (t.kind == Trouble.Kind.Offline) "There is no internet connection. Try again when you're online." else "Spotify didn't accept the sign-in. Try again."
        }
    }

    /** Forgets the account and everything that came from it. */
    internal fun disconnect() { account.forget(); clear() }
    private fun clear() { remote.forget(); words.clear(); inFront = false; pages.clear(); query = ""; answer = "" to null; playlists.clear(); albums.clear(); finds.clear(); because = emptyList(); pictures.evictAll(); melts.evictAll() }

    internal fun openAll(kind: Shelf.Kind) { pages += Inside(pages.size + 1, all = kind) }

    internal fun open(shelf: Shelf) {
        if (inside?.shelf?.uri == shelf.uri) return
        val colors = shelf.picture?.let(::cached)?.let { CoverColors.of(it.asAndroidBitmap()) }
        if (shelf.kind != Shelf.Kind.Artist) { pages += Inside(pages.size + 1, shelf, Rows(scope) { web.tracks(shelf, it) }.also { it.more() }, first = colors); return }
        val songs = Rows(scope) { from -> val all = (web.songsBy(shelf.title, shelf.uri) + web.songsBy(shelf.title, shelf.uri, 10)).distinctBy { it.title }; Page(all, null, all.size) }
        val works = Works(
            Rows(scope) { web.releases(shelf, singles = false, it) }, Rows(scope) { web.releases(shelf, singles = true, it) },
            Rows(scope) { from -> discovery.artists(shelf, songs.items.firstOrNull()?.title.orEmpty()).let { Page(it, null, it.size) } },
        )
        val page = Inside(pages.size + 1, shelf, songs, first = colors, works = works)
        pages += page
        songs.more(); works.albums.more(); works.singles.more()
        if (shelf.cover == null || shelf.cover == shelf.picture) scope.launch { try { page.shelf = web.artist(shelf.id) } catch (t: Trouble) { android.util.Log.w("Spotify", "artist", t) }; page.known = true } else page.known = true
    }
    internal fun open(artist: Artist) = open(Shelf(artist.uri, artist.name, "", null, Shelf.Kind.Artist))

    /** Opens a list of songs that go with this one. */
    internal fun openLike(track: Track) {
        val mix = Shelf("like:${track.uri}", "Songs like “${track.title}”", "", track.picture, Shelf.Kind.Mix, cover = track.cover)
        pages += Inside(pages.size + 1, mix, Rows(scope) { discovery.like(listOf(track), unheard = false).let { Page(it, null, it.size) } }.also { it.more() }, first = track.picture?.let(::cached)?.let { CoverColors.of(it.asAndroidBitmap()) })
    }

    internal fun play(uri: String, at: Int = -1) { shuffling?.cancel(); takeOver(); inFront = true; remote.play(uri, at) }
    /**
     * Spotify's Android library ignores the position in the liked songs, so these go through the web: the song and those around it,
     * as a list. That needs a Spotify app that is already playing something, so the song starts by itself first when there is none.
     * If the web refuses, the song stays on its own.
     */
    internal fun playFrom(list: List<Track>, track: Track) {
        shuffling?.cancel(); takeOver(); inFront = true
        val able = list.filter { it.playable }
        val at = able.indexOf(track)
        val from = (at - 20).coerceAtLeast(0)
        val part = able.drop(from).take(100).map { it.uri }
        scope.launch {
            try {
                try { web.play(part, at - from) } catch (t: Trouble) {
                    remote.play(track.uri)
                    if (t.kind != Trouble.Kind.Missing) throw t
                    withTimeoutOrNull(4_000) { remote.now.first { it?.playing == true } } ?: return@launch
                    web.play(part, at - from)
                }
            } catch (t: Trouble) { android.util.Log.w("Spotify", "liked songs", t) }
        }
    }
    /**
     * Plays a list in random order, beginning anywhere in it. Spotify remembers shuffle for each list and brings that back a moment
     * after the list has loaded, so this looks whether it is really on. The liked songs always begin at the same song, so there it moves on once.
     */
    internal fun shuffle(shelf: Shelf, size: Int) {
        val anywhere = shelf.kind != Shelf.Kind.Liked && size > 0
        val before = remote.now.value
        play(shelf.uri, if (anywhere) (0 until size).random() else -1)
        shuffling = scope.launch {
            withTimeoutOrNull(4_000) { remote.now.first { it?.playing == true && it !== before } } ?: return@launch
            for (look in 0..5) {
                delay(500)
                val now = remote.now.value
                if (now == null || !now.can.shuffle || now.shuffle && look > 0) break
                if (!now.shuffle) remote.setShuffle(true)
            }
            if (!anywhere) remote.next()
        }
    }
    private var shuffling: Job? = null
    internal fun toggle() { if (remote.now.value?.playing != true) takeOver(); remote.toggle() }

    /** Shows something in the Spotify app, or the app itself. */
    internal fun show(context: Context, uri: String? = null) {
        if (uri == null || !open(context, Intent(Intent.ACTION_VIEW, uri.toUri()).setPackage(APP))) context.packageManager.getLaunchIntentForPackage(APP)?.let { open(context, it) }
    }
    internal fun install(context: Context) { if (!open(context, Intent(Intent.ACTION_VIEW, "market://details?id=$APP".toUri()))) open(context, Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$APP".toUri())) }
    internal fun page(context: Context, address: String) = open(context, Intent(Intent.ACTION_VIEW, address.toUri()))

    private fun open(context: Context, what: Intent) = try { context.startActivity(what); true } catch (_: ActivityNotFoundException) { false }

    // Covers in memory only, about 25 MB at most
    private val pictures = object : LruCache<String, ImageBitmap>(25_000_000) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 }
    internal fun cached(address: String): ImageBitmap? = pictures[address]
    internal suspend fun picture(address: String): ImageBitmap? = pictures[address] ?: keep(address, web.picture(address))
    private fun keep(key: String, b: Bitmap?) = b?.asImageBitmap()?.also { pictures.put(key, it) }

    // The last few covers of songs and albums, made ready to melt. They stay in memory only as well.
    private val melts = LruCache<String, MeltArt>(6)
    /** The cover of what is playing comes from the Spotify app itself. */
    internal suspend fun melt(art: String?): MeltArt = melted(art, remote::cover)
    internal suspend fun meltPicture(address: String?): MeltArt = melted(address, web::picture)
    private suspend fun melted(key: String?, load: suspend (String) -> Bitmap?): MeltArt {
        if (key == null) return plain()
        return melts[key] ?: load(key)?.let { b -> withContext(Dispatchers.Default) { MeltArt.of(b) } }?.also { melts.put(key, it) } ?: plain()
    }
    /** For what has no cover. */
    private suspend fun plain() = withContext(Dispatchers.Default) { MeltArt.of(Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(CoverColors.Neutral.ink.toArgb()) }) }

    private companion object { const val APP = "com.spotify.music" }
}
