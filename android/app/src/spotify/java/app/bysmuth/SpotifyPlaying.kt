package app.bysmuth

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.bysmuth.glass.Backdrop
import app.bysmuth.glass.Optics
import app.bysmuth.glass.rememberBackdrop
import app.bysmuth.spotify.Now
import app.bysmuth.spotify.Remote
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.max

/**
 * The bar while Spotify plays. It looks like the one for the listener's own music, with Spotify's mark beside the artist. A finger can
 * pull the player open, but not skip: only the buttons control what Spotify plays.
 */
@Composable
fun SpotifyBar(spotify: Spotify, stage: Stage, backdrop: Backdrop, watch: () -> Any?, modifier: Modifier) {
    val c = LocalPalette.current
    val now = spotify.remote.now.collectAsStateWithLifecycle().value
    val track = now?.track
    val link by spotify.remote.link.collectAsStateWithLifecycle()
    val melted = track != null && stage.bar != null
    Box(
        modifier.fillMaxWidth().height(60.dp)
            .graphicsLayer { alpha = (1 - stage.open.value * 5).coerceIn(0f, 1f) }
            .glassPanel(backdrop, Shapes.bar, if (melted) 0f else .84f, Optics(rim = 22.dp, height = 20.dp, depth = 18.dp), watch)
            .pointerInput(track != null) {
                if (track == null) return@pointerInput
                val reach = 640.dp.toPx()
                dragEither(
                    onStart = { stage.held = true },
                    onMove = { across, d -> if (!across) stage.pull(-d.y / reach) },
                    onEnd = { across, _, v -> stage.held = false; if (!across) stage.settle(stage.open.value > .22f || v.y < -900, -v.y) },
                )
            }
            .press(shrink = .985f) { if (track != null) stage.settle(true) }
            .semantics { contentDescription = if (track == null) "Spotify" else "Now playing on Spotify: ${track.title}, ${track.by}. Opens the player" },
    ) {
        if (melted) BarMelt(stage)
        Row(Modifier.fillMaxSize().padding(start = if (melted) 76.dp else 22.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SlidingLabel(track?.title ?: "Spotify", Type.row.copy(fontWeight = Type.button.fontWeight, fontSize = Type.button.fontSize * .95f), stage.direction)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    SpotifyMark(21.dp)
                    val state = if (link == Remote.Link.On) "Nothing is playing" else if (link == Remote.Link.Joining) "Connecting" else "Not connected"
                    SlidingLabel(track?.by ?: state, Type.small, stage.direction, c.ink.copy(alpha = if (c.dark) .86f else .78f))
                }
            }
            IconButton(if (now?.playing == true) Icons.Pause else Icons.Play, if (now?.playing == true) "Pause" else "Play", 48) { spotify.toggle() }
            Control(Icons.Next, "Next song", now?.can?.next == true, 50, 26) { stage.direction = 1; spotify.remote.next() }
        }
    }
}

/** A button that Spotify may switch off for this account or this song. */
@Composable
private fun Control(icon: ImageVector, label: String, may: Boolean, box: Int, glyph: Int, onClick: () -> Unit) =
    if (may) IconButton(icon, label, box, glyph, onClick = onClick)
    else Box(Modifier.size(box.dp), Alignment.Center) { Glyph(icon, "$label, not available", size = glyph.dp, color = LocalPalette.current.ink.copy(alpha = .3f)) }

/**
 * The open player while Spotify plays, with the same melting cover as the listener's own music. Spotify's guidelines ask for covers
 * without blur or movement, and its policy forbids lyrics; these private builds do both all the same (see PLAN.md). The rest keeps to them:
 * only buttons control the music, Spotify's mark is always there, and what Spotify doesn't allow is switched off.
 * [cd] turns CD mode on or off. [onPage] shows the Spotify page, where the player has just opened something.
 */
@Composable
fun SpotifyPlaying(spotify: Spotify, stage: Stage, barSide: Dp, barTop: Float, cd: Choice, onPage: () -> Unit) {
    val now = spotify.remote.now.collectAsStateWithLifecycle().value
    if (now == null) { LaunchedEffect(Unit) { if (stage.visible) stage.settle(false) }; return }
    val c = LocalPalette.current.let { it.copy(accent = it.ink) }
    val behind = rememberBackdrop()
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val saved by spotify.remote.saved.collectAsStateWithLifecycle()
    var controlsTop by remember { mutableFloatStateOf(0f) }
    val dots = remember { Place() }
    val words = spotify.words
    val lyrics = animateFloatAsState(if (words.open) 1f else 0f, spring(.95f, 130f, .002f), label = "lyrics")
    val withLyrics by remember { derivedStateOf { lyrics.value > 0f } }
    LaunchedEffect(now.track.uri, words.open, words.tries) { if (words.open) words.load(now.track) }
    val view = LocalView.current
    val awake = (words.open || LocalTaste.current.awake) && now.playing && stage.covers
    DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    LaunchedEffect(now.art) { stage.show(spotify.melt(now.art)) }

    var position by remember { mutableLongStateOf(now.positionMs) }
    var sought by remember { mutableStateOf<Long?>(null) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(now) {
        position = now.positionMs
        if (now.playing) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { snapshotFlow { stage.visible }.collectLatest { on -> while (on) { position = now.positionMs; delay(250) } } }
    }

    val beside = isSideways()
    CompositionLocalProvider(LocalPalette provides c) {
        PlayerFrame(
            stage, now.playing, now.track.uri, now.art, behind, barSide, barTop, { controlsTop }, beside = beside, sunk = { lyrics.value },
            touch = Modifier.pointerInput(Unit) {
                // pulling the player down closes it; sideways does nothing here, because Spotify doesn't allow gestures that change the song
                dragEither(
                    onStart = { stage.held = true },
                    onMove = { across, d -> if (!across) stage.pull(1 - max(0f, d.y) / (size.height * .9f)) },
                    onEnd = { across, _, v -> stage.held = false; if (!across) stage.settle(!(stage.open.value < .74f || v.y > 1100), -v.y) },
                )
            },
        ) { watch ->
            if (withLyrics) InsteadOfCover(stage, { lyrics.value }, { controlsTop }, beside) { SpotifyLyricsPane(spotify, now, stage.visible) }
            val spot = if (beside) Modifier.align(Alignment.CenterEnd).fillMaxWidth(.5f).padding(end = 26.dp) else Modifier.align(Alignment.BottomCenter).padding(26.dp, 0.dp, 26.dp, belowControls())
            Column(spot.widthIn(max = Wide).fillMaxWidth().onPlaced { controlsTop = it.positionInParent().y }.risesWith(stage)) {
                Row(Modifier.padding(bottom = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SlidingLabel(now.track.title, Type.song, stage.direction)
                        val names = remember { Place() }
                        val people = now.track.artists
                        Box(Modifier.place(names).then(if (people.isEmpty()) Modifier else Modifier.press("Show artist", shrink = .97f) { overlay.pick(people, names.rect) { spotify.open(it); onPage() } }).padding(vertical = 3.dp)) {
                            SlidingLabel(now.track.by, Type.artist, stage.direction, c.ink.copy(alpha = if (c.dark) .8f else .74f))
                        }
                    }
                    saved?.let { on ->
                        Flat(if (on) Icons.Check else Icons.Plus, if (on) "Remove from Liked Songs" else "Add to Liked Songs") {
                            spotify.remote.setSaved(!on); toast(context, if (on) "Removed from Liked Songs" else "Added to Liked Songs")
                        }
                    }
                    Flat(Icons.More, "Song options", Modifier.place(dots)) {
                        overlay.menu = Menu(listOfNotNull(
                            if (words.open && words.found?.lyrics?.timed == true) Choice(Icons.Clock, "Adjust timing") { words.nudging = true } else null,
                            if (now.track.uri.startsWith("spotify:track:")) Choice(Icons.Compass, "Songs like this") { spotify.openLike(now.track); onPage() } else null,
                            Choice(Icons.Disc, "Album in Spotify") { spotify.show(context, now.albumUri) },
                            Choice(Icons.Chevron, "Song in Spotify") { spotify.show(context, now.track.uri) },
                            cd,
                        ), dots.rect)
                    }
                }
                val at = sought ?: position
                Scrubber(position, now.track.durationMs, behind, watch, now.can.seek, { sought = it }) { position = it; spotify.remote.seek(it) }
                Row(Modifier.fillMaxWidth().padding(top = 1.dp)) {
                    val soft = c.ink.copy(alpha = if (c.dark) .72f else .68f)
                    Label(clock(at), Type.time, Modifier.weight(1f), soft)
                    Label("-" + clock(now.track.durationMs - at), Type.time.copy(textAlign = TextAlign.End), Modifier.weight(1f), soft)
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                    Control(Icons.Previous, "Previous song", now.can.previous, 84, 38) { stage.direction = -1; spotify.remote.previous() }
                    IconButton(if (now.playing) Icons.Pause else Icons.Play, if (now.playing) "Pause" else "Play", 84, 52) { spotify.toggle() }
                    Control(Icons.Next, "Next song", now.can.next, 84, 38) { stage.direction = 1; spotify.remote.next() }
                }
                Row(
                    Modifier.align(Alignment.CenterHorizontally).widthIn(max = 330.dp).fillMaxWidth().height(54.dp)
                        .glassPanel(behind, Shapes.tools, .34f, Optics(24.dp, 24.dp, 26.dp, 3.4f, 1.6.dp), watch).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tool(Icons.Lyrics, "Lyrics", words.open) { words.toggle() }
                    Repeats(spotify, now)
                    Row(Modifier.weight(2.6f).fillMaxHeight().press(shrink = .95f) { spotify.show(context, now.track.uri) }, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        SpotifyMark(26.dp)
                        Label("Open Spotify", Type.button)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Repeats(spotify: Spotify, now: Now) {
    if (now.can.shuffle) Tool(Icons.Shuffle, "Shuffle", now.shuffle) { spotify.remote.setShuffle(!now.shuffle) }
    // off, everything, this song; skipping whichever Spotify doesn't allow
    val order = listOf(0, 2, 1).filter { it == 0 || (it == 2 && now.can.repeatAll) || (it == 1 && now.can.repeatOne) }
    if (order.size > 1) Tool(Icons.Repeat, when (now.repeat) { 0 -> "Repeat"; 1 -> "Repeat song"; else -> "Repeat everything" }, now.repeat != 0, if (now.repeat == 1) "1" else null) {
        spotify.remote.setRepeat(order[(order.indexOf(now.repeat) + 1) % order.size])
    }
}
