package app.bysmuth

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.bysmuth.glass.Backdrop
import app.bysmuth.glass.Cover
import app.bysmuth.glass.Disc
import app.bysmuth.glass.Melt
import app.bysmuth.glass.MeltArt
import app.bysmuth.glass.backdropSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
internal fun Float.unit() = coerceIn(0f, 1f)
private fun smooth(q: Float) = q * q * (3 - 2 * q)

/** A phone held sideways: too low for the cover above the controls, so it goes beside them. */
@Composable
internal fun isSideways() = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenHeightDp < 560 }

/** The room below the player's controls. */
@Composable
internal fun belowControls(): Dp = max(22f, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value + 10).dp

/** Where lyrics go: from the top down to the controls, or left of them with [beside]. They leave and arrive with their cover. */
@Composable
internal fun BoxScope.InsteadOfCover(stage: Stage, sunk: () -> Float, controlsTop: () -> Float, beside: Boolean = false, away: () -> Float = { 1f }, content: @Composable () -> Unit) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        Modifier.align(if (beside) Alignment.TopStart else Alignment.TopCenter).layout { inner, limits ->
            val from = (top + if (beside) 32.dp else 44.dp).roundToPx()
            val h = ((if (beside) limits.maxHeight else controlsTop().roundToInt()) - from).coerceAtLeast(0)
            val w = if (beside) limits.maxWidth / 2 else limits.maxWidth
            val p = inner.measure(limits.copy(minHeight = h, maxHeight = h, maxWidth = w))
            layout(p.width, from + h) { p.place(0, from) }
        }.graphicsLayer {
            val x = stage.shift.value
            alpha = (stage.open.value.unit() * 2.4f - 1.2f).unit() * (sunk() * 1.6f - .6f).unit() * away() * (1 - abs(x) * 1.5f).unit()
            translationY = (1 - sunk()) * 36.dp.toPx(); translationX = x * this.size.width * .5f
        }
            .padding(horizontal = 26.dp).widthIn(max = Wide).fillMaxWidth(),
    ) { content() }
}

/** The controls come up while the player opens. */
internal fun Modifier.risesWith(stage: Stage) = offset { IntOffset(0, ((1 - stage.open.value.unit()) * 150.dp.toPx()).roundToInt()) }
    .graphicsLayer { alpha = (stage.open.value.unit() * 2.4f - 1.2f).unit() }

/** Where the middle of the cover lies when it sits beside the controls, as a part of the width. */
private const val BesideX = .25f
private val OverCover = Alignment { it, all, _ -> IntOffset((all.width * BesideX - it.width / 2f).roundToInt(), 0) }

/** The bar's outline growing into the whole screen. */
private class Opening(private val k: Float, private val barSide: Dp, private val barTop: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = with(density) {
        val side = mix(barSide.toPx(), 0f, k)
        val r = CornerRadius(mix(30.dp.toPx(), 50.dp.toPx(), k))
        Outline.Rounded(RoundRect(side, mix(barTop, 0f, k), size.width - side, mix(barTop + 60.dp.toPx(), size.height, k), r))
    }
}

/**
 * What the player for the listener's own music and the one for Spotify share: the screen opens out of the bar, the cover melts into
 * the background, and glass in front of it looks through to [behind]. While music plays, the melted colours run on to the bottom of
 * the screen; when it pauses, the theme's black or white comes back up.
 *
 * [controlsTop] is where the controls begin, in pixels. With [beside] the cover sits to the left of them instead of above.
 * In CD mode the whole cover is blurred, and a disc with the cover printed on it lies on top, which turns while music plays. [song] tells one song from the next, and [record] one disc.
 * [sunk], from 0 to 1, lets the whole cover sink into the blur, so that text can lie on it.
 */
@Composable
internal fun PlayerFrame(
    stage: Stage, playing: Boolean, song: Any?, record: Any?, behind: Backdrop, barSide: Dp, barTop: Float, controlsTop: () -> Float, touch: Modifier,
    beside: Boolean = false, sunk: () -> Float = { 0f }, content: @Composable BoxScope.(watch: () -> Any?) -> Unit,
) {
    val c = LocalPalette.current
    val taste = LocalTaste.current
    val melt = remember { Melt() }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    // while music plays the cover breathes: a little smaller when paused, and the blur drifts slowly
    val size by animateFloatAsState(if (playing) 1f else .8f, spring(.86f, 130f), label = "size")
    var time by remember { mutableFloatStateOf(4f) }
    LaunchedEffect(playing, taste.drift) {
        if (playing && taste.drift && ValueAnimator.areAnimatorsEnabled()) snapshotFlow { stage.visible }.collectLatest { on ->
            while (on) { withFrameNanos { time += .05f }; delay(42) }                           // the drift is slow, 20 steps a second is plenty
        }
    }
    val flow by animateFloatAsState(if (playing) 1f else 0f, spring(1f, 30f, .002f), label = "flow")
    val k = { stage.open.value.unit() }
    if (stage.withDisc) stage.spin.Turn(playing, taste.pace, { stage.visible }, { !stage.visible || sunk() < .98f })
    var had by remember { mutableStateOf(song to record) }
    LaunchedEffect(song) {
        // another song on the same disc gives it a push; another album rolls in by itself
        if (had.first != song && had.second == record && stage.cd.value > .5f && stage.shift.value == 0f) stage.spin.push(stage.direction)
        had = song to record
    }
    val watch: () -> Any? = { time + size + flow + stage.open.value + stage.shift.value + sunk() }

    Box(
        Modifier.fillMaxSize().layout { inner, limits ->
            val p = inner.measure(limits)
            layout(p.width, p.height) { p.place(0, if (stage.visible) 0 else p.height * 2) }
        }.graphicsLayer {
            val v = k()
            alpha = (v * 7).unit()
            clip = v < .998f
            if (clip) shape = Opening(v, barSide, barTop)
        }.then(touch),
    ) {
        val ceilingAt = max(4f, top.value - 8).dp
        Box(Modifier.fillMaxSize().backdropSource(behind, c.background)) {
        // with a disc turning on top the picture behind it is kept, so that it isn't worked out again for every frame
        Canvas(Modifier.fillMaxSize().then(if (stage.withDisc) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else Modifier)) {
            val art = stage.cover ?: return@Canvas
            val v = k()
            val w = this.size.width
            val h = this.size.height
            val dp = density
            val ceiling = ceilingAt.toPx()
            val cy = if (beside) h * 1.4f else controlsTop().takeIf { it > 0 } ?: (h * .62f)
            val full = if (beside) min(w * .22f, h / 2 - 30 * dp) else min(w / 2, (cy + 12 * dp - ceiling) / 2)
            val slack = max(0f, cy - 20 * dp - ceiling - full * 2)
            val r = 30 * dp
            val restX = if (beside) w * BesideX else w / 2
            val restY = if (beside) h / 2 else ceiling + full + slack * .3f
            val low = sunk().unit()
            fun place(a: MeltArt, x: Float) = Cover(a, mix(barSide.toPx() + r, restX, v) + x * w, mix(barTop + r, restY, v), mix(r, full * size, v), max(low * smooth(v), stage.cd.value))
            val from = if (c.dark) 230 else 215
            val to = if (c.dark) 175 else 190
            val x = stage.shift.value
            val t = abs(x).unit()                                                      // between two covers, enough for the brighter one
            fun enough(of: (MeltArt) -> Float) = max(of(art) * (3 - 3 * t).unit(), (stage.other?.let(of) ?: 0f) * (3 * t).unit())
            val veil = enough { if (c.dark) it.veilOnBlack else it.veilOnWhite }
            val keep = enough { if (c.dark) it.lowOnBlack else it.lowOnWhite }
            with(melt) {
                scene(
                    place(art, x), stage.other?.let { place(it, x + stage.side) }, c.background,
                    mix(h, cy - from * dp, v)..mix(h * 1.2f, cy + to * dp, v), row = 1 - smooth((v * 1.6f).unit()), time = time, flow = flow, keep = keep * (1 - low),
                )
            }
            if (low > 0) drawRect(c.background, alpha = veil * low * v)
            if (beside) drawRect(Brush.horizontalGradient(.32f to c.background.copy(alpha = 0f), .5f to c.background.copy(alpha = mix(1f, max(veil, .5f), flow) * v)))
        }
        if (stage.withDisc) PlayerDisc(stage, barSide, barTop, ceilingAt, controlsTop, beside, sunk)
        }

        content(watch)

        val onTheme by remember { derivedStateOf { sunk() > .5f } }
        Box(Modifier.align(if (beside) OverCover else Alignment.TopCenter).padding(top = top).size(88.dp, 40.dp).press("Close player") { stage.settle(false) }.semantics { contentDescription = "Close player" }, Alignment.Center) {
            Box(Modifier.size(40.dp, 5.dp).clip(Shapes.round).background((if (if (onTheme) c.dark else stage.cover?.colors?.topIsDark != false) Color.White else Color.Black).copy(alpha = .5f)))
        }
    }
}

/** The disc in the middle of the open player. It grows out of the small one in the bar, and rolls when it moves sideways. */
@Composable
private fun PlayerDisc(stage: Stage, barSide: Dp, barTop: Float, ceiling: Dp, controlsTop: () -> Float, beside: Boolean, sunk: () -> Float) {
    val disc = remember { Disc() }
    val next = remember { Disc() }
    val taste = LocalTaste.current
    val lean = rememberLean(taste.tilt && stage.visible)
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = stage.cd.value * (1 - sunk().unit()) }) {
        val art = stage.cover ?: return@Canvas
        val v = stage.open.value.unit()
        val w = size.width
        val h = size.height
        val top = ceiling.toPx() + 30.dp.toPx()
        val end = (controlsTop().takeIf { it > 0 } ?: (h * .62f)) - 26.dp.toPx()
        val full = if (beside) min(w * .22f, h / 2 - 30.dp.toPx()) else min(w / 2 - 24.dp.toPx(), (end - top) / 2)
        val r = mix(21.dp.toPx(), full, v) * (.9f + .1f * stage.cd.value) * (1 - .12f * sunk().unit())
        val x = mix((barSide + 33.dp).toPx(), if (beside) w * BesideX else w / 2, v)
        val y = mix(barTop + 30.dp.toPx(), if (beside) h / 2 else (top + end) / 2, v)
        val angle = stage.spin.angle
        fun Disc.at(a: MeltArt, shift: Float) { if (abs(shift) < 1.3f) disc(a, x + shift * w, y, r, angle + shift * w / full, 1f, taste.shineBy, taste.silver, lean.value) }
        with(disc) { at(art, stage.shift.value) }
        stage.other?.let { o -> with(next) { at(o, stage.shift.value + stage.side) } }
    }
}
