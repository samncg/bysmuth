package app.bysmuth

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.bysmuth.glass.CoverColors
import app.bysmuth.glass.SuperellipseShape
import kotlin.math.max
import kotlin.math.min

@Immutable
data class Palette(
    val dark: Boolean,
    val background: Color = if (dark) Color.Black else Color.White,
    val ink: Color = if (dark) Color.White else Color(0xFF0B0B0F),
    val soft: Color = if (dark) Color(0xFF9D9DA8) else Color(0xFF6A6A74),
    val line: Color = if (dark) Color(0xFF28282E) else Color(0xFFE4E4E9),
    val field: Color = if (dark) Color(0xFF1C1C21) else Color(0xFFEFEFF2),
    val raised: Color = if (dark) Color(0xFF45454D) else Color.White,
    val press: Color = if (dark) Color.White.copy(alpha = .14f) else Color(0xFF141628).copy(alpha = .085f),
    val glass: Color = if (dark) Color(0xFF1B1B20) else Color.White,
    val accent: Color = if (dark) Color(0xFFF0587A) else Color(0xFFC8143C),
)

val LocalPalette = staticCompositionLocalOf { Palette(true) }

private fun contrast(a: Color, b: Color): Float { val x = a.luminance() + .05f; val y = b.luminance() + .05f; return max(x, y) / min(x, y) }

/** The colour of an album's page: that of its cover's lowest edge. A middling one gets a little darker, since neither white nor black reads well on it. */
fun CoverColors.page(): Color {
    var c = edge
    if (c.luminance() < .27f) while (c.luminance() > .165f) c = Color(c.red * .97f, c.green * .97f, c.blue * .97f)
    return c
}

/** The look of a [page] in a colour of its own, whatever the theme: white or black text, whichever reads better, and shades of the page for the rest. */
fun CoverColors.look(page: Color = page()): Palette {
    val dark = contrast(Color.White, page) >= 4.5f
    val ink = if (dark) Color.White else Color(0xFF050507)
    val away = if (dark) Color.Black else Color.White
    val l = page.luminance()
    // buttons differ from the page in the direction that keeps their text clear, except where the page is almost black or white already
    val field = if (dark && l > .05f) lerp(page, away, .26f) else if (!dark && l < .75f) lerp(page, away, .38f) else lerp(page, ink, if (dark) .13f else .07f)
    var part = .62f
    while (part < 1f && contrast(lerp(page, ink, part), page) < 4.5f) part += .04f
    val own = if (dark) tone else this.ink
    return Palette(
        dark, page, ink, soft = lerp(page, ink, part.coerceAtMost(1f)), line = lerp(page, ink, .14f), field = field, raised = lerp(page, ink, .3f), press = ink.copy(alpha = .14f),
        glass = lerp(page, Palette(dark).glass, .55f), accent = if (min(contrast(own, page), contrast(own, field)) >= 4.5f) own else ink,
    )
}

/** The look of a page with a cover in these [colors]. A colour that arrives late fades in. */
@Composable
fun Palette.tinted(colors: CoverColors?): Palette {
    val page by animateColorAsState(colors?.page() ?: background, tween(280), label = "page")
    return remember(this, page, colors) { colors?.look(page) ?: this }
}

/** What lies over a page follows its look softly. */
@Composable
fun Palette.eased(): Palette {
    @Composable fun ease(c: Color) = animateColorAsState(c, tween(220), label = "look").value
    return copy(ink = ease(ink), soft = ease(soft), glass = ease(glass), accent = ease(accent))
}

object Shapes {
    val bar = SuperellipseShape(46.dp, 30.dp)
    val tabs = SuperellipseShape(52.dp, 34.dp)
    val pill = SuperellipseShape(44.dp, 29.dp)
    val tools = SuperellipseShape(42.dp, 27.dp)
    val button = SuperellipseShape(17.dp)
    val card = SuperellipseShape(30.dp)
    val cover = SuperellipseShape(20.dp)
    val thumb = SuperellipseShape(12.dp)
    val panel = SuperellipseShape(42.dp)
    val menu = SuperellipseShape(36.dp)
    val round = SuperellipseShape(100.dp, 100.dp, SuperellipseShape.ROUND)
}

private fun style(size: Float, weight: Int, spacing: Float, line: Float = 1.3f) =
    TextStyle(fontSize = size.sp, fontWeight = FontWeight(weight), letterSpacing = spacing.em, lineHeight = (size * line).sp)

object Type {
    val page = style(34f, 750, -.035f, 1.15f)
    val section = style(22f, 700, -.025f)
    val title = style(27f, 750, -.03f, 1.2f)
    val song = style(23f, 750, -.03f, 1.2f)
    val artist = style(17f, 400, -.01f, 1.35f)
    val lyric = style(28f, 750, -.025f, 1.2f)
    val verse = style(20f, 600, -.015f, 1.35f)
    val row = style(16.5f, 500, -.012f)
    val button = style(16f, 650, -.01f)
    val body = style(16f, 400, -.005f, 1.45f)
    val small = style(14f, 400, 0f, 1.35f)
    val time = style(13f, 550, 0f)
    val tab = style(12.5f, 600, -.01f, 1.1f)
    val card = style(18f, 700, -.02f)
}

@Composable
fun Label(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalPalette.current.ink, lines: Int = 1) =
    BasicText(text, modifier, style.copy(color = color), overflow = TextOverflow.Ellipsis, maxLines = lines)

@Composable
fun Glyph(icon: ImageVector, label: String?, modifier: Modifier = Modifier, size: Dp = 24.dp, color: Color = LocalPalette.current.ink) =
    Image(icon, label, modifier.size(size), colorFilter = ColorFilter.tint(color))

/** Everything that can be pressed gives a little under the finger. */
@Composable
fun Modifier.press(label: String? = null, shrink: Float = .94f, role: Role? = Role.Button, onHold: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (down) shrink else 1f, spring(.55f, 700f), label = "press")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .combinedClickable(source, indication = null, onClickLabel = label, role = role, onLongClick = onHold, onClick = onClick)
}

object Icons {
    val Home = fill("M11.1 2.9a1.5 1.5 0 0 1 1.8 0l7.5 5.8c.4.3.6.7.6 1.2v9.4c0 .9-.8 1.7-1.7 1.7h-3.6c-.6 0-1-.4-1-1v-4.600c0-.5-.4-.9-.9-.9h-3.6c-.5 0-.9.4-.9.9V20c0 .6-.4 1-1 1H4.700C3.800 21 3 20.200 3 19.300V9.900c0-.5.2-.9.6-1.200z")
    val Library = icon(
        Part("M7 2.500h10M5 5.500h14", 1.8f),
        Part("M5.500 8h13A2.500 2.500 0 0 1 21 10.500v8a2.500 2.500 0 0 1-2.500 2.500h-13A2.500 2.500 0 0 1 3 18.500v-8A2.500 2.500 0 0 1 5.500 8zM12 10.300a4.200 4.200 0 1 0 0 8.400 4.200 4.200 0 0 0 0-8.400zm0 3a1.200 1.200 0 1 1 0 2.400 1.200 1.200 0 0 1 0-2.400z"),
    )
    val Search = line("M10.500 3.800a6.700 6.700 0 1 0 0 13.400a6.700 6.700 0 1 0 0-13.400M15.600 15.600L21 21", 2.4f)
    val Settings = line("M3.500 7h7M17.500 7h3M3.500 17h3M13.500 17h7M14 4.300a2.700 2.700 0 1 0 0 5.400a2.700 2.700 0 1 0 0-5.400M10 14.300a2.700 2.700 0 1 0 0 5.400a2.700 2.700 0 1 0 0-5.400", 2.2f)
    val Play = fill("M7 4.300c0-1.100 1.200-1.700 2.100-1.200l12 7.700c.9.500.9 1.800 0 2.400l-12 7.700c-.9.500-2.100-.1-2.100-1.200z")
    val Pause = fill("M6.500 3.500h2a1.500 1.500 0 0 1 1.500 1.500v14a1.500 1.500 0 0 1-1.500 1.500h-2a1.500 1.500 0 0 1-1.500-1.500v-14a1.500 1.500 0 0 1 1.500-1.500zM15.500 3.500h2a1.500 1.500 0 0 1 1.500 1.500v14a1.500 1.500 0 0 1-1.500 1.500h-2a1.500 1.500 0 0 1-1.500-1.500v-14a1.500 1.500 0 0 1 1.500-1.500z")
    val Next = icon(Part("M2 5.700c0-.9 1-1.500 1.800-1L13 10.600V5.700c0-.9 1-1.500 1.800-1l10.400 6.500c.7.400.7 1.300 0 1.700l-10.400 6.400c-.8.500-1.800 0-1.800-1v-4.900l-9.200 5.900c-.8.500-1.800 0-1.800-1z"), width = 28f)
    val Previous = icon(Part("M26 5.700c0-.9-1-1.500-1.800-1L15 10.600V5.700c0-.9-1-1.500-1.800-1l-10.400 6.500c-.7.400-.7 1.300 0 1.700l10.400 6.400c.8.500 1.800 0 1.800-1v-4.900l9.200 5.900c.8.500 1.800 0 1.800-1z"), width = 28f)
    val More = fill("M5 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4zM12 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4zM19 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4z")
    val Back = line("M15 4.500L7.500 12l7.500 7.500", 2.6f)
    val Plus = line("M12 5v14M5 12h14", 2.2f)
    val Check = line("M5 12.500l4.500 4.500L19 7.500", 2.6f)
    val Chevron = line("M9 5l7 7-7 7", 2.2f)
    val Trash = line("M4 6.500h16M9 6V4.500C9 3.700 9.700 3 10.500 3h3c.8 0 1.500.7 1.500 1.500V6m3 .5l-.800 12.300c-.1 1.200-1 2.200-2.300 2.200H9.100c-1.300 0-2.200-1-2.300-2.200L6 6.500", 2.1f)
    val Pencil = line("M4 20l1-4.500L16.200 4.300a1.800 1.800 0 0 1 2.600 0l.9.9a1.800 1.800 0 0 1 0 2.600L8.500 19zM14 6.500l3.500 3.500", 2.1f)
    val PlayNext = line("M3.500 7h9M3.500 12h9M3.500 17h6M15.500 11.500v8l5.500-4z", 2.1f)
    val Grip = line("M5 9h14M5 15h14", 2.2f)
    val Minus = line("M6 12h12", 2.6f)
    const val STAR = "M12 2.600l2.800 6 6.500.8-4.800 4.500 1.300 6.500L12 17.200l-5.800 3.200 1.300-6.500L2.700 9.400l6.500-.8z"
    val Star = line(STAR, 1.7f)
    val StarFilled = icon(Part(STAR), Part(STAR, 1.7f))
    val Queue = line("M9 6h11.500M9 12h11.500M9 18h11.500M4 6h.01M4 12h.01M4 18h.01", 2.4f)
    val Repeat = line("M4 11V9.500A3.500 3.500 0 0 1 7.500 6H20m-3-3l3 3-3 3M20 13v1.500a3.500 3.500 0 0 1-3.500 3.500H4m3 3l-3-3 3-3", 2.1f)
    val Shuffle = line("M3 7h3.500c1.500 0 2.700.8 3.500 2l4 6c.8 1.200 2 2 3.500 2H21m-3-3l3 3-3 3M3 17h3.500c1.500 0 2.700-.8 3.500-2m4-6c.8-1.200 2-2 3.500-2H21m-3-3l3 3-3 3", 2.1f)
    val Lyrics = line("M6.500 4h11A3 3 0 0 1 20.500 7v7.500a3 3 0 0 1-3 3h-4.700L8.500 21v-3.500h-2a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3zM8 8.800h8M8 12.700h5", 2.1f)
    val Person = line("M12 3.800a4 4 0 1 0 0 8a4 4 0 1 0 0-8M4.300 20.200c.7-3.300 3.700-5.200 7.700-5.200s7 1.900 7.700 5.200", 2.1f)
    val Compass = line("M12 3.500a8.500 8.500 0 1 0 0 17a8.500 8.500 0 1 0 0-17M15.600 8.400l-2.100 5.100-5.100 2.100 2.100-5.100z", 2.1f)
    val Clock = line("M12 3.500a8.500 8.500 0 1 0 0 17a8.500 8.500 0 1 0 0-17M12 7.500V12l3 2", 2.1f)
    val File = line("M7 3h6.500L19 8.500V18a3 3 0 0 1-3 3H8a3 3 0 0 1-3-3V5a2 2 0 0 1 2-2zM13.500 3.500V9H19", 2.1f)
    val Disc = line("M7.500 3.500h9a4 4 0 0 1 4 4v9a4 4 0 0 1-4 4h-9a4 4 0 0 1-4-4v-9a4 4 0 0 1 4-4zM12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6", 2.1f)

    val Cd = line("M12 3.300a8.700 8.700 0 1 0 0 17.400a8.700 8.700 0 1 0 0-17.400M12 9.300a2.700 2.700 0 1 0 0 5.400a2.700 2.700 0 1 0 0-5.400", 2.1f)
    val Equalizer = line("M5 20v-5M5 10.500V4M12 20v-8.500M12 7.500V4M19 20v-3M19 12.500V4M2.800 15h4.400M9.800 7.500h4.400M16.800 17h4.400", 2.1f)

    private class Part(val path: String, val stroke: Float = 0f)
    private fun fill(path: String) = icon(Part(path))
    private fun line(path: String, width: Float) = icon(Part(path, width))
    private fun icon(vararg parts: Part, width: Float = 24f): ImageVector =
        ImageVector.Builder(defaultWidth = width.dp, defaultHeight = 24.dp, viewportWidth = width, viewportHeight = 24f).apply {
            for (p in parts) {
                val nodes = PathParser().parsePathString(p.path).toNodes()
                if (p.stroke > 0) addPath(nodes, stroke = SolidColor(Color.Black), strokeLineWidth = p.stroke, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
                else addPath(nodes, pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black))
            }
        }.build()
}
