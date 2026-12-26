package app.bysmuth

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bysmuth.glass.Drop
import app.bysmuth.glass.Optics
import app.bysmuth.glass.SuperellipseShape
import app.bysmuth.glass.glassDrop
import app.bysmuth.glass.rememberBackdrop
import app.bysmuth.player.Equalizer
import app.bysmuth.player.Tone
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Ready-made settings, in decibels from the lowest band to the highest. */
private val Presets = listOf(
    "Flat" to Tone.Flat,
    "Bass" to listOf(6f, 5f, 4f, 2f, .5f, 0f, 0f, 0f, 0f, 0f),
    "Warm" to listOf(2f, 3f, 3f, 2f, 1f, 0f, -1f, -1.5f, -2f, -2.5f),
    "Voices" to listOf(-2f, -1.5f, -1f, .5f, 2f, 3.5f, 3.5f, 2f, .5f, -.5f),
    "Bright" to listOf(0f, 0f, 0f, 0f, 0f, .5f, 1.5f, 3f, 4.5f, 5f),
    "Low volume" to listOf(6f, 4.5f, 2f, 0f, -1f, -.5f, 0f, 1.5f, 3.5f, 4.5f),
)

internal fun presetName(tone: Tone) = Presets.firstOrNull { it.second == tone.sliders }?.first ?: "your own setting"

private fun short(hz: Double) = if (hz >= 1000) "${(hz / 1000).roundToInt()}k" else "${hz.toInt()}"
private fun long(hz: Double) = if (hz >= 1000) "${(hz / 1000).roundToInt()} kHz" else "${hz.toInt()} Hz"
private fun decibels(v: Float) = (if (v > 0) "+" else if (v < 0) "−" else "") + "%.1f".format(abs(v)) + " dB"

/** The same dome as on the slider in the player. */
private val Lens = Optics(rim = 18.dp, height = 12.dp, depth = 8.dp, curve = 2f, blur = 0.dp, saturation = 1.15f)
private const val Points = 12                                                      // of the curve, for each band

/** The equalizer: ten sliders and the curve they make together, which runs exactly through all ten. [shown] is how far the sheet has come up. */
@Composable
internal fun EqualizerSheet(equalizer: Equalizer, spotify: Boolean, shown: () -> Float, onClose: () -> Unit) {
    val c = LocalPalette.current
    val panel = if (c.dark) Color(0xFF17171B) else Color.White
    val tone by equalizer.tone.collectAsStateWithLifecycle()
    var held by remember { mutableStateOf<Int?>(null) }
    var pulled by remember { mutableFloatStateOf(0f) }
    val pull = animateFloatAsState(pulled, spring(1f, 900f), label = "pull")
    val close by rememberUpdatedState(onClose)

    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { translationY = (1 - shown()) * size.height + pull.value }.statusBarsPadding().padding(top = 18.dp), Alignment.BottomCenter) {
        val tall = (maxHeight - 236.dp).coerceIn(150.dp, 290.dp)
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().clip(SuperellipseShape(44.dp)).background(panel).pointerInput(Unit) { detectTapGestures { } }.navigationBarsPadding().padding(bottom = 14.dp)) {
            Column(
                Modifier.pointerInput(Unit) {
                    detectVerticalDragGestures(onDragEnd = { if (pulled > 70.dp.toPx()) close() else pulled = 0f }, onDragCancel = { pulled = 0f }) { change, dy -> change.consume(); pulled = max(0f, pulled + dy) }
                }.padding(horizontal = 24.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 8.dp).size(40.dp, 5.dp).clip(Shapes.round).background(c.ink.copy(alpha = .22f)))
                Switch(held?.let { "${long(Equalizer.Bands[it])}, ${decibels(tone.sliders[it])}" } ?: "Equalizer", "", tone.on) { equalizer.set(tone.copy(on = it)) }
            }
            Sliders(tone, tall, panel, held, { held = it }) { i, v -> val all = tone.sliders.toMutableList().also { it[i] = v }; equalizer.set(Tone(true, all, all)) }
            Row(Modifier.fillMaxWidth().padding(start = LeftGap, end = RightGap)) {
                Equalizer.Bands.forEachIndexed { i, hz -> Label(short(hz), Type.tab.copy(textAlign = TextAlign.Center), Modifier.weight(1f), if (i == held) c.ink else c.soft) }
            }
            Row(Modifier.padding(top = 18.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
                val ready = Presets.indexOfFirst { it.second == tone.sliders }
                Presets.forEachIndexed { i, (name, sliders) -> Chip(name, i == ready) { equalizer.set(tone.copy(on = true, sliders = sliders)) } }
                tone.own?.let { own -> if (Presets.none { it.second == own }) Chip("Yours", ready < 0) { equalizer.set(tone.copy(on = true, sliders = own)) } }
            }
            Label(
                "When you turn a band up, everything gets a little quieter first, so loud songs don’t distort." + if (spotify) " The sound of Spotify can’t be changed here." else "",
                Type.small, Modifier.padding(24.dp, 16.dp, 24.dp, 0.dp), c.soft, 4,
            )
        }
    }
}

private val LeftGap = 52.dp
private val RightGap = 20.dp
/** Above and below the sliders, so that the glass has room at both ends. */
private val Rim = 26.dp

@Composable
private fun Sliders(tone: Tone, tall: Dp, panel: Color, held: Int?, onHold: (Int?) -> Unit, onSet: (Int, Float) -> Unit) {
    val c = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val nothing = rememberBackdrop()                                               // the sheet itself is all there is behind the glass
    val glide = remember { tone.sliders.map { Animatable(it) } }
    val now by rememberUpdatedState(tone)
    val holding by rememberUpdatedState(held)
    val hold by rememberUpdatedState(onHold)
    val set by rememberUpdatedState(onSet)
    LaunchedEffect(tone.sliders) { glide.forEachIndexed { i, a -> launch { if (i == holding) a.snapTo(tone.sliders[i]) else a.animateTo(tone.sliders[i], spring(.8f, 320f)) } } }
    val grown = animateFloatAsState(if (held != null) 1f else 0f, if (held != null) spring(.56f, 420f) else spring(1f, 520f), label = "drop")
    var lens by remember { mutableStateOf(0) }                                     // where the glass is, also while it sinks back in
    if (held != null) lens = held
    val value = { i: Int -> if (i == held) tone.sliders[i] else glide[i].value }
    val drawn = remember { Drawn() }
    val live by animateFloatAsState(if (tone.on) 1f else 0f, label = "on")

    Box(
        Modifier.fillMaxWidth().height(tall)
            .pointerInput(Unit) {
                val left = LeftGap.toPx()
                val wide = (size.width - left - RightGap.toPx()) / 10
                val rim = Rim.toPx()
                val step = (size.height - rim * 2) / (Equalizer.MOST * 2)          // one decibel
                fun tidy(v: Float) = ((v.coerceIn(-Equalizer.MOST, Equalizer.MOST) * 10).roundToInt() / 10f).let { if (abs(it) < .5f) 0f else it }      // the middle holds on a little
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (down.position.x < left - wide * .4f) return@awaitEachGesture
                    down.consume()
                    val i = ((down.position.x - left) / wide).toInt().coerceIn(0, 9)
                    val from = now.sliders[i]
                    var way = 0f
                    var moved = false
                    hold(i)
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            way += change.positionChange().y
                            change.consume()
                            if (abs(way) > viewConfiguration.touchSlop && !moved) { moved = true; way = 0f }
                            if (!change.pressed) { if (!moved) { hold(null); set(i, tidy(Equalizer.MOST - (down.position.y - rim) / step)) }; break }
                            if (!moved) continue
                            val was = now.sliders[i]
                            val to = tidy(from - way / step)
                            if (to == was) continue
                            if (to == 0f || abs(to) == Equalizer.MOST) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            set(i, to)
                        }
                    } finally { hold(null) }
                }
            }
            .glassDrop(nothing, Lens, Color.White.copy(alpha = .05f), c.dark, { value(lens) }) {
                val g = grown.value
                if (g < .01f) return@glassDrop null
                val drop = Size(mix(18f, 58f, g).dp.toPx(), mix(18f, 40f, g).dp.toPx())
                val wide = (size.width - LeftGap.toPx() - RightGap.toPx()) / 10
                val step = (size.height - Rim.toPx() * 2) / (Equalizer.MOST * 2)
                val x = (LeftGap.toPx() + wide * (lens + .5f)).coerceAtMost(size.width - drop.width / 2 - 2.dp.toPx())
                Drop(Rect(Offset(x - drop.width / 2, size.height / 2 - value(lens) * step - drop.height / 2), drop), (g * 5).unit())
            }
            .drawBehind {
                drawRect(panel)
                val left = LeftGap.toPx()
                val wide = (size.width - left - RightGap.toPx()) / 10
                val rim = Rim.toPx()
                val middle = size.height / 2
                val step = (size.height - rim * 2) / (Equalizer.MOST * 2)
                for (db in listOf(-12, -6, 0, 6, 12)) drawLine(c.ink.copy(alpha = if (db == 0) .22f else .07f), Offset(left, middle - db * step), Offset(size.width - RightGap.toPx(), middle - db * step), 1.dp.toPx())
                for (i in 0..9) drawLine(c.ink.copy(alpha = .10f), Offset(left + wide * (i + .5f), rim), Offset(left + wide * (i + .5f), size.height - rim), 3.dp.toPx(), StrokeCap.Round)

                val at = drawn.curve(FloatArray(10) { value(it) })
                drawn.line.rewind(); drawn.area.rewind()
                drawn.area.moveTo(left, middle)
                for (k in at.indices) {
                    val x = left + wide * k / Points
                    val y = middle - at[k].coerceIn(-14f, 14f) * step
                    if (k == 0) drawn.line.moveTo(x, y) else drawn.line.lineTo(x, y)
                    drawn.area.lineTo(x, y)
                }
                drawn.area.lineTo(size.width - RightGap.toPx(), middle)
                drawn.area.close()
                val color = androidx.compose.ui.graphics.lerp(c.soft, c.accent, live)
                drawPath(drawn.area, Brush.verticalGradient(0f to color.copy(alpha = .42f), .5f to color.copy(alpha = .06f), 1f to color.copy(alpha = .42f), startY = rim, endY = size.height - rim))
                drawPath(drawn.line, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                for (i in 0..9) {
                    val spot = Offset(left + wide * (i + .5f), middle - value(i) * step)
                    drawCircle(panel, 9.5.dp.toPx(), spot)
                    drawCircle(androidx.compose.ui.graphics.lerp(c.soft, c.ink, live), 7.dp.toPx(), spot)
                }
            },
    ) {
        for ((text, spot) in listOf("+12" to Alignment.TopStart, "0" to Alignment.CenterStart, "−12" to Alignment.BottomStart))
            Label(text, Type.tab.copy(textAlign = TextAlign.End), Modifier.align(spot).padding(vertical = Rim - 9.dp).width(LeftGap - 12.dp), c.soft)
        Row(Modifier.fillMaxSize().padding(start = LeftGap, end = RightGap)) {
            Equalizer.Bands.forEachIndexed { i, hz ->
                Box(Modifier.weight(1f).fillMaxHeight().semantics {
                    contentDescription = long(hz); stateDescription = decibels(tone.sliders[i])
                    progressBarRangeInfo = ProgressBarRangeInfo(tone.sliders[i], -Equalizer.MOST..Equalizer.MOST)
                    setProgress { onSet(i, it.coerceIn(-Equalizer.MOST, Equalizer.MOST)); true }
                })
            }
        }
    }
}

/** Kept between frames. The curve is only worked out again when a slider has moved. */
private class Drawn {
    val line = Path()
    val area = Path()
    private var of: FloatArray? = null
    private var curve = FloatArray(0)
    fun curve(sliders: FloatArray): FloatArray {
        if (!sliders.contentEquals(of)) { of = sliders; curve = Equalizer.curve(sliders.asList(), Points) }
        return curve
    }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val c = LocalPalette.current
    Box(Modifier.semantics { selected = on }.press(shrink = .94f, onClick = onClick).height(40.dp).clip(Shapes.button).background(if (on) c.ink else c.ink.copy(alpha = .08f)).padding(horizontal = 16.dp), Alignment.Center) {
        Label(text, Type.small.copy(fontWeight = Type.button.fontWeight), color = if (on) c.background else c.ink)
    }
}
