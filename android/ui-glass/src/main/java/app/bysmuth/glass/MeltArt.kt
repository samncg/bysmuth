package app.bysmuth.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Everything the melt needs from one cover, prepared once per album.
 *
 * [atlas] holds a small copy of the cover whose edges have been pulled outwards, at eight sizes side by side.
 * The shader blurs by reading the smaller ones, so a wide blur costs the same as a narrow one.
 */
class MeltArt private constructor(
    val sharp: Bitmap,
    val small: Bitmap,
    internal val atlas: Bitmap,
    val colors: CoverColors,
    internal val dimOnBlack: Float,
    internal val dimOnWhite: Float,
    /** How much black or white has to lie over the fully blurred cover before text on it reads easily, from 0 to 1. */
    val veilOnBlack: Float,
    val veilOnWhite: Float,
    /** The same for the colours that run out of the cover's lower edge. */
    val lowOnBlack: Float,
    val lowOnWhite: Float,
) {
    internal val sharpShader by lazy { sharp.linear() }
    internal val smallShader by lazy { small.linear() }
    internal val atlasShader by lazy { atlas.linear() }

    companion object {
        internal const val EXT = 512

        /** Slow (tens of milliseconds): call it off the main thread. */
        fun of(cover: Bitmap, detail: Int = 1024): MeltArt {
            val side = min(cover.width, cover.height)
            val n = min(detail, side).coerceAtLeast(EXT / 2)
            val sharp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val x = (cover.width - side) / 2
            val y = (cover.height - side) / 2
            Canvas(sharp).drawBitmap(cover.software(), Rect(x, y, x + side, y + side), Rect(0, 0, n, n), Paint(Paint.FILTER_BITMAP_FLAG))
            val small = shrink(sharp, EXT / 2)
            val ext = extend(sharp, small)
            val atlas = Bitmap.createBitmap(EXT * 3 / 2, EXT, Bitmap.Config.ARGB_8888)
            val c = Canvas(atlas)
            c.drawBitmap(ext, 0f, 0f, null)
            var level = ext
            var size = EXT
            var beside = level
            var whole = level
            repeat(7) { i ->
                size /= 2
                level = Bitmap.createScaledBitmap(level, size, size, true)     // exact halves, so this averages 2 x 2
                c.drawBitmap(level, EXT.toFloat(), (EXT - 2 * size).toFloat(), null)
                if (i == 2) beside = level
                if (i == 5) whole = level
            }
            // the colours that end up behind the title in the now playing bar: right of the cover
            val s = beside.width
            val behind = IntArray(s / 4 * (s / 2)).also { beside.getPixels(it, 0, s / 4, s * 3 / 4, s / 4, s / 4, s / 2) }
            val all = IntArray(whole.width * whole.height).also { whole.getPixels(it, 0, whole.width, 0, 0, whole.width, whole.height) }
            val low = all.copyOfRange(whole.width * 5, all.size)                // the cover's lowest quarter and what lies below it
            val colors = CoverColors.of(small)
            val s1 = sharp.onGpu()
            return MeltArt(s1, if (small === sharp) s1 else small.onGpu(), atlas.onGpu(), colors, dim(behind, true), dim(behind, false), dim(all, true), dim(all, false), dim(low, true), dim(low, false))
        }

        /** Only the graphics chip reads these from here on, so the app's own copy can go. */
        private fun Bitmap.onGpu() = copy(Bitmap.Config.HARDWARE, false)?.also { recycle() } ?: this

        internal fun Bitmap.software() = if (Build.VERSION.SDK_INT >= 26 && config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this

        private fun shrink(b: Bitmap, to: Int): Bitmap {
            var out = b
            while (out.width >= to * 2) out = Bitmap.createScaledBitmap(out, out.width / 2, out.height / 2, true)
            return if (out.width == to) out else Bitmap.createScaledBitmap(out, to, to, true)
        }

        /** The cover in the middle half, with the average of its outer 1.5% carried outwards on every side. */
        private fun extend(cover: Bitmap, small: Bitmap): Bitmap {
            val n = cover.width
            val d = max(1, (n * .015f).toInt())
            val q = EXT / 4
            val m = EXT / 2
            fun average(x: Int, y: Int, w: Int, h: Int): Int {
                val p = IntArray(w * h)
                cover.getPixels(p, 0, w, x, y, w, h)
                var r = 0; var g = 0; var b = 0
                for (v in p) { r += v shr 16 and 255; g += v shr 8 and 255; b += v and 255 }
                val c = p.size
                return (255 shl 24) or (r / c shl 16) or (g / c shl 8) or (b / c)
            }
            val step = max(1, n / m)
            fun along(i: Int) = min(n - step, i * n / m)
            val top = IntArray(m) { average(along(it), 0, step, d) }
            val bottom = IntArray(m) { average(along(it), n - d, step, d) }
            val left = IntArray(m) { average(0, along(it), d, step) }
            val right = IntArray(m) { average(n - d, along(it), d, step) }
            val tl = average(0, 0, d, d); val tr = average(n - d, 0, d, d); val bl = average(0, n - d, d, d); val br = average(n - d, n - d, d, d)
            val px = IntArray(EXT * EXT)
            for (y in 0 until EXT) for (x in 0 until EXT) {
                val i = x - q
                val j = y - q
                px[y * EXT + x] = when {
                    j < 0 -> if (i < 0) tl else if (i >= m) tr else top[i]
                    j >= m -> if (i < 0) bl else if (i >= m) br else bottom[i]
                    i < 0 -> left[j]
                    i >= m -> right[j]
                    else -> 0
                }
            }
            val out = Bitmap.createBitmap(px, EXT, EXT, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
            Canvas(out).drawBitmap(small, q.toFloat(), q.toFloat(), null)
            return out
        }

        /** How far colours have to move towards black or white before the title over them reads easily. */
        private fun dim(pixels: IntArray, onBlack: Boolean): Float {
            fun reads(f: Float) = pixels.all { p ->
                fun ch(shift: Int): Float { val v = (p shr shift and 255) / 255f; return linear(if (onBlack) v * (1 - f) else v + (1 - v) * f) }
                val l = .2126f * ch(16) + .7152f * ch(8) + .0722f * ch(0)
                if (onBlack) l <= .084f else l >= .5f
            }
            if (reads(0f)) return 0f
            var lo = 0f
            var hi = 1f
            repeat(9) { val f = (lo + hi) / 2; if (reads(f)) hi = f else lo = f }
            return hi
        }

        private fun Bitmap.linear() = BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            if (Build.VERSION.SDK_INT >= 33) filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
    }
}

/** ink: an accent dark enough for text on white. tone: the same hue, light enough for text on black. edge: the average along the cover's lowest edge. */
data class CoverColors(val ink: Color, val tone: Color, val topIsDark: Boolean, val edge: Color = ink) {
    companion object {
        val Neutral = CoverColors(Color(0xFF3A3F55), Color(0xFFA9AEC4), true)

        fun of(cover: Bitmap): CoverColors {
            val n = 12
            val small = Bitmap.createScaledBitmap(with(MeltArt) { cover.software() }, 48, 48, true)
            val px = IntArray(48 * 48).also { small.getPixels(it, 0, 48, 0, 0, 48, 48) }
            val cells = List(n * n) { i ->
                val c = FloatArray(3)
                for (y in 0 until 4) for (x in 0 until 4) {
                    val p = px[(i / n * 4 + y) * 48 + i % n * 4 + x]
                    c[0] += (p shr 16 and 255) / 4080f; c[1] += (p shr 8 and 255) / 4080f; c[2] += (p and 255) / 4080f
                }
                c
            }
            val dark = cells.take(n * 2).count { luminance(it) < .2f }
            val best = cells.maxBy { val hi = it.max(); (hi - it.min()) / max(hi, .004f) * (.4f + hi * .64f) }
            var ink = best.copyOf()
            while (luminance(ink) > .15f) ink = FloatArray(3) { ink[it] * .94f }
            var tone = ink.copyOf()
            while (luminance(tone) < .34f) tone = FloatArray(3) { tone[it] + (1 - tone[it]) * .06f }
            fun edge(shift: Int) = (47 * 48 until 48 * 48).sumOf { px[it] shr shift and 255 } / (48 * 255f)
            return CoverColors(Color(ink[0], ink[1], ink[2]), Color(tone[0], tone[1], tone[2]), dark > 13, Color(edge(16), edge(8), edge(0)))
        }

        private fun luminance(c: FloatArray) = .2126f * linear(c[0]) + .7152f * linear(c[1]) + .0722f * linear(c[2])
    }
}

internal fun linear(v: Float) = if (v <= .04045f) v / 12.92f else ((v + .055f) / 1.055f).pow(2.4f)
