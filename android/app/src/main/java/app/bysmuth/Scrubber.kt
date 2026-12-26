package app.bysmuth

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.bysmuth.glass.Backdrop
import app.bysmuth.glass.Drop
import app.bysmuth.glass.Optics
import app.bysmuth.glass.glassDrop
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs

/** A dome of clear glass, without any blur, so the line stays sharp inside it. */
private val Lens = Optics(rim = 18.dp, height = 12.dp, depth = 8.dp, curve = 2f, blur = 0.dp, saturation = 1.15f)

/**
 * The place in a song. At rest it is only a line. Under a finger a drop of glass grows out of it, and on release it sinks back in.
 *
 * [onHold] says where the finger is, so the times can follow it, and null once it has let go. [enabled] is false when jumping isn't allowed.
 */
@Composable
internal fun Scrubber(position: Long, duration: Long, backdrop: Backdrop, watch: () -> Any?, enabled: Boolean = true, onHold: (Long?) -> Unit = {}, onSeek: (Long) -> Unit) {
    val c = LocalPalette.current
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf<Float?>(null) }
    val total by rememberUpdatedState(duration.coerceAtLeast(1))
    val tell by rememberUpdatedState(onHold)
    val seek by rememberUpdatedState(onSeek)
    val glide = remember { Animatable(0f) }                                       // what is left of the way to the finger
    val grown = animateFloatAsState(if (held != null) 1f else 0f, if (held != null) spring(.56f, 420f) else spring(1f, 520f), label = "drop")
    val at = held ?: (position.toFloat() / total).unit()
    val shown = { (at + glide.value).unit() }
    val now by rememberUpdatedState(shown)

    fun hold(to: Float) {
        if (held == null) {
            val from = now()
            scope.launch(start = CoroutineStart.UNDISPATCHED) { glide.snapTo(from - to); glide.animateTo(0f, spring(1f, 800f)) }
        }
        held = to
        tell((to * total).toLong())
    }

    Spacer(
        Modifier.fillMaxWidth().height(34.dp)
            .semantics {
                contentDescription = "Position in song"
                stateDescription = "${clock(position)} of ${clock(duration)}"
                progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                if (enabled) setProgress { seek((it * total).toLong()); true }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun value(x: Float) = (x / size.width).unit()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var last = down
                    var way = Offset.Zero
                    // a short wait tells a finger that wants the slider from one that is on its way to pull the player down
                    val mine = withTimeoutOrNull(90) {
                        var verdict: Boolean? = null
                        while (verdict == null) {
                            last = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                            way += last.positionChange()
                            if (!last.pressed) verdict = true
                            else if (way.getDistance() > viewConfiguration.touchSlop) verdict = abs(way.x) > abs(way.y)
                            if (verdict == true) last.consume()
                        }
                        verdict
                    } ?: true
                    if (!mine) return@awaitEachGesture
                    try {
                        hold(value(last.position.x))
                        while (last.pressed) {
                            last = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                            last.consume()
                            if (last.pressed) hold(value(last.position.x))
                        }
                        held?.let { seek((it * total).toLong()) }
                    } finally {
                        held = null
                        tell(null)
                    }
                }
            }
            .glassDrop(backdrop, Lens, Color.White.copy(alpha = .05f), c.dark, watch) {
                val g = grown.value
                if (g < .01f) return@glassDrop null
                val drop = Size(mix(22f, 58f, g).dp.toPx(), mix(8f, 38f, g).dp.toPx())
                val over = 8.dp.toPx()                                            // at both ends the glass stays near the line and lets it slip out
                val x = (shown() * size.width).coerceIn(drop.width / 2 - over, size.width - drop.width / 2 + over)
                Drop(Rect(Offset(x - drop.width / 2, (size.height - drop.height) / 2), drop), (g * 5).unit())
            }
            .drawBehind {
                val h = 7.dp.toPx() * (1 + .25f * grown.value)
                val y = (size.height - h) / 2
                drawRoundRect(c.ink.copy(alpha = .22f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2))
                clipRect(right = shown() * size.width) { drawRoundRect(c.ink.copy(alpha = .9f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2)) }
            },
    )
}
