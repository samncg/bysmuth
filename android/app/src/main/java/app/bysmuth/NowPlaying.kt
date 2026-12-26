package app.bysmuth

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.bysmuth.glass.MeltArt
import app.bysmuth.glass.Optics
import app.bysmuth.glass.rememberBackdrop
import app.bysmuth.library.Album
import app.bysmuth.library.Music
import app.bysmuth.library.Song
import app.bysmuth.player.Playback
import app.bysmuth.player.Repeat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.max

@Composable
fun NowPlaying(
    model: AppModel, music: Music, stage: Stage, desk: LyricsDesk, song: Song, album: Album, playback: Playback, loved: Boolean, before: MeltArt?, after: MeltArt?,
    barSide: Dp, barTop: Float, onMenu: (Rect) -> Unit,
) {
    val c = LocalPalette.current.copy(accent = LocalPalette.current.ink)
    val behind = rememberBackdrop()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = belowControls()
    var controlsTop by remember { mutableFloatStateOf(0f) }
    var queue by remember { mutableStateOf(false) }
    val dots = remember { Place() }
    val tone by model.equalizer.tone.collectAsStateWithLifecycle()

    var position by remember { mutableLongStateOf(model.player.positionMs) }
    var sought by remember { mutableStateOf<Long?>(null) }                                         // where a finger on the slider would jump to
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(playback.playing, song.id) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { stage.visible }.collectLatest { on ->
                while (on) { position = model.player.positionMs; delay(200) }                              // also when paused: a skip or a tapped line moves it
            }
        }
    }

    val nearBefore by rememberUpdatedState(before)
    val nearAfter by rememberUpdatedState(after)
    val lyrics = animateFloatAsState(if (desk.open) 1f else 0f, spring(.95f, 130f, .002f), label = "lyrics")
    val withLyrics by remember { derivedStateOf { lyrics.value > 0f } }
    val view = LocalView.current
    val awake = (desk.open || LocalTaste.current.awake) && playback.playing && stage.covers
    DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }      // nobody touches the screen while reading along

    val beside = isSideways()
    PlayerFrame(
        stage, playback.playing, song.id, album.id, behind, barSide, barTop, { controlsTop }, beside = beside, sunk = { lyrics.value },
        touch = Modifier.pointerInput(Unit) { detectTapGestures { queue = false } }
            .pointerInput(queue) {
                stage.held = false
                if (queue) return@pointerInput
                val w = this.size.width.toFloat()
                val h = this.size.height.toFloat()
                dragEither(
                    onStart = { across -> stage.held = true; if (across) stage.other = null },
                    onMove = { across, d ->
                        if (across) {
                            val near = if (d.x < 0) nearAfter else nearBefore
                            if (stage.other !== near) stage.other = near
                            stage.side = if (d.x < 0) 1f else -1f
                            stage.slide(d.x / w * if (near == null) .22f else 1f)
                        } else stage.pull(1 - max(0f, d.y) / (h * .9f))
                    },
                    onEnd = { across, d, v ->
                        stage.held = false
                        if (!across) stage.settle(!(stage.open.value < .74f || v.y > 1100), -v.y)
                        else {
                            val far = abs(d.x) > w * .26f || (abs(v.x) > 1000 && v.x * d.x > 0)
                            if (far && stage.other != null) {
                                stage.direction = if (d.x < 0) 1 else -1
                                stage.take(v.x / w)
                                if (d.x < 0) model.player.next() else model.player.previousSong()
                            } else stage.rest(v.x / w)
                        }
                    },
                )
            },
    ) { watch ->
        val away by animateFloatAsState(if (queue) .1f else 1f, label = "controls")
        if (withLyrics) InsteadOfCover(stage, { lyrics.value }, { controlsTop }, beside, away = { away }) { LyricsPane(model.player, desk, song, playback.playing, stage.visible) }

        val spot = if (beside) Modifier.align(Alignment.CenterEnd).fillMaxWidth(.5f).padding(end = 26.dp) else Modifier.align(Alignment.BottomCenter).padding(26.dp, 0.dp, 26.dp, bottom)
        Box(spot.widthIn(max = Wide).fillMaxWidth().onPlaced { controlsTop = it.positionInParent().y }) {
            Column(Modifier.risesWith(stage)) {
                Column(Modifier.graphicsLayer { alpha = away }) {
                    Row(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            SlidingLabel(song.title, Type.song, stage.direction)
                            SlidingLabel(song.artist, Type.artist, stage.direction, c.ink.copy(alpha = if (c.dark) .8f else .74f))
                        }
                        Flat(if (loved) Icons.StarFilled else Icons.Star, if (loved) "Remove from favorites" else "Add to favorites") { model.toggleFavorite(song) }
                        Flat(Icons.More, "Song options", Modifier.place(dots)) { onMenu(dots.rect) }
                    }
                    val at = sought ?: position
                    Scrubber(position, playback.durationMs, behind, watch, onHold = { sought = it }) { position = it; model.player.seekTo(it) }
                    Row(Modifier.fillMaxWidth().padding(top = 1.dp)) {
                        val soft = c.ink.copy(alpha = if (c.dark) .72f else .68f)
                        Label(clock(at), Type.time, Modifier.weight(1f), soft)
                        Label(quality(song, playback) + if (tone.changes) " + EQ" else "", Type.time, color = soft)
                        Label("-" + clock(playback.durationMs - at), Type.time.copy(textAlign = TextAlign.End), Modifier.weight(1f), soft)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                        IconButton(Icons.Previous, "Previous song", 84, 38) { stage.direction = -1; model.player.previous() }
                        IconButton(if (playback.playing) Icons.Pause else Icons.Play, if (playback.playing) "Pause" else "Play", 84, 52) { model.player.toggle() }
                        IconButton(Icons.Next, "Next song", 84, 38) { stage.direction = 1; model.player.next() }
                    }
                }
                Row(
                    Modifier.align(Alignment.CenterHorizontally).widthIn(max = 330.dp).fillMaxWidth().height(54.dp)
                        .glassPanel(behind, Shapes.tools, .34f, Optics(24.dp, 24.dp, 26.dp, 3.4f, 1.6.dp), watch).padding(4.dp),
                ) {
                    Tool(Icons.Lyrics, "Lyrics", desk.open) { desk.toggle(); queue = false }
                    Tool(Icons.Shuffle, "Shuffle", playback.shuffle) { model.player.setShuffle(!playback.shuffle) }
                    Tool(Icons.Repeat, when (playback.repeat) { Repeat.Off -> "Repeat"; Repeat.All -> "Repeat queue"; Repeat.One -> "Repeat song" }, playback.repeat != Repeat.Off, if (playback.repeat == Repeat.One) "1" else null) {
                        model.player.setRepeat(Repeat.entries[(playback.repeat.ordinal + 1) % 3])
                    }
                    Tool(Icons.Queue, "Queue", queue) { queue = !queue }
                }
            }
        }

        Panel(queue, TransformOrigin(.84f, 1f), if (beside) Modifier.align(Alignment.BottomStart).fillMaxWidth(.5f).padding(26.dp, top + 32.dp, 12.dp, bottom) else Modifier.align(Alignment.BottomCenter).padding(12.dp, top + 44.dp, 12.dp, bottom + 66.dp)) {
            val list = rememberLazyListState((playback.at - 1).coerceAtLeast(0))
            Column(Modifier.widthIn(max = Wide).fillMaxWidth().heightIn(max = 430.dp).glassPanel(behind, Shapes.panel, .72f, Optics(30.dp, 30.dp, 30.dp, 4f, 16.dp), watch).padding(20.dp, 20.dp, 12.dp, 12.dp)) {
                Label("Queue", Type.section, Modifier.padding(bottom = 4.dp))
                LazyColumn(Modifier.fillMaxWidth(), list) {
                    itemsIndexed(playback.queue) { i, id ->
                        val s = music.song(id) ?: return@itemsIndexed
                        val soft = c.ink.copy(alpha = .72f)
                        Row(s.title, s.artist, i == playback.at, c.ink, { Thumb(model, music.album(s.albumId), Modifier.size(44.dp)) }, 44.dp, false, soft, 0.dp, {
                            if (i == playback.at) Glyph(Icons.Play, "Playing now", Modifier.padding(end = 8.dp), 18.dp) else Label(clock(s.durationMs), Type.small, Modifier.padding(end = 8.dp), soft)
                        }) {
                            stage.direction = if (i >= playback.at) 1 else -1
                            model.player.jumpTo(i)
                        }
                    }
                }
            }
        }
    }
}

/** What is known about the file being played. Bits only appear when the decoder reports them. */
private fun quality(song: Song, p: Playback): String {
    val name = when (song.mime.substringAfter('/').removePrefix("x-")) {
        "flac" -> "FLAC"; "mpeg", "mp3" -> "MP3"; "mp4", "m4a", "aac", "aac-adts", "mp4a-latm" -> "AAC"; "alac" -> "ALAC"; "wav" -> "WAV"; "ogg", "vorbis" -> "Ogg"; "opus" -> "Opus"; else -> ""
    }
    val rate = if (p.sampleRate > 0) (p.sampleRate / 1000f).let { if (it % 1f == 0f) "%.0f kHz".format(it) else "%.1f kHz".format(it) } else ""
    return listOf(name, if (p.bits > 0) "${p.bits}-bit" else "", rate).filter { it.isNotEmpty() }.joinToString(" ")
}

@Composable
private fun Panel(shown: Boolean, origin: TransformOrigin, modifier: Modifier, content: @Composable () -> Unit) {
    val v by animateFloatAsState(if (shown) 1f else 0f, spring(.74f, 420f, .002f), label = "panel")
    if (v > .002f) Box(modifier.graphicsLayer { val s = mix(.72f, 1f, v); scaleX = s; scaleY = s; alpha = (v * 1.6f).unit(); transformOrigin = origin }.pointerInput(Unit) { detectTapGestures { } }) { content() }
}

/** Plain on purpose: these two sit next to the title, where glass would be noise. */
@Composable
internal fun Flat(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalPalette.current
    Box(modifier.size(40.dp).press(shrink = .88f, onClick = onClick).clip(Shapes.round).background(if (c.dark) Color.White.copy(alpha = .16f) else c.ink.copy(alpha = .09f)), Alignment.Center) { Glyph(icon, label, size = 22.dp) }
}

@Composable
internal fun androidx.compose.foundation.layout.RowScope.Tool(icon: ImageVector, label: String, on: Boolean, badge: String? = null, onClick: () -> Unit) {
    val c = LocalPalette.current
    val color = if (on) c.background else c.ink.copy(alpha = .86f)
    Box(
        Modifier.weight(1f).fillMaxHeight().press(shrink = .9f, onClick = onClick).clip(app.bysmuth.glass.SuperellipseShape(38.dp, 23.dp)).background(if (on) c.ink else Color.Transparent)
            .semantics { stateDescription = if (on) "On" else "Off" },
        Alignment.Center,
    ) {
        Glyph(icon, label, color = color)
        if (badge != null) Label(badge, Type.time.copy(fontWeight = Type.song.fontWeight), Modifier.offset(16.dp, (-9).dp), color)
    }
}
