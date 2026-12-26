package app.bysmuth.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A CD with the cover printed on it, built like a real one: a hole, clear plastic with its moulded rings, a bare mirror with the
 * maker's code, the print, and a clear rim. The print turns; the rainbow stays where it is, because it belongs to the lamps in the room.
 *
 * Keep one per surface: it reuses its shader between frames.
 */
class Disc {
    private var shader: RuntimeShader? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    /**
     * The disc around ([x], [y]) with radius [r], turned clockwise by [angle], in radians. Its shadow reaches a little further.
     * [shine] is how strong the rainbow is, [silver] leaves the cover off, and [lean] is how far the disc is tilted, which moves the light on it.
     */
    fun DrawScope.disc(art: MeltArt, x: Float, y: Float, r: Float, angle: Float, alpha: Float = 1f, shine: Float = 1f, silver: Boolean = false, lean: Offset = Offset.Zero) {
        if (alpha <= 0f || r < 1f) return
        if (Build.VERSION.SDK_INT < 33) return plain(art, x, y, r, angle, alpha, shine, silver)
        val s = shader ?: RuntimeShader(DISC).also { shader = it; it.setInputShader("light", light.linear()); it.setInputShader("grain", grain.linear(Shader.TileMode.REPEAT)) }
        val small = r * 2 < 400
        s.setInputShader("art", if (small) art.smallShader else art.sharpShader)
        s.setFloatUniform("n", (if (small) art.small else art.sharp).width.toFloat())
        s.setFloatUniform("at", x, y)
        s.setFloatUniform("r", r)
        s.setFloatUniform("turn", cos(angle), sin(angle))
        s.setFloatUniform("fine", (r / 280f).coerceIn(.25f, 1f))              // on a tiny disc the grain would only flicker
        s.setFloatUniform("big", smooth((r - 80) / 140))                      // and the finest rings would only blur it
        s.setFloatUniform("alpha", alpha)
        s.setFloatUniform("shine", shine)
        s.setFloatUniform("silver", if (silver) 1f else 0f)
        s.setFloatUniform("lean", lean.x, lean.y)
        paint.shader = s
        drawIntoCanvas { it.nativeCanvas.drawRect(x - r * 1.32f, y - r * 1.2f, x + r * 1.32f, y + r * 1.45f, paint) }
    }

    // Android 12 and older have no runtime shaders: the same parts drawn as rings, with the same light laid over them.
    private fun DrawScope.plain(art: MeltArt, x: Float, y: Float, r: Float, angle: Float, alpha: Float, shine: Float, silver: Boolean) = drawIntoCanvas {
        val c = it.nativeCanvas
        val box = RectF(x - r, y - r, x + r, y + r)
        fun clip(inner: Float, outer: Float) {
            path.rewind()
            path.fillType = Path.FillType.EVEN_ODD
            path.addCircle(x, y, r * outer, Path.Direction.CW)
            path.addCircle(x, y, r * inner, Path.Direction.CW)
            c.clipPath(path)
        }
        fun line(at: Float, wide: Float, color: Int) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = max(1f, r * wide)
            paint.color = color
            c.drawCircle(x, y, r * at, paint)
            paint.style = Paint.Style.FILL
        }
        paint.xfermode = null
        paint.alpha = (alpha * 255).toInt()
        paint.shader = RadialGradient(x, y + r * .13f, r * 1.3f, intArrayOf(0x4D0D0F1F, 0x4D0D0F1F, 0), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y + r * .13f, r * 1.3f, paint)
        paint.shader = null
        val saved = c.saveLayerAlpha(box, (alpha * 255).toInt())
        clip(HOLE, 1f)
        paint.color = 0x33F2F5FA
        c.drawCircle(x, y, r, paint)
        c.save()
        clip(MIRROR, RIM)
        paint.color = 0xFFB4B8C0.toInt()
        c.drawCircle(x, y, r, paint)
        if (!silver) {
            c.save()
            clip(PRINT, PRINTED)
            c.rotate(Math.toDegrees(angle.toDouble()).toFloat(), x, y)
            paint.color = -1
            c.drawBitmap(art.sharp, null, box, paint)
            c.restore()
        }
        paint.color = -1
        paint.alpha = (150 * shine).toInt().coerceIn(0, 255)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        val edge = (LIGHT / 2 * (1 - 1 / REACH)).toInt()
        c.drawBitmap(light, Rect(edge, edge, LIGHT - edge, LIGHT - edge), box, paint)
        paint.xfermode = null
        c.restore()
        for (at in floatArrayOf(.133f, .262f, .994f)) line(at, .008f, 0x8CFFFFFF.toInt())
        for (at in floatArrayOf(.274f, .366f, .979f)) line(at, .006f, 0x47000000)
        paint.alpha = 255
        c.restoreToCount(saved)
    }

    companion object {
        // where the parts of a CD begin, measured from its middle: 60 mm is 1
        private const val HOLE = .125f
        private const val MIRROR = .300f
        private const val PRINT = .372f
        private const val PRINTED = .962f
        private const val RIM = .976f
        private const val LIGHT = 256
        private const val REACH = 1.34f

        /** Works out how the light falls, which takes a moment. Call it off the main thread before the first disc is drawn. */
        fun prepare() { light; grain }

        private val grain: Bitmap by lazy {
            val random = Random(7)
            Bitmap.createBitmap(IntArray(256 * 256) { (random.nextInt(256)).let { v -> (255 shl 24) or (v shl 16) or (v shl 8) or v } }, 256, 256, Bitmap.Config.ARGB_8888)
        }

        /** The rainbow on a disc, once for all discs. It reaches past the edge, so that a tilt can bring in more of it. */
        private val light: Bitmap by lazy {
            val lamps = Lamps.flatMap { l -> List(l.parts) { l.part((it + .5f) / l.parts) } }
            val c = FloatArray(3)
            val px = IntArray(LIGHT * LIGHT) { i ->
                split(((i % LIGHT + .5f) / LIGHT * 2 - 1) * REACH, -((i / LIGHT + .5f) / LIGHT * 2 - 1) * REACH, lamps, c)
                val most = max(c[0], max(c[1], c[2])) / FULL
                val k = if (most > 0) 1.2f * most.pow(-.38f) / FULL / BRIGHTEST else 0f         // lifts the wide, faint fan opposite the lamp
                fun byte(f: Float) = ((f * k).coerceIn(0f, 1f) * 255 + .5f).toInt()
                (255 shl 24) or (byte(c[0]) shl 16) or (byte(c[1]) shl 8) or byte(c[2])
            }
            Bitmap.createBitmap(px, LIGHT, LIGHT, Bitmap.Config.ARGB_8888)
        }

        private const val BRIGHTEST = 1.6f
        private const val FULL = .1055f

        /** A long lamp above the disc: from and to are directions counted from the right, in degrees, with how far out they are. The disc's radius is 1. */
        private class Lamp(val from: Float, val fromFar: Float, val to: Float, val toFar: Float, val bright: Float, val parts: Int) {
            fun part(t: Float): FloatArray {
                fun end(az: Float, far: Float) = Math.toRadians(az.toDouble()).toFloat().let { cos(it) * far to sin(it) * far }
                val (ax, ay) = end(from, fromFar)
                val (bx, by) = end(to, toFar)
                return floatArrayOf(ax + (bx - ax) * t, ay + (by - ay) * t, 4.2f, bright / parts)
            }
        }
        private val Lamps = listOf(Lamp(130f, 3.45f, 58f, 3.9f, 1.2f, 44), Lamp(-8f, 3.6f, -24f, 3.8f, .45f, 16))

        /**
         * What an eye above the disc sees at one spot. A CD's track is a spiral with 1.6 micrometres between its turns, so it splits light like a
         * fine comb: from each lamp it sends on the colour whose waves fit the detour across the track, and only where lamp, spot and eye line up with the middle.
         */
        private fun split(x: Float, y: Float, lamps: List<FloatArray>, out: FloatArray) {
            out.fill(0f)
            val r = max(hypot(x, y), .02f)
            val px = x / r
            val py = y / r
            val ex = -x
            val ey = -.6f - y
            val eye = far(ex, ey, 5f)
            for (l in lamps) {
                val lx = l[0] - x
                val ly = l[1] - y
                val lamp = far(lx, ly, l[2])
                val hx = ex / eye + lx / lamp
                val hy = ey / eye + ly / lamp
                val aside = hy * px - hx * py
                if (abs(aside) > .18f) continue
                val nm = abs(hx * px + hy * py) * 1600
                val k = exp(-aside * aside / .0036f) * l[3] * l[2] / lamp
                for (c in 0..2) out[c] += (spectrum(nm, c) + .5f * spectrum(nm / 2, c) + .2f * spectrum(nm / 3, c)) * k
            }
        }
        private fun far(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)

        /** How much red, green or blue the eye sees in light of one wavelength, in nanometres. */
        private fun spectrum(nm: Float, c: Int): Float {
            if (nm < 382 || nm > 718) return 0f
            val x = (nm - 400) / 300
            val y = Narrow[c] * (x - Middle[c])
            return (1 - y * y - Under[c]).coerceIn(0f, 1f) * smooth((x + .06f) / .1f) * smooth((1.06f - x) / .1f)
        }
        private val Narrow = floatArrayOf(3.545f, 2.867f, 2.294f)
        private val Middle = floatArrayOf(.695f, .494f, .283f)
        private val Under = floatArrayOf(.023f, .159f, .535f)
        private fun smooth(q: Float) = min(max(q, 0f), 1f).let { it * it * (3 - 2 * it) }

        private fun Bitmap.linear(tile: Shader.TileMode = Shader.TileMode.CLAMP) = BitmapShader(this, tile, tile).apply { if (Build.VERSION.SDK_INT >= 33) filterMode = BitmapShader.FILTER_MODE_LINEAR }

        private const val DISC = """
uniform shader art; uniform shader light; uniform shader grain;
uniform float n; uniform float2 at; uniform float r; uniform float2 turn; uniform float fine; uniform float big; uniform float alpha;
uniform float shine; uniform float silver; uniform float2 lean;
float ring(float l, float mid, float w) { float d = (l - mid) / max(w, .7 / r); return exp(-d * d); }
float speck(float2 q) { return float(grain.eval(q).r); }
half4 main(float2 p) {
  float2 v = (p - at) / r; float l = max(length(v), 1e-4), aa = 1. / r;
  float s = 1. - (1. - .30 * (1. - smoothstep(.58, 1.30, length(v - float2(0., .13))))) * (1. - .18 * (1. - smoothstep(.93, 1.05, length(v - float2(0., .015)))));
  float4 shade = float4(float3(.05, .06, .12) * s, s);
  float whole = (1. - smoothstep(1. - 1.6 * aa, 1., l)) * smoothstep(.125 - aa, .125 + aa, l);
  if (whole < .004) return half4(shade * alpha);
  float2 q = float2(turn.x * v.x + turn.y * v.y, turn.x * v.y - turn.y * v.x);                  // the same place on the print
  float way = atan(q.y, q.x) / 6.28318;
  float g = (speck(float2(way * 768., l * 494.)) - .5) * fine, track = (speck(float2(.5, l * 300.)) - .5) * fine;
  float2 out_ = v / l, u = v + (out_ + float2(-out_.y, out_.x)) * g * .035 + lean + .02 * turn;  // every scratch catches the light a little differently, and no disc lies quite flat
  float3 rainbow = float3(light.eval(clamp(u * 95.522 + 128., 1., 255.)).rgb) * 1.6 * shine;
  float m = min(max(rainbow.r, max(rainbow.g, rainbow.b)), 1.);
  float a = dot(out_, float2(-.07, -.998)), b = dot(out_, float2(.96, .28));
  float sheen = .16 + .70 * pow(a * a, 2.5) + .22 * pow(b * b, 4.), lit = -dot(out_, float2(.10, .99));
  float3 c = 1. - (1. - float3(.84, .852, .875) * (.58 + .46 * sheen + g * .05 + track * .035) * (1. - .42 * m)) * (1. - min(rainbow * .8, 1.));
  float inked = smoothstep(.372 - aa, .372 + aa, l) * (1. - smoothstep(.962 - aa, .962 + aa, l)) * (1. - silver);
  if (inked > 0.) {
    float3 print = float3(art.eval((q * .5 + .5) * n).rgb) * (.84 + .20 * sheen + g * .03 + track * .02) * (1. - .60 * m + .85 * min(rainbow, 1.3));      // it tints what is light
    print = 1. - (1. - min(print, 1.)) * (1. - min(rainbow * .5, .92)) * (1. - .05 * sheen);       // and shines over what is dark
    c = mix(c, print, inked);
  }
  if (l < .372) {                                                                               // the bare mirror, with the maker's code
    float w = way + .5, code = 0.;
    if (l > .325 && l < .343 && w > .10 && w < .34) code = step(.45, speck(float2(floor(w * 560.) + .5, 40.5)));
    if (l > .327 && l < .341 && w > .40 && w < .52) code = step(.5, speck(float2(floor(w * 420.) + .5, floor((l - .327) / .0036) + 90.5)));
    c = mix(float3(.80, .812, .835) * (.40 + .62 * sheen) * (1. - .28 * code * big) + rainbow * .05, c, smoothstep(.360 - aa, .360 + aa, l));
  }
  c *= (1. - .35 * big * ring(l, .366, .004)) * (1. - .12 * ring(l, .968, .006));
  float solid = smoothstep(.300 - aa, .300 + aa, l) * (1. - smoothstep(.976 - aa, .976 + aa, l));
  float4 disc = float4(clamp(c, 0., 1.), 1.);
  if (solid < 1.) {                                                                             // clear plastic, seen by the light on its moulded edges
    float up = max(lit, 0.), down = max(-lit, 0.), glow = .09 + .13 * sheen, dark = 0.;
    if (l < .31) {
      glow += ring(l, .133, .006) * (.25 + .45 * up) + big * (ring(l, .182, .0028) * .16 + ring(l, .262, .006) * (.12 + .55 * up) + ring(l, .284, .005) * (.08 + .40 * down));
      dark = ring(l, .141, .006) * .22 * down + big * (ring(l, .187, .003) * .14 + ring(l, .274, .006) * (.10 + .28 * up) + ring(l, .296, .004) * .30);
    } else {
      glow += ring(l, .9955, .004) * (.30 + .55 * up + .2 * down); dark = ring(l, .979, .004) * .32;
    }
    float3 shown = clamp(glow + rainbow * .1, 0., 1.);
    disc = mix(float4(shown, 1. - .9 * (1. - min(dark, 1.)) * (1. - max(shown.r, max(shown.g, shown.b)))), disc, solid);
  }
  disc *= whole;
  return half4((disc + shade * (1. - disc.a)) * alpha);
}
"""
    }
}
