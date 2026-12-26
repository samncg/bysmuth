package app.bysmuth.glass

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/** Where a cover sits, in pixels, and how much of it is lost in the blur (1 = all of it). */
data class Cover(val art: MeltArt, val x: Float, val y: Float, val half: Float, val plain: Float = 0f)

/**
 * The cover is sharp almost to its edges, the same on all four sides, and right to them where it meets the end of the
 * surface. Past them, the colours found right at each edge carry on
 * outwards, so the background always matches the side of the cover it touches, then fades to the theme's black or white.
 *
 * Keep one per surface: it reuses its shader between frames.
 */
class Melt {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var scene: RuntimeShader? = null
    private var bar: RuntimeShader? = null

    /**
     * fade: where the picture starts to give way to [theme], and where it is gone.
     * row: 1 when the cover fills a bar's height and should melt to the right only.
     * flow: 1 when the picture's colours run on to the bottom, 0 when [theme] takes over. In between, the border moves down the screen.
     * keep: how much of [theme] still lies over those colours, so that text on them stays readable.
     */
    fun DrawScope.scene(cover: Cover, other: Cover?, theme: Color, fade: ClosedFloatingPointRange<Float>, row: Float = 0f, time: Float = 4f, flow: Float = 0f, keep: Float = 1f) {
        if (Build.VERSION.SDK_INT < 33) return plainScene(cover, theme, fade, 1 - flow * (1 - keep))
        val s = scene ?: RuntimeShader(SCENE).also { scene = it }
        s.covers(cover, other ?: cover, size.width, size.height, density)
        s.setFloatUniform("two", if (other != null) 1f else 0f)
        s.setFloatUniform("row", row)
        s.setFloatUniform("time", time)
        s.setFloatUniform("theme", theme.red, theme.green, theme.blue)
        s.setFloatUniform("fade", fade.start, fade.endInclusive)
        s.setFloatUniform("keep", keep)
        val soft = size.height * .3f
        s.setFloatUniform("flow", fade.start - soft + (size.height - fade.start + soft) * flow, fade.start + (size.height + soft - fade.start) * flow)
        fill(s)
    }

    /**
     * The now playing bar. The cover fills its left end and dissolves into the rest, thinner at the rim so the glass
     * underneath still shows. cross: 0 is [cover], 1 is [next].
     */
    fun DrawScope.bar(cover: Cover, next: Cover?, cross: Float, dark: Boolean) {
        if (Build.VERSION.SDK_INT < 33) return plainBar(if (cross > .5f && next != null) next else cover, dark)
        val s = bar ?: RuntimeShader(BAR).also { bar = it }
        val b = next ?: cover
        s.covers(cover, b, size.width, size.height, density)
        s.setFloatUniform("row", 1f)
        s.setFloatUniform("time", 4f)
        s.setFloatUniform("cross_", if (next == null) 0f else cross)
        s.setFloatUniform("dark", if (dark) 1f else 0f)
        s.setFloatUniform("dim", if (dark) cover.art.dimOnBlack else cover.art.dimOnWhite, if (dark) b.art.dimOnBlack else b.art.dimOnWhite)
        fill(s)
    }

    @RequiresApi(33)
    private fun RuntimeShader.covers(a: Cover, b: Cover, w: Float, h: Float, density: Float) {
        fun pick(c: Cover) = if (c.half * 2 < 400) c.art.smallShader to c.art.small.width else c.art.sharpShader to c.art.sharp.width
        val (sa, na) = pick(a)
        val (sb, nb) = pick(b)
        setInputShader("artA", sa); setInputShader("atlasA", a.art.atlasShader)
        setInputShader("artB", sb); setInputShader("atlasB", b.art.atlasShader)
        setFloatUniform("artSize", na.toFloat(), nb.toFloat())
        setFloatUniform("res", w, h)
        setFloatUniform("dp", density)
        setFloatUniform("a", a.x, a.y, a.half)
        setFloatUniform("b", b.x, b.y, b.half)
        setFloatUniform("plain", a.plain, b.plain)
    }

    private fun DrawScope.fill(shader: Shader) = drawIntoCanvas {
        paint.shader = shader
        it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
    }

    // Android 12 and older have no runtime shaders: a stretched tiny copy for the blur, the cover with a soft lower edge on top.
    private fun DrawScope.plainScene(c: Cover, theme: Color, fade: ClosedFloatingPointRange<Float>, share: Float) = drawIntoCanvas {
        val canvas = it.nativeCanvas
        blurredBack(canvas, c)
        if (c.plain < 1f) {
            val box = RectF(c.x - c.half, c.y - c.half, c.x + c.half, c.y + c.half)
            val saved = canvas.saveLayer(box, null)
            paint.shader = null
            canvas.drawBitmap(c.art.sharp, null, box, paint)
            canvas.drawRect(box, Paint().apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = LinearGradient(0f, box.bottom - c.half * .16f, 0f, box.bottom, -0x1000000, 0, Shader.TileMode.CLAMP)
            })
            canvas.restoreToCount(saved)
        }
        val end = theme.copy(alpha = share).toArgb()
        paint.shader = LinearGradient(0f, fade.start, 0f, fade.endInclusive, end and 0xFFFFFF, end, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size.width, size.height, paint)
    }

    private fun DrawScope.plainBar(c: Cover, dark: Boolean) = drawIntoCanvas {
        val canvas = it.nativeCanvas
        blurredBack(canvas, c)
        paint.shader = null
        canvas.drawColor(if (dark) Color.Black.copy(alpha = c.art.dimOnBlack).toArgb() else Color.White.copy(alpha = c.art.dimOnWhite).toArgb())
        if (c.plain < 1f) {
            val box = RectF(c.x - c.half, c.y - c.half, c.x + c.half, c.y + c.half)
            val saved = canvas.saveLayer(box, null)
            canvas.drawBitmap(c.art.small, null, box, paint)
            canvas.drawRect(box, Paint().apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = LinearGradient(box.centerX(), 0f, box.right, 0f, -0x1000000, 0, Shader.TileMode.CLAMP)
            })
            canvas.restoreToCount(saved)
        }
    }

    private fun DrawScope.blurredBack(canvas: android.graphics.Canvas, c: Cover) {
        val z = 16                                                                    // the 16 pixel copy
        val left = MeltArt.EXT
        val top = MeltArt.EXT - 2 * z
        val r = c.half * 2
        paint.shader = null
        // the copy covers twice the cover's width; stretch its outermost pixels over whatever is left
        canvas.drawBitmap(c.art.atlas, Rect(left + 4, top + 1, left + z - 1, top + z - 1), RectF(minOf(0f, c.x - r / 2), minOf(0f, c.y - r), maxOf(size.width, c.x + r), maxOf(size.height, c.y + r)), paint)
    }
}

private fun layer(id: String) = """
float3 cubic$id(float2 uv, float L) {                              // smooth sampling, so no blocks show
  float z = 512. / exp2(L); float2 o = L < .5 ? float2(0.) : float2(512., 512. - 2. * z);
  float2 p = uv * z - .5, i = floor(p), f = p - i, g = 1. - f;
  float2 w0 = g * g * g / 6., w1 = (4. - 6. * f * f + 3. * f * f * f) / 6., w3 = f * f * f / 6., s = w0 + w1, t = 1. - s;
  float2 lo = float2(.5), hi = float2(z - .5), u = clamp(i - .5 + w1 / s, lo, hi) + o, v = clamp(i + 1.5 + w3 / t, lo, hi) + o;
  return (float3(atlas$id.eval(u).rgb) * s.x + float3(atlas$id.eval(float2(v.x, u.y)).rgb) * t.x) * s.y
       + (float3(atlas$id.eval(float2(u.x, v.y)).rgb) * s.x + float3(atlas$id.eval(v).rgb) * t.x) * t.y;
}
float4 layer$id(float2 p, float3 at, float n, float allBlurred) {     // colour, and how blurred it is
  float S = at.z * 2., gap = max(res.x * .5 - at.z, 0.); float2 d = p - at.xy; float gapY = max(d.y > 0. ? res.y - at.y - at.z : at.y - at.z, 0.); float ex = abs(d.x) - at.z, ey = abs(d.y) - at.z;
  float ix = mix(min(gap * 1.5, .05 * S), d.x > 0. ? .34 * S : 0., row), ox = mix(.30, .50, row) * S;      // the blur starts this far inside the edge, and is complete this far outside
  float iy = min(gapY * 1.5, .05 * S) * (1. - row), oy = .30 * S;
  float kx = clamp((ex + ix) / (ix + ox), 0., 1.), ky = clamp((ey + iy) / (iy + oy), 0., 1.), k = max(1. - (1. - kx) * (1. - ky), allBlurred);
  float2 uv = d / S + .5; uv += k * k * .085 * float2(sin(time * .23 + uv.y * 2.6), cos(time * .19 + uv.x * 2.2));
  float L = clamp(log2(max(.17 * pow(k, 1.75) * 256. * 1.5, 1e-4)), -1., 7.);
  float3 c; float2 e = uv * .5 + .25;
  if (L <= -1.) c = float3(art$id.eval(uv * n).rgb);
  else if (L < 0.) c = mix(float3(art$id.eval(uv * n).rgb), cubic$id(e, 0.), L + 1.);
  else { float f = floor(L); c = mix(cubic$id(e, f), cubic$id(e, min(f + 1., 7.)), L - f); }
  float l = dot(c, float3(.2126, .7152, .0722));
  return float4(clamp(mix(float3(l), c, 1. + .08 * k), 0., 1.), k);
}
"""

private val COMMON = """
uniform shader artA; uniform shader atlasA; uniform shader artB; uniform shader atlasB;
uniform float2 artSize; uniform float2 res; uniform float dp; uniform float3 a; uniform float3 b; uniform float2 plain; uniform float row; uniform float time;
""" + layer("A") + layer("B")

private val SCENE = COMMON + """
uniform float two; uniform float3 theme; uniform float2 fade; uniform float2 flow; uniform float keep;
float hash(float2 p) { float3 q = fract(float3(p.xyx) * .1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
half4 main(float2 p) {
  if (p.y >= max(fade.y, flow.y)) return half4(half3(theme), 1.);
  float4 c = layerA(p, a, artSize.x, plain.x);
  if (two > .5) {
    float4 d = layerB(p, b, artSize.y, plain.y);
    float W = res.x, off = (b.x - W * .5) / W, t = clamp(1. - abs(off), 0., 1.), s = mix(.05, .6, max(c.w, d.w)) * W;
    float x = off > 0. ? p.x : W - p.x, m = mix(W + s, -s, t);
    c = mix(c, d, smoothstep(m - s, m + s, x));
  }
  float whole = smoothstep(fade.x, fade.y, p.y), k = max(min(.15, keep), .0001), q = max(k - abs(whole - keep), 0.);
  float part = max(min(whole, keep) - q * q / (4. * k), 0.);                   // the same slope, but it levels off softly at "keep"
  float3 col = mix(c.rgb, theme, max(mix(part, whole, smoothstep(flow.x, flow.y, p.y)), c.w * .03));
  return half4(half3(clamp(col + (hash(p) - .5) / 200., 0., 1.)), 1.);        // a little noise, so the gradient has no bands
}
"""

private val BAR = COMMON + """
uniform float cross_; uniform float dark; uniform float2 dim;
float3 tone(float3 c, float f, float x, float whole) {
  float q = f * mix(smoothstep(8., 80., x / dp), 1., whole);
  return dark > .5 ? min(c * (1. - q) + .035, 1.) : mix(c, float3(1.), q);
}
half4 main(float2 p) {
  float3 c = tone(layerA(p, a, artSize.x, plain.x).rgb, dim.x, p.x, plain.x);
  if (cross_ > 0.) c = mix(c, tone(layerB(p, b, artSize.y, plain.y).rgb, dim.y, p.x, plain.y), cross_);
  float r = res.y * .5, left = (1. - smoothstep(36., 96., p.x / dp)) * (1. - mix(plain.x, plain.y, cross_));
  float d = (r - length(float2(max(abs(p.x - res.x * .5) - res.x * .5 + r, 0.), p.y - r))) / dp;
  float alpha = mix(mix(.4, .86, left), mix(.9, 1., left), smoothstep(2., 12., d));
  return half4(half3(c * alpha), half(alpha));
}
"""
