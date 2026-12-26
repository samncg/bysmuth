package app.bysmuth

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bysmuth.glass.Backdrop
import app.bysmuth.glass.Cover
import app.bysmuth.glass.Melt
import app.bysmuth.glass.MeltArt
import app.bysmuth.library.Album
import app.bysmuth.library.Playlist
import app.bysmuth.library.Song

/** The recording behind the bars, so a picture that arrives late shows up in the glass too. */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Bars, buttons and panels grow no wider than this. */
val Wide = 480.dp

/** Keeps the clock and the battery readable while a list passes behind them. */
@Composable
fun TopFade(height: Dp, shown: () -> Boolean = { true }) {
    val c = LocalPalette.current.background
    Box(Modifier.fillMaxWidth().height(height + 14.dp).drawBehind { if (shown()) drawRect(Brush.verticalGradient(0f to c.copy(alpha = .94f), .6f to c.copy(alpha = .8f), 1f to c.copy(alpha = 0f))) })
}

fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun count(n: Int, one: String, many: String = one + "s") = if (n == 1) "1 $one" else "$n $many"

/** A hairline, so a white cover doesn't dissolve into a white page. */
@Composable
fun Modifier.edge(shape: Shape): Modifier {
    val color = LocalPalette.current.ink.copy(alpha = .10f)
    return drawWithCache { val o = shape.createOutline(size, layoutDirection, this); onDrawWithContent { drawContent(); drawOutline(o, color, style = Stroke(1.dp.toPx())) } }
}

@Composable
fun Thumb(model: AppModel, album: Album?, modifier: Modifier, shape: Shape = Shapes.thumb) =
    Thumb(album?.id, modifier, shape, { album?.let(model::cachedThumb) }) { album?.let { model.thumb(it) } }

@Composable
fun Thumb(model: AppModel, list: Playlist, songs: List<Song>, modifier: Modifier, shape: Shape = Shapes.thumb) =
    Thumb("${list.name} ${songs.firstOrNull()?.albumId} ${songs.lastOrNull()?.albumId}", modifier, shape, { model.cachedThumb(list, songs) }) { model.thumb(list, songs) }

@Composable
private fun Thumb(key: Any?, modifier: Modifier, shape: Shape, ready: () -> Bitmap?, load: suspend () -> Bitmap?) {
    val c = LocalPalette.current
    val backdrop = LocalBackdrop.current
    val picture by key(key) { produceState(ready()) { if (value == null) { value = load(); backdrop?.touch() } } }
    Box(modifier.clip(shape).background(c.field).edge(shape)) {
        picture?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** An album as a tall card, its cover melting into its own colour. */
@Composable
fun MeltCard(model: AppModel, album: Album, width: Dp = 236.dp, height: Dp = 312.dp, onClick: () -> Unit) {
    var art by remember(album.id) { mutableStateOf<MeltArt?>(null) }
    val melt = remember { Melt() }
    val shown = remember(album.id) { Animatable(0f) }
    val backdrop = LocalBackdrop.current
    LaunchedEffect(album.id) {
        art = model.cardArt(album)
        shown.animateTo(1f, tween(260)) { backdrop?.touch() }
    }
    val base = art?.colors?.ink ?: LocalPalette.current.field
    Box(Modifier.size(width, height).press(shrink = .97f, onClick = onClick).clip(Shapes.card).background(base).edge(Shapes.card)) {
        art?.let { a ->
            // drawn once into its own layer, so scrolling past costs nothing
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value; compositingStrategy = CompositingStrategy.Offscreen }) {
                val half = size.width / 2
                with(melt) { scene(Cover(a, half, half, half), null, a.colors.ink, size.height * .58f..size.height * .985f) }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp, 0.dp, 18.dp, 16.dp)) {
            Label(album.title, Type.card, color = Color.White)
            Label(album.artist, Type.small, color = Color.White.copy(alpha = .86f))
        }
    }
}

@Composable
fun Row(
    title: String, detail: String, current: Boolean = false, accent: Color = LocalPalette.current.accent, lead: @Composable () -> Unit, leadWidth: Dp = 56.dp,
    tall: Boolean = true, detailColor: Color = LocalPalette.current.soft, bleed: Dp = Gutter, trail: @Composable RowScope.() -> Unit = {}, onHold: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val c = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().drawBehind { drawLine(c.line, Offset((leadWidth + 14.dp).toPx(), size.height), Offset(size.width + bleed.toPx(), size.height), 1f) }
            .press(shrink = .98f, onHold = onHold, onClick = onClick).heightIn(min = if (tall) 72.dp else 58.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(leadWidth), contentAlignment = Alignment.Center) { lead() }
        Column(Modifier.weight(1f)) {
            Label(title, Type.row, color = if (current) accent else c.ink)
            if (detail.isNotEmpty()) Label(detail, Type.small, color = detailColor)
        }
        trail()
    }
}

@Composable
fun SongRow(model: AppModel, song: Song, album: Album?, current: Boolean, onMenu: (Rect) -> Unit, mark: Boolean = false, onClick: () -> Unit) {
    val dots = remember { Place() }
    Row(
        song.title, song.artist, current, lead = { Thumb(model, album, Modifier.size(56.dp)) },
        trail = { if (mark && current) Glyph(Icons.Play, "Playing now", size = 16.dp); Dots(clock(song.durationMs), song.title, dots, onMenu) }, onHold = { onMenu(dots.rect) }, onClick = onClick,
    )
}

/** The end of a song's row: how long it is, and its menu. */
@Composable
fun RowScope.Dots(time: String, title: String, place: Place, onMenu: (Rect) -> Unit) {
    val c = LocalPalette.current
    Label(time, Type.small, color = c.soft)
    Box(Modifier.offset(x = 8.dp).size(36.dp, 48.dp).place(place).press(shrink = .8f) { onMenu(place.rect) }.semantics { contentDescription = "Options for $title" }, Alignment.Center) { Glyph(Icons.More, null, size = 20.dp, color = c.soft) }
}

@Composable
fun WideButton(text: String, icon: ImageVector?, modifier: Modifier = Modifier, fill: Color = LocalPalette.current.field, color: Color = LocalPalette.current.accent, height: Dp = 50.dp, onClick: () -> Unit) {
    Row(
        modifier.press(shrink = .96f, onClick = onClick).height(height).clip(Shapes.button).background(fill),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, null, size = 20.dp, color = color)
        Label(text, Type.button, color = color)
    }
}

/** Something that is on or off. All of it can be pressed. */
@Composable
fun Switch(title: String, detail: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val c = LocalPalette.current
    Row(
        modifier.fillMaxWidth().toggleable(on, remember { MutableInteractionSource() }, null, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Label(title, if (detail.isEmpty()) Type.section else Type.row)
            if (detail.isNotEmpty()) Label(detail, Type.small, color = c.soft, lines = 3)
        }
        val at by animateFloatAsState(if (on) 1f else 0f, spring(.75f, 500f), label = "switch")
        val fill = lerp(if (c.dark) Color(0xFF3A3A42) else Color(0xFFDADAE0), c.accent, at.unit())
        val knob = if (on && c.dark) Color(0xFF111114) else Color.White                          // on a light accent a white knob would be lost
        Canvas(Modifier.size(62.dp, 30.dp)) {
            val h = size.height
            drawRoundRect(fill, cornerRadius = CornerRadius(h / 2))
            val gap = 3.dp.toPx()
            val w = 36.dp.toPx()
            drawRoundRect(knob, Offset(gap + (size.width - w - gap * 2) * at, gap), Size(w, h - gap * 2), CornerRadius(h / 2))
        }
    }
}

@Composable
fun Segments(options: List<String>, chosen: Int, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) {
    val c = LocalPalette.current
    Row(modifier.fillMaxWidth().height(46.dp).clip(Shapes.button).background(c.field).padding(3.dp)) {
        options.forEachIndexed { i, text ->
            Box(
                Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = if (i == chosen) "$text, selected" else text }.press(shrink = .97f) { onChoose(i) }
                    .clip(Shapes.thumb).background(if (i == chosen) c.raised else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) { Label(text, Type.small.copy(fontWeight = Type.button.fontWeight), color = if (i == chosen) c.ink else c.soft) }
        }
    }
}
