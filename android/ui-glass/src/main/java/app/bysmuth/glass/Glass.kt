package app.bysmuth.glass

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import kotlin.math.ceil

/** What the glass looks through: a recording of everything drawn behind it. */
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
    internal var version by mutableIntStateOf(0)

    /** Call when something behind the glass changed without its parent being redrawn, such as a picture arriving. */
    fun touch() { version++ }
}

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/** Draws the content as usual and keeps a recording of it for the glass in front, for as long as there is any ([active]). */
fun Modifier.backdropSource(backdrop: Backdrop, background: Color, active: () -> Boolean = { true }): Modifier = this
    .onGloballyPositioned { backdrop.origin = it.positionInRoot() }
    .drawWithContent {
        if (!active()) { drawContent(); return@drawWithContent }
        backdrop.layer.record {
            drawRect(background)
            this@drawWithContent.drawContent()
        }
        drawLayer(backdrop.layer)
    }

/**
 * The shape of the glass itself.
 * rim: width of the curved edge. height and depth: how thick it is. curve: 2 is a dome, 4 a flat slab with rolled edges.
 */
@Immutable
data class Optics(
    val rim: Dp = 18.dp,
    val height: Dp = 16.dp,
    val depth: Dp = 18.dp,
    val curve: Float = 4f,
    val blur: Dp = 1.1.dp,
    val saturation: Float = 1.35f,
    val fringe: Float = 1f,
)

/**
 * Liquid glass. Rays are bent with Snell's law at the curved rim, once per wavelength, which is what splits the colours.
 * Android 13 and up get the real thing, 12 gets frosted glass, and older versions a plain tinted panel.
 *
 * [watch] is read while drawing: pass the scroll position of what is behind, so the glass follows it in the same frame.
 */
@Composable
fun Modifier.glass(
    backdrop: Backdrop,
    shape: SuperellipseShape,
    optics: Optics = Optics(),
    tint: Color,
    watch: () -> Any? = {},
): Modifier {
    var at by remember { mutableStateOf(Offset.Zero) }
    val bent = rememberGraphicsLayer()
    return this
        .onGloballyPositioned { at = it.positionInRoot() }
        .drawWithCache {
            val path = superellipse(size, shape.rx.toPx(), shape.ry.toPx(), shape.n)
            if (Build.VERSION.SDK_INT >= 33) bent.renderEffect = glassEffect(size, shape, optics, tint, density).asComposeRenderEffect()
            else if (Build.VERSION.SDK_INT >= 31) (14 * density).let { bent.renderEffect = RenderEffect.createBlurEffect(it, it, Shader.TileMode.CLAMP).asComposeRenderEffect() }
            onDrawBehind {
                backdrop.version
                watch()
                if (Build.VERSION.SDK_INT >= 31) {
                    val d = backdrop.origin - at
                    bent.record(size = size.toIntSize()) { translate(d.x, d.y) { drawLayer(backdrop.layer) } }
                }
                when {
                    Build.VERSION.SDK_INT >= 33 -> drawLayer(bent)
                    Build.VERSION.SDK_INT >= 31 -> clipPath(path) { drawLayer(bent); drawRect(tint) }
                    else -> drawPath(path, tint.copy(alpha = .94f))
                }
            }
        }
}

/** The bright line around the glass. Its angle is fixed on purpose: it doesn't follow touch, tilt or time. */
fun Modifier.glassRim(shape: SuperellipseShape, dark: Boolean): Modifier = drawWithCache {
    val path: Path = superellipse(size, shape.rx.toPx(), shape.ry.toPx(), shape.n)
    val brush = rimLight(dark, Offset(size.width / 2, size.height / 2))
    onDrawWithContent {
        drawContent()
        rim(path, dark, brush)
    }
}

private fun rimLight(dark: Boolean, center: Offset): Brush {
    val hi = Color.White.copy(alpha = if (dark) .62f else 1f)
    val lo = Color.White.copy(alpha = if (dark) .08f else .18f)
    val stops = Array(49) { i ->
        val f = ((i / 48f - (40 - 90) / 360f) * 2).mod(1f)        // two highlights, facing each other
        val v = if (f < .34f) 1 - f / .34f else if (f > .68f) (f - .68f) / .32f else 0f
        i / 48f to lerp(lo, hi, v)
    }
    return Brush.sweepGradient(*stops, center = center)
}

private fun DrawScope.rim(path: Path, dark: Boolean, light: Brush, strength: Float = 1f) {
    drawPath(path, (if (dark) Color.White else Color(0xFF141832)).copy(alpha = .10f * strength), style = Stroke(.5.dp.toPx()))
    clipPath(path) { drawPath(path, light, strength, Stroke(2.6.dp.toPx())) }     // clipped, so 1.3 dp shows
}

/** Where a drop of glass lies, in pixels, and how much of it is there: from 0 to 1. */
data class Drop(val at: Rect, val strength: Float = 1f)

/**
 * A drop of clear glass that glides over the content it is put on, such as the line of a slider. It bends that content together with
 * what [backdrop] shows behind it. [drop] is read while drawing, so the glass can move and grow in every frame; null means there is none.
 * Before Android 13 nothing bends, and the drop is only a light spot with a bright edge.
 */
@Composable
fun Modifier.glassDrop(backdrop: Backdrop, optics: Optics, tint: Color, dark: Boolean, watch: () -> Any? = {}, drop: DrawScope.() -> Drop?): Modifier {
    var here by remember { mutableStateOf(Offset.Zero) }
    val bent = rememberGraphicsLayer()
    val tools = remember { DropTools() }
    return this
        .onGloballyPositioned { here = it.positionInRoot() }
        .drawWithContent {
            drawContent()
            val (at, strength) = drop() ?: return@drawWithContent
            val round = at.height / 2
            val path = superellipse(at.size, round, round, SuperellipseShape.ROUND).apply { translate(at.topLeft) }
            clipPath(path, ClipOp.Difference) {                                   // the shadow falls beside the glass, not into it
                drawIntoCanvas { it.nativeCanvas.drawPath(path.asAndroidPath(), tools.shadow(density, strength * if (dark) .5f else .2f)) }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                backdrop.version
                watch()
                bent.renderEffect = tools.effect(at.size, optics, tint, density)
                bent.alpha = strength
                bent.record(size = IntSize(ceil(at.width).toInt(), ceil(at.height).toInt())) {
                    translate(-at.left, -at.top) {
                        val d = backdrop.origin - here
                        translate(d.x, d.y) { drawLayer(backdrop.layer) }
                        this@drawWithContent.drawContent()
                    }
                }
                translate(at.left, at.top) { drawLayer(bent) }
            } else drawPath(path, Color.White.copy(alpha = .3f * strength))
            rim(path, dark, rimLight(dark, at.center), strength)
        }
}

/** Kept between frames, because only the size of a drop changes. */
private class DropTools {
    private var shader: RuntimeShader? = null
    private var made: Pair<Size, Color>? = null
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null
    private var paint: Paint? = null

    @RequiresApi(33)
    fun effect(size: Size, optics: Optics, tint: Color, density: Float) = effect?.takeIf { made == size to tint } ?: run {
        val s = shader ?: RuntimeShader(GLASS).also { shader = it }
        val round = (size.height / 2 / density).dp
        made = size to tint
        glassEffect(size, SuperellipseShape(round, round, SuperellipseShape.ROUND), optics, tint, density, s).asComposeRenderEffect().also { effect = it }
    }

    fun shadow(density: Float, alpha: Float): Paint {
        val p = paint ?: Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(9 * density, BlurMaskFilter.Blur.NORMAL) }.also { paint = it }
        return p.apply { color = android.graphics.Color.argb((alpha * 255).toInt(), 0, 0, 0) }
    }
}

@RequiresApi(33)
private fun glassEffect(size: Size, shape: SuperellipseShape, o: Optics, tint: Color, density: Float, shader: RuntimeShader = RuntimeShader(GLASS)): RenderEffect {
    val s = shader.apply {
        setFloatUniform("size", size.width, size.height)
        setFloatUniform("corner", minOf(shape.rx.value * density, size.width / 2), minOf(shape.ry.value * density, size.height / 2))
        setFloatUniform("n", shape.n)
        setFloatUniform("rim", o.rim.value * density)
        setFloatUniform("thick", o.height.value * density, o.depth.value * density)
        setFloatUniform("curve", o.curve)
        setFloatUniform("fringe", o.fringe)
        setFloatUniform("saturation", o.saturation)
        setFloatUniform("dp", density)
        setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
    }
    val glass = RenderEffect.createRuntimeShaderEffect(s, "content")
    val radius = (o.blur.value * density - .5f) / .57735f              // the platform takes a radius, the design is in sigma
    return if (radius <= 0) glass else RenderEffect.createChainEffect(glass, RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
}

private const val GLASS = """
uniform shader content;
uniform float2 size; uniform float2 corner; uniform float n; uniform float rim; uniform float2 thick; uniform float curve;
uniform float fringe; uniform float saturation; uniform float dp; uniform float4 tint;

// how far sideways a ray lands that enters at t (0 = the edge, 1 = where the glass turns flat)
float bend(float t, float index) {
  float u = 1. - t, f = max(1. - pow(u, curve), 1e-4), y = thick.x * pow(f, 1. / curve);
  float slope = thick.x / rim * pow(u, curve - 1.) * pow(f, 1. / curve - 1.), a = atan(slope);
  return tan(a - asin(sin(a) / index)) * (y + thick.y);
}

half4 main(float2 p) {
  float2 h = size * .5, e = p - h, r = min(corner, h), q = abs(e) - h + r, s = float2(e.x < 0. ? -1. : 1., e.y < 0. ? -1. : 1.), out_;
  float d;
  if (q.x > 0. && q.y > 0.) {
    float2 u = max(q / r, float2(1e-4));
    float f = pow(pow(u.x, n) + pow(u.y, n), 1. / n);
    float2 g = pow(u, float2(n - 1.)) / r * pow(f, 1. - n);
    float l = length(g); d = (1. - f) / l; out_ = s * g / l;
  } else {
    float2 z = h - abs(e);
    if (z.x < z.y) { d = z.x; out_ = float2(s.x, 0.); } else { d = z.y; out_ = float2(0., s.y); }
  }
  float cover = smoothstep(-.5, .5, d);
  if (cover <= 0.) return half4(0.);

  float t = clamp(d / rim, .004, 1.);
  float3 c;
  if (t >= 1.) c = float3(content.eval(p).rgb);
  else {
    float3 sum = float3(0.), weight = float3(0.);
    for (int i = 0; i < 7; i++) {                      // seven wavelengths, red to blue
      float k = float(i) / 6.;
      float3 x = (float3(k) - float3(.08, .5, .92)) / float3(.30, .27, .30), w = exp(-x * x);
      float index = 1.5 + (k - .5) * (k > .5 ? .297 : .22) * fringe * 1.3;
      sum += float3(content.eval(clamp(p - out_ * bend(t, index), float2(.5), size - .5)).rgb) * w; weight += w;
    }
    c = sum / weight;
  }
  float l = dot(c, float3(.2126, .7152, .0722));
  c = clamp(mix(float3(l), c, saturation), 0., 1.);
  c = mix(c, tint.rgb, tint.a * smoothstep(1., 13., d / dp));       // thinner at the rim, where the bending shows
  return half4(half3(c * cover), half(cover));
}
"""
