package app.bysmuth.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Corners that follow |x|^n + |y|^n = 1, so the curve eases into the straight sides instead of starting abruptly.
 * n = 2 is a plain circle. The glass shader uses the same curve, so both always line up.
 */
@Immutable
data class SuperellipseShape(val rx: Dp, val ry: Dp = rx, val n: Float = CONTINUOUS) : Shape {

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        Outline.Generic(superellipse(size, rx.toPx(), ry.toPx(), n))
    }

    companion object {
        const val CONTINUOUS = 2.83f
        const val ROUND = 2f
    }
}

fun superellipse(size: Size, rx: Float, ry: Float, n: Float): Path {
    val a = min(rx, size.width / 2)
    val b = min(ry, size.height / 2)
    val steps = 18
    val e = 2f / n
    // one corner, from the vertical side to the horizontal one
    val xs = FloatArray(steps + 1) { cos(it * PI / 2 / steps).toFloat().coerceAtLeast(0f).pow(e) }
    val ys = FloatArray(steps + 1) { sin(it * PI / 2 / steps).toFloat().coerceAtLeast(0f).pow(e) }
    val (w, h) = size
    return Path().apply {
        moveTo(w, h - b)
        for (i in 0..steps) lineTo(w - a + a * xs[i], h - b + b * ys[i])
        for (i in steps downTo 0) lineTo(a - a * xs[i], h - b + b * ys[i])
        for (i in 0..steps) lineTo(a - a * xs[i], b - b * ys[i])
        for (i in steps downTo 0) lineTo(w - a + a * xs[i], b - b * ys[i])
        close()
    }
}
