package app.bysmuth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.bysmuth.glass.Backdrop
import app.bysmuth.glass.Optics
import app.bysmuth.glass.SuperellipseShape
import app.bysmuth.library.Music
import app.bysmuth.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Choice(val icon: ImageVector, val text: String, val act: () -> Unit)
class Menu(val choices: List<Choice>, val from: Rect)

/** Something to fill in or confirm. Leave out what it doesn't ask for: a name, or a choice of songs. A long one gets room for many lines. */
class Sheet(val title: String, val ok: String, val text: String = "", val name: String? = null, val picked: List<Song>? = null, val long: Boolean = false, val done: (name: String, songs: List<Song>) -> Unit)

/** The menu and the sheet, which float above every page and the player. */
@Stable
class Overlay {
    var menu by mutableStateOf<Menu?>(null)
    var sheet by mutableStateOf<Sheet?>(null)
    var equalizer by mutableStateOf(false)
    val shown: Boolean get() = menu != null || sheet != null || equalizer
    fun close() { menu = null; sheet = null; equalizer = false }
}

internal fun cdChoice(on: Boolean, set: (Boolean) -> Unit) = Choice(Icons.Cd, if (on) "Turn off CD mode" else "Turn on CD mode") { set(!on) }

val LocalOverlay = staticCompositionLocalOf { Overlay() }

/** Remembers where something is on screen, so a menu can open out of it. */
class Place { var at: LayoutCoordinates? = null; val rect: Rect get() = at?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero }
fun Modifier.place(p: Place) = onPlaced { p.at = it }

@Composable
fun OverlayHost(model: AppModel, music: Music, overlay: Overlay, behind: Backdrop) {
    val menu = overlay.menu
    val sheet = overlay.sheet
    var lastMenu by remember { mutableStateOf<Menu?>(null) }
    var lastSheet by remember { mutableStateOf<Sheet?>(null) }
    if (menu != null) lastMenu = menu
    if (sheet != null) lastSheet = sheet
    val m = animateFloatAsState(if (menu != null) 1f else 0f, spring(.74f, 420f, .002f), label = "menu") { if (it == 0f) lastMenu = null }
    val s = animateFloatAsState(if (sheet != null) 1f else 0f, spring(.92f, 300f, .001f), label = "sheet") { if (it == 0f) lastSheet = null }
    var withEqualizer by remember { mutableStateOf(false) }
    if (overlay.equalizer) withEqualizer = true
    val e = animateFloatAsState(if (overlay.equalizer) 1f else 0f, spring(.92f, 300f, .001f), label = "equalizer") { if (it == 0f) withEqualizer = false }
    val c = LocalPalette.current

    if (overlay.shown) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = maxOf(s.value * .45f, e.value * .25f).unit()) }.pointerInput(Unit) { detectTapGestures { overlay.close() } })

    lastMenu?.let { shown ->
        Box(
            Modifier.fillMaxSize().layout { content, all ->
                val edge = 12.dp.roundToPx()
                val p = content.measure(Constraints(maxWidth = 256.dp.roundToPx(), maxHeight = all.maxHeight * 6 / 10))
                val below = shown.from.bottom + p.height + edge * 3 < all.maxHeight
                val y = if (below) shown.from.bottom.toInt() + edge / 2 else shown.from.top.toInt() - p.height - edge / 2
                layout(all.maxWidth, all.maxHeight) {
                    p.placeWithLayer((shown.from.right.toInt() - p.width).coerceIn(edge, all.maxWidth - p.width - edge), y.coerceIn(edge * 3, all.maxHeight - p.height - edge)) {
                        val v = m.value
                        scaleX = .3f + .7f * v; scaleY = scaleX; alpha = (v * 1.6f).coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(.92f, if (below) 0f else 1f)
                    }
                }
            },
        ) {
            Column(Modifier.width(256.dp).glassPanel(behind, Shapes.menu, .82f, Optics(24.dp, 22.dp, 20.dp, 4f, 5.dp), { m.value }).clip(Shapes.menu).verticalScroll(rememberScrollState()).padding(8.dp)) {
                for (choice in shown.choices) Row(
                    Modifier.fillMaxWidth().press(shrink = .97f) { if (overlay.menu === shown) { overlay.menu = null; choice.act() } }.height(50.dp).padding(horizontal = 14.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Glyph(choice.icon, null)
                    Label(choice.text, Type.row)
                }
            }
        }
    }

    lastSheet?.let { shown ->
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = (1 - s.value) * size.height }.statusBarsPadding().padding(top = 18.dp), Alignment.BottomCenter) {
            Box(Modifier.widthIn(max = 600.dp).fillMaxWidth().clip(SuperellipseShape(44.dp)).background(if (c.dark) Color(0xFF17171B) else Color.White).pointerInput(Unit) { detectTapGestures { } }) {
                SheetContent(model, music, shown) { overlay.sheet = null }
            }
        }
    }
    if (withEqualizer) EqualizerSheet(model.equalizer, model.spotify.offered, { e.value }) { overlay.equalizer = false }
    BackHandler(overlay.shown) { overlay.close() }
}

@Composable
private fun SheetContent(model: AppModel, music: Music, sheet: Sheet, close: () -> Unit) {
    val c = LocalPalette.current
    val focus = LocalFocusManager.current
    val ask = remember { FocusRequester() }
    var name by remember(sheet) { mutableStateOf(sheet.name.orEmpty()) }
    var query by remember(sheet) { mutableStateOf("") }
    val picked = remember(sheet) { mutableStateSetOf<Long>().apply { sheet.picked?.forEach { add(it.id) } } }
    val everything = remember(sheet, music) { (sheet.picked.orEmpty() + music.songs).distinctBy { it.id } }          // chosen ones first, so they can be seen
    val songs by produceState(everything, everything, query) { value = if (query.isBlank()) everything else withContext(Dispatchers.Default) { music.search(query).first } }
    if (sheet.name != null && sheet.picked == null) LaunchedEffect(sheet) { ask.requestFocus() }

    Column(Modifier.padding(20.dp, 24.dp, 20.dp, 14.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(14.dp)) {
        Label(sheet.title, Type.section, lines = 2)
        if (sheet.text.isNotEmpty()) Label(sheet.text, Type.body, color = c.soft, lines = 5)
        if (sheet.long) LongField(name, Modifier.weight(1f, fill = false).focusRequester(ask)) { name = it }
        else if (sheet.name != null) Field(name, "Playlist name", null, Modifier.focusRequester(ask), capital = true) { name = it.take(60) }
        if (sheet.picked != null) {
            if (music.songs.size > 8) Field(query, "Find songs", Icons.Search) { query = it }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(songs, { it.id }) { s ->
                    val on = s.id in picked
                    Row(s.title, s.artist, lead = { Thumb(model, music.album(s.albumId), Modifier.size(44.dp)) }, leadWidth = 44.dp, tall = false, bleed = 0.dp, trail = {
                        Box(Modifier.size(26.dp).clip(Shapes.round).background(if (on) c.accent else c.field).semantics { selected = on; contentDescription = if (on) "Chosen" else "Not chosen" }, Alignment.Center) {
                            if (on) Glyph(Icons.Check, null, size = 16.dp, color = c.background)
                        }
                    }) { if (!picked.add(s.id)) picked.remove(s.id) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            WideButton("Cancel", null, Modifier.weight(1f), color = c.ink) { focus.clearFocus(); close() }
            WideButton(sheet.ok, null, Modifier.weight(1f), c.accent, if (c.dark) Color.Black else Color.White) {
                focus.clearFocus()
                close()
                // songs that were already in the list keep their order, new ones follow
                val had = sheet.picked.orEmpty()
                val hadIds = had.mapTo(HashSet()) { it.id }
                sheet.done(name.trim(), had.filter { it.id in picked } + music.songs.filter { it.id in picked && it.id !in hadIds })
            }
        }
    }
}

@Composable
private fun LongField(value: String, modifier: Modifier, onChange: (String) -> Unit) {
    val c = LocalPalette.current
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().heightIn(min = 190.dp).clip(Shapes.button).background(c.field).padding(14.dp).semantics { contentDescription = "Lyrics" },
        textStyle = Type.artist.copy(color = c.ink), cursorBrush = SolidColor(c.accent), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

@Composable
fun Field(value: String, hint: String, icon: ImageVector?, modifier: Modifier = Modifier, capital: Boolean = false, onChange: (String) -> Unit) {
    val c = LocalPalette.current
    var typed by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }      // an existing name starts with the cursor behind it
    if (typed.text != value) typed = TextFieldValue(value, TextRange(value.length))
    // the box is part of the text field, so a tap anywhere on it starts typing
    BasicTextField(
        typed, { typed = it; if (it.text != value) onChange(it.text) }, modifier.fillMaxWidth().height(50.dp).clip(Shapes.button).background(c.field).semantics { contentDescription = hint }, singleLine = true,
        textStyle = Type.artist.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(capitalization = if (capital) KeyboardCapitalization.Sentences else KeyboardCapitalization.None),
    ) { field ->
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (icon != null) Glyph(icon, null, size = 21.dp, color = c.soft)
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                if (value.isEmpty()) Label(hint, Type.artist, color = c.soft)
                field()
            }
        }
    }
}
