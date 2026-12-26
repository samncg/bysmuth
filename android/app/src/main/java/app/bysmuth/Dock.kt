package app.bysmuth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.bysmuth.glass.Backdrop
import app.bysmuth.glass.Cover
import app.bysmuth.glass.Melt
import app.bysmuth.glass.Optics
import app.bysmuth.glass.SuperellipseShape
import app.bysmuth.glass.glass
import app.bysmuth.glass.glassRim
import app.bysmuth.glass.superellipse
import app.bysmuth.library.Song
import app.bysmuth.player.Playback
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

fun slideOver(forward: Boolean): ContentTransform =
    if (forward) slideInHorizontally(spring(.95f, 380f)) { it / 3 } + fadeIn(tween(160)) togetherWith fadeOut(tween(160))
    else fadeIn(tween(160)) togetherWith slideOutHorizontally(spring(.95f, 380f)) { it / 3 } + fadeOut(tween(160))

@Composable
fun Modifier.glassPanel(backdrop: Backdrop, shape: SuperellipseShape, tint: Float, optics: Optics = Optics(), watch: () -> Any? = {}, small: Boolean = false): Modifier {
    val c = LocalPalette.current
    val shadow = when {
        small -> Shadow(18.dp, Color.Black.copy(alpha = .16f), (-2).dp, DpOffset(0.dp, 4.dp))
        c.dark -> Shadow(28.dp, Color.Black.copy(alpha = .55f), (-6).dp, DpOffset(0.dp, 10.dp))
        else -> Shadow(28.dp, Color(0xFF141832).copy(alpha = .20f), (-6).dp, DpOffset(0.dp, 10.dp))
    }
    return dropShadow(shape, shadow)
        .glass(backdrop, shape, optics, c.glass.copy(alpha = tint), watch)
        .glassRim(shape, c.dark)
}

/** Text that leaves and arrives in the direction of the skip. */
@Composable
fun SlidingLabel(text: String, style: TextStyle, direction: Int, color: Color = LocalPalette.current.ink, modifier: Modifier = Modifier) =
    AnimatedContent(text, modifier, transitionSpec = {
        slideInHorizontally(spring(.9f, 320f)) { direction * it / 4 } + fadeIn(tween(200, 60)) togetherWith slideOutHorizontally(tween(180)) { -direction * it / 4 } + fadeOut(tween(140))
    }, contentAlignment = Alignment.CenterStart, label = "text") { Label(it, style, color = color) }

/** Follows one finger, decides whether it moves across or up and down, then reports that direction only. */
suspend fun PointerInputScope.dragEither(onStart: (across: Boolean) -> Unit, onMove: (across: Boolean, total: Offset) -> Unit, onEnd: (across: Boolean, total: Offset, velocity: Offset) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val speed = VelocityTracker()
    var total = Offset.Zero
    var across: Boolean? = null
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) break
        if (change.isConsumed) { if (across == null) return@awaitEachGesture else break }
        total += change.positionChange()
        speed.addPosition(change.uptimeMillis, change.position)
        if (across == null && total.getDistance() > viewConfiguration.touchSlop) { across = abs(total.x) > abs(total.y); onStart(across) }
        across?.let { change.consume(); onMove(it, total) }
    }
    across?.let { val v = speed.calculateVelocity(); onEnd(it, total, Offset(v.x, v.y)) }
}

/** The cover at the bar's left end, dissolving into its own colours to the right. */
@Composable
internal fun BarMelt(stage: Stage) {
    val dark = LocalPalette.current.dark
    val melt = remember { Melt() }
    Canvas(Modifier.fillMaxSize().clip(Shapes.bar)) {
        val a = stage.bar ?: return@Canvas
        val h = size.height / 2
        val blurred = stage.cd.value
        with(melt) { bar(Cover(a, h, h, h, blurred), stage.barNext?.let { Cover(it, h, h, h, blurred) }, stage.barFade.value, dark) }
    }
    if (stage.withDisc) BarDisc(stage)
}

@Composable
fun NowBar(model: AppModel, stage: Stage, backdrop: Backdrop, watch: () -> Any?, song: Song, playback: Playback, modifier: Modifier) {
    val c = LocalPalette.current
    val scope = rememberCoroutineScope()
    val text = remember { Animatable(0f) }
    val hasNext by rememberUpdatedState(playback.at < playback.queue.lastIndex)
    Box(
        modifier.fillMaxWidth().height(60.dp)
            .graphicsLayer { alpha = (1 - stage.open.value * 5).coerceIn(0f, 1f) }
            .glassPanel(backdrop, Shapes.bar, 0f, Optics(rim = 22.dp, height = 20.dp, depth = 18.dp), watch)
            .pointerInput(Unit) {
                val reach = 640.dp.toPx()
                dragEither(
                    onStart = { stage.held = true },
                    onMove = { across, d -> if (across) scope.launch { text.snapTo(d.x * .6f) } else stage.pull(-d.y / reach) },
                    onEnd = { across, d, v ->
                        stage.held = false
                        if (!across) stage.settle(stage.open.value > .22f || v.y < -900, -v.y)
                        else {
                            if (abs(d.x) > 56.dp.toPx() || abs(v.x) > 1400) {
                                if (d.x < 0 && hasNext) { stage.direction = 1; model.player.next() } else if (d.x > 0) { stage.direction = -1; model.player.previousSong() }
                            }
                            scope.launch { text.animateTo(0f, spring(.8f, 420f)) }
                        }
                    },
                )
            }
            .press(shrink = .985f) { stage.settle(true) }
            .semantics { contentDescription = "Now playing: ${song.title}, ${song.artist}. Opens the player" },
    ) {
        BarMelt(stage)
        Row(Modifier.fillMaxSize().padding(start = 76.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).offset { IntOffset(text.value.roundToInt(), 0) }.graphicsLayer { alpha = 1 - (abs(text.value) / 160.dp.toPx()).coerceAtMost(1f) }) {
                SlidingLabel(song.title, Type.row.copy(fontWeight = Type.button.fontWeight, fontSize = Type.button.fontSize * .95f), stage.direction)
                SlidingLabel(song.artist, Type.small, stage.direction, c.ink.copy(alpha = if (c.dark) .86f else .78f))
            }
            IconButton(if (playback.playing) Icons.Pause else Icons.Play, if (playback.playing) "Pause" else "Play", 48) { model.player.toggle() }
            IconButton(Icons.Next, "Next song", 50, 26) { stage.direction = 1; model.player.next() }
        }
    }
}

@Composable
fun IconButton(icon: ImageVector, label: String, box: Int = 48, glyph: Int = 24, color: Color = LocalPalette.current.ink, onClick: () -> Unit) =
    Box(Modifier.size(box.dp).press(shrink = .84f, onClick = onClick), contentAlignment = Alignment.Center) { Glyph(icon, label, size = glyph.dp, color = color) }

@Composable
fun RoundGlass(backdrop: Backdrop, icon: ImageVector, label: String, modifier: Modifier, watch: () -> Any?, onClick: (Rect) -> Unit) {
    val place = remember { Place() }
    Box(modifier.size(46.dp).place(place).press(shrink = 1.1f) { onClick(place.rect) }.glassPanel(backdrop, Shapes.round, .30f, Optics(17.dp, 16.dp, 14.dp, 4f, .8.dp), watch, small = true), contentAlignment = Alignment.Center) { Glyph(icon, label) }
}

/** The pages by number, in the order the bar shows them. Spotify's is there only while it is connected. */
private val tabs = listOf(Triple(0, "Home", Icons.Home), Triple(1, "Library", Icons.Library), Triple(2, "Search", Icons.Search), Triple(SPOTIFY, "Spotify", null), Triple(3, "Settings", Icons.Settings))
const val SPOTIFY = 4

@Composable
fun TabBar(backdrop: Backdrop, watch: () -> Any?, page: Int, spotify: Boolean, modifier: Modifier, onPage: (Int) -> Unit) {
    val c = LocalPalette.current
    val tabs = if (spotify) tabs else tabs.filter { it.first != SPOTIFY }
    val at by animateFloatAsState(tabs.indexOfFirst { it.first == page }.toFloat(), spring(.78f, 420f), label = "tab")
    Row(
        modifier.fillMaxWidth().height(68.dp).glassPanel(backdrop, Shapes.tabs, .68f, Optics(24.dp, 22.dp, 20.dp), watch).padding(5.dp)
            .drawBehind {
                val w = size.width / tabs.size
                translate(left = at * w) { drawPath(superellipse(Size(w, size.height), 44.dp.toPx(), 29.dp.toPx(), SuperellipseShape.CONTINUOUS), c.press) }
            },
    ) {
        for ((i, name, icon) in tabs) {
            val color = if (i == page) (if (i == SPOTIFY) c.ink else c.accent) else if (c.dark) Color(0xFFE6E6EC) else Color(0xFF2A2A31)
            Column(
                Modifier.weight(1f).fillMaxHeight().press(role = Role.Tab) { onPage(i) }.semantics { selected = i == page },
                Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
            ) {
                // Spotify's mark may only be black or white
                if (icon == null) Glyph(spotifyGlyph(), null, size = 25.dp, color = if (c.dark) Color.White else Color.Black) else Glyph(icon, null, size = 25.dp, color = color)
                Label(name, Type.tab, color = color)
            }
        }
    }
}
