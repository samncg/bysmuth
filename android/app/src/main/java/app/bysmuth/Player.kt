package app.bysmuth

import android.view.Window
import android.widget.Toast
import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.preferredFrameRate
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bysmuth.glass.CoverColors
import app.bysmuth.glass.MeltArt
import app.bysmuth.glass.backdropSource
import app.bysmuth.glass.rememberBackdrop
import app.bysmuth.library.Song
import app.bysmuth.lyrics.LyricsStore
import app.bysmuth.player.Playback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How far the player is open (0 is the bar, 1 the full screen), and the covers moving through it. */
@Stable
class Stage(private val scope: CoroutineScope, val cd: State<Float>, private val screen: () -> Float) {
    val open = Animatable(0f)

    // the picture in the bar, and the one it is fading into
    var bar by mutableStateOf<MeltArt?>(null)
    var barNext by mutableStateOf<MeltArt?>(null)
    val barFade = Animatable(0f)

    // the picture in the player, and its neighbour, side is where that neighbour sits
    var cover by mutableStateOf<MeltArt?>(null)
    var other by mutableStateOf<MeltArt?>(null)
    var side by mutableFloatStateOf(0f)
    val shift = Animatable(0f)
    /** A finger is moving the player or its cover. */
    var held by mutableStateOf(false)
    val moving: Boolean get() = held || open.isRunning || shift.isRunning || barFade.isRunning

    val visible by derivedStateOf { open.value > .002f }
    /** The player hides everything behind it. */
    val covers by derivedStateOf { open.value > .998f }

    val spin = Spin()
    /** From the moment CD mode is turned on until its disc has faded out again. */
    val withDisc by derivedStateOf { cd.value > 0f }

    /** 1 when the last skip went forward, -1 when it went back. */
    var direction by mutableIntStateOf(1)

    fun settle(toOpen: Boolean, velocity: Float = 0f) = scope.launch {
        open.animateTo(if (toOpen) 1f else 0f, spring(.89f, 230f, .0015f), velocity / screen())
    }
    fun pull(to: Float) = scope.launch { open.snapTo(to.coerceIn(0f, 1f)) }
    fun slide(to: Float) = scope.launch { shift.snapTo(to) }
    fun rest(velocity: Float = 0f) = scope.launch { shift.animateTo(0f, spring(.96f, 144f, .001f), velocity); other = null }

    /** The dragged-in neighbour becomes the cover. The positions on screen don't change, only which is which. */
    fun take(velocity: Float) = scope.launch {
        val old = cover
        val at = shift.value + side
        cover = other; other = old; side = -side
        shift.snapTo(at)
        rest(velocity)
    }

    suspend fun show(art: MeltArt) {
        if (barNext != null) { if (barFade.value > .5f) bar = barNext; barNext = null }
        if (cover == null || open.value < .5f) { cover = art; other = null; shift.snapTo(0f) }
        else if (cover !== art) {
            other = cover; cover = art; side = -direction.toFloat()
            shift.snapTo(direction.toFloat())
            rest()
        }
        if (bar == null) bar = art
        else if (bar !== art) {
            barFade.snapTo(0f); barNext = art
            barFade.animateTo(1f, tween(520))
            bar = art; barNext = null
        }
    }
}

@Composable
fun Player(model: AppModel, window: Window) {
    val c0 = LocalPalette.current
    val music = model.music.collectAsStateWithLifecycle().value ?: return Box(Modifier.fillMaxSize().background(c0.background))
    val playback by model.player.state.collectAsStateWithLifecycle()
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val lists = model.playlists.all.collectAsStateWithLifecycle().value.orEmpty()
    val look by model.look.collectAsStateWithLifecycle()
    val song = playback.songId?.let(music::song)
    val album = song?.let { music.album(it.albumId) }
    val spotify = model.spotify
    val linked by spotify.linked.collectAsStateWithLifecycle()
    LifecycleStartEffect(spotify) { spotify.start(); onStopOrDispose { spotify.stop() } }
    LaunchedEffect(playback.playing) { if (playback.playing) spotify.mineStarted() }

    var page by rememberSaveable { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    val opened = remember(openKey, music, lists) {
        val id = openKey?.drop(1)?.toLongOrNull()
        when (openKey?.firstOrNull()) {
            'a' -> music.album(id!!)?.let { Detail(it.key, it.title, it.artist, it.year, it.songs, album = it) }
            'p' -> lists.firstOrNull { it.id == id }?.let { l -> l.songs(music).let { Detail(l.key, l.name, count(it.size, "song"), 0, it, list = l) } }
            else -> null
        }
    }
    var editing by remember(openKey) { mutableStateOf(false) }
    val overlay = remember { Overlay() }
    val home = rememberLazyListState(); val reel = rememberLazyListState(); val library = rememberLazyListState(); val search = rememberLazyListState(); val settings = rememberLazyListState(); val far = rememberLazyListState()
    LaunchedEffect(linked) { if (!linked && page == SPOTIFY) page = 3 }
    val detail = remember(openKey) { LazyListState() }
    var openedColors by remember(openKey) { mutableStateOf<CoverColors?>(null) }

    var fast by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().preferredFrameRate(if (fast) FrameRateCategory.High else FrameRateCategory.Default).background(c0.background)) {
        val density = LocalDensity.current
        val width = maxWidth
        val height = maxHeight
        val scope = rememberCoroutineScope()
        val tall = with(density) { height.toPx() }
        val nowTall by rememberUpdatedState(tall)
        val inCdMode by model.cd.collectAsStateWithLifecycle()
        val discReady by model.discReady.collectAsStateWithLifecycle()
        val taste by model.taste.collectAsStateWithLifecycle()
        val cd = animateFloatAsState(if (inCdMode && discReady) 1f else 0f, spring(1f, 90f, .002f), label = "cd")
        val stage = remember(scope) { Stage(scope, cd) { nowTall } }
        val other = remember(scope) { Stage(scope, cd) { nowTall } }                 // the same for Spotify's player
        val hidden = { stage.covers || other.covers }
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val dockGap = maxOf(14.dp, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 2.dp)
        val barSide = maxOf(14.dp, (width - Wide) / 2)           // on wide screens the bars stay in the middle
        val padding = PaddingValues(top = status + 14.dp, bottom = dockGap + (if (song == null && !spotify.inFront) 68.dp else 138.dp) + 20.dp)

        LaunchedEffect(album?.id) { album?.let { stage.show(model.art(it)) } }
        // have the neighbours ready, so a skip never waits for its picture
        var before by remember { mutableStateOf<MeltArt?>(null) }
        var after by remember { mutableStateOf<MeltArt?>(null) }
        LaunchedEffect(playback.queue, playback.at, music) {
            suspend fun near(step: Int) = playback.queue.getOrNull(playback.at + step)?.let(music::song)?.let { music.album(it.albumId) }?.let { model.art(it) }
            after = null; before = null
            after = near(1)
            before = near(-1)
        }

        val colors = stage.cover?.colors
        val c = remember(c0, colors) { if (colors == null) c0 else c0.copy(accent = if (c0.dark) colors.tone else colors.ink) }
        val pages = rememberBackdrop()
        val everything = rememberBackdrop()
        val context = LocalContext.current
        val say = { text: String -> Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
        val haptic = LocalHapticFeedback.current

        val desk = remember(model) { LyricsDesk(model.lyrics, lyricsFinder(), model.player, scope, overlay, say) }
        desk.song = song
        desk.mayLook = taste.lookUp
        LaunchedEffect(song?.id, desk.open, taste.lookUp) { if (song != null && desk.open) desk.load(song) }
        // Android would run all of this at 60 frames a second. Ask for the screen's best, but only while something moves.
        LaunchedEffect(stage, detail) { snapshotFlow { stage.moving || other.moving || desk.browsing || spotify.browsing || listOf(home, reel, library, search, settings, far, detail).any { it.isScrollInProgress } }.collect { fast = it } }
        val focus = LocalFocusManager.current
        LaunchedEffect(stage) { snapshotFlow { stage.visible || other.visible }.collect { if (it) focus.clearFocus() } }           // the keyboard must not stay over the player
        val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(desk::fileChosen) }
        val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { uri -> desk.folderChosen(uri, desk.song) } }
        desk.pickFile = { try { file.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { say("This device has no file picker") } }       // .lrc has no type Android knows
        desk.pickFolder = { try { folder.launch(desk.song?.let { LyricsStore.startAt(it) }) } catch (_: ActivityNotFoundException) { say("This device has no file picker") } }

        val actions = remember(model, music, lists) { Actions(model, music, lists, overlay, say) { openKey = it; stage.settle(false) } }
        val go = remember(actions) {
            PageActions(
                open = { openKey = it },
                play = { songs, at, shuffle -> stage.direction = 1; model.player.play(songs, at, shuffle) },
                menu = { s, from, list -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); overlay.menu = Menu(actions.forSong(s, from, list, inAlbum = openKey == "a${s.albumId}"), from) },
            )
        }

        // an open album or playlist has the colour of its cover, and what lies over the page follows that. At its top that is the cover itself
        val pageColors = if (opened != null) openedColors else if (page == SPOTIFY) spotify.colors else null
        val behind = remember(c, pageColors) { pageColors?.look() ?: c }
        val topIsDark by remember(behind, pageColors, opened, detail) {
            derivedStateOf { pageColors?.topIsDark?.takeIf { (if (opened != null) detail.at() else spotify.at()) < tall * .3f } ?: behind.dark }
        }

        CompositionLocalProvider(LocalPalette provides c, LocalBackdrop provides pages, LocalOverlay provides overlay, LocalTaste provides taste) {
        Box(Modifier.fillMaxSize().backdropSource(everything, c.background) { overlay.menu != null }) {
            Box(Modifier.fillMaxSize().drawWithContent { if (!hidden()) drawContent() }.backdropSource(pages, c.background)) {
                Crossfade(page, animationSpec = tween(180), label = "page") { p ->
                    when (p) {
                        0 -> HomePage(model, music, width, home, reel, padding, go)
                        1 -> LibraryPage(model, music, width, lists, song?.id, tab, { if (tab != it) { tab = it; library.requestScrollToItem(0) } }, library, padding, go)
                        2 -> SearchPage(model, music, song?.id, search, padding, go)
                        SPOTIFY -> SpotifyPage(spotify, far, padding, minOf(width, height * .5f))
                        else -> SettingsPage(model, music, look, desk, linked, settings, padding)
                    }
                }
                if (page != SPOTIFY) TopFade(status)                              // Spotify's pages bring their own
                AnimatedContent(opened, transitionSpec = { slideOver(targetState != null) }, contentKey = { it?.key }, label = "detail") { d ->
                    if (d != null) DetailPage(model, music, d, song?.id, detail, padding, width, minOf(width, height * .5f), editing, { openedColors = it }, go) else Box(Modifier.fillMaxSize())
                }
            }

            val corners = (if (topIsDark == behind.dark) behind else Palette(topIsDark)).eased()
            CompositionLocalProvider(LocalPalette provides corners) {
                val corner = Modifier.drawWithContent { if (!hidden()) drawContent() }
                if (opened == null && page == SPOTIFY && spotify.deep) RoundGlass(pages, Icons.Back, "Back", corner.padding(16.dp, status + 6.dp), { spotify.at() }) { spotify.back() }
                if (opened != null) RoundGlass(pages, Icons.Back, "Back", corner.padding(16.dp, status + 6.dp), { detail.at() }) { if (editing) editing = false else openKey = null }
                val right = corner.align(Alignment.TopEnd).padding(16.dp, status + 6.dp)
                if (editing) RoundGlass(pages, Icons.Check, "Done", right, { detail.at() }) { editing = false }
                else if (opened != null) RoundGlass(pages, Icons.More, "More options", right, { detail.at() }) { from -> overlay.menu = Menu(actions.forPage(opened, from) { editing = true }, from) }
                else if (page == 1) RoundGlass(pages, Icons.Plus, "New playlist", right, { library.at() }) { actions.newPlaylist(emptyList()) { tab = 2 } }
            }

            val watch = remember(home, reel, library, search, settings, far, detail) { { home.at() + reel.at() + library.at() + search.at() + settings.at() + far.at() + detail.at() + spotify.at() } }
            val dock = Modifier.drawWithContent { if (!hidden()) drawContent() }.align(Alignment.BottomCenter).padding(start = barSide, end = barSide, bottom = dockGap)
            CompositionLocalProvider(LocalPalette provides behind.eased()) {
            TabBar(pages, watch, page, linked, dock.offset { IntOffset(0, (maxOf(stage.open.value, other.open.value) * 130.dp.toPx()).roundToInt()) }) { if (it == SPOTIFY && page == SPOTIFY) spotify.toFront(); openKey = null; page = it }
            if (spotify.inFront) SpotifyBar(spotify, other, pages, watch, dock.padding(bottom = 78.dp))
            else if (song != null) NowBar(model, stage, pages, watch, song, playback, dock.padding(bottom = 78.dp))
            }

        val barTop = with(density) { (height - dockGap - 138.dp).toPx() }
        if (song != null && album != null) {
            // Always built, so opening never waits for it. While closed it sits below the screen and draws nothing.
            NowPlaying(
                model, music, stage, desk, song, album, playback, song.id in favorites, before, after,
                barSide, barTop, onMenu = { from -> overlay.menu = Menu(desk.choices(song, from) + actions.forPlaying(song, from), from) },
            )
        }
        SpotifyPlaying(spotify, other, barSide, barTop, cdChoice(inCdMode, model::setCd)) { openKey = null; page = SPOTIFY; other.settle(false) }
        }
        OverlayHost(model, music, overlay, everything)
        }

        // status bar icons stay readable over the picture behind them
        val view = LocalView.current
        val lightIcons by remember(c0.dark, behind, pageColors, opened, detail) {
            derivedStateOf {
                when {
                    other.open.value > .5f -> other.cover?.colors?.topIsDark ?: c0.dark
                    stage.open.value > .5f && desk.open -> c0.dark
                    stage.open.value > .5f -> stage.cover?.colors?.topIsDark ?: c0.dark
                    else -> topIsDark
                }
            }
        }
        LaunchedEffect(lightIcons) { WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !lightIcons }

        BackHandler(page != 0 && opened == null && !overlay.shown && stage.open.targetValue < .5f) { page = 0 }
        BackHandler(page == SPOTIFY && spotify.hasBack && opened == null && !overlay.shown) { spotify.back() }
        BackHandler(opened != null && !overlay.shown) { if (editing) editing = false else openKey = null }
        BackHandler(stage.open.targetValue > .5f && !overlay.shown) { if (desk.tapping != null || desk.nudging) desk.stop() else stage.settle(false) }

        BackHandler(other.open.targetValue > .5f && !overlay.shown) { if (!spotify.backInPlayer()) other.settle(false) }

        LaunchedEffect(music) { model.player.failed.collect { id -> Toast.makeText(context, "“${music.song(id)?.title ?: "This song"}” can't be played on this device", Toast.LENGTH_LONG).show() } }
    }
}

internal fun LazyListState.at() = firstVisibleItemIndex * 100_000 + firstVisibleItemScrollOffset
