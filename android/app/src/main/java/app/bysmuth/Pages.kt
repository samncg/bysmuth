package app.bysmuth

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import app.bysmuth.glass.CoverColors
import app.bysmuth.library.Playlist
import app.bysmuth.library.entry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bysmuth.glass.Cover
import app.bysmuth.glass.Melt
import app.bysmuth.glass.MeltArt
import app.bysmuth.library.Album
import app.bysmuth.library.Music
import app.bysmuth.library.Song

val Gutter = 20.dp

/** What a page of songs shows: an album or a playlist. */
class Detail(val key: String, val title: String, val by: String, val year: Int, val songs: List<Song>, val album: Album? = null, val list: Playlist? = null)

class PageActions(
    val open: (key: String) -> Unit,
    val play: (songs: List<Song>, at: Int, shuffle: Boolean) -> Unit,
    val menu: (song: Song, from: Rect, list: Playlist?) -> Unit,
)

@Composable
fun HomePage(model: AppModel, music: Music, width: Dp, list: LazyListState, reel: LazyListState, padding: PaddingValues, go: PageActions) {
    val recent = remember(music) { music.albums.sortedByDescending { it.addedAt }.take(12) }
    val across = columns(width)
    val rest = remember(music) { (music.albums - recent.toSet()).ifEmpty { music.albums }.shuffled() }.take(across * 4)
    // albums that arrive while the reel is at its start belong in view
    var first by remember { mutableStateOf(recent.firstOrNull()?.id) }
    LaunchedEffect(recent) { if (first != recent.firstOrNull()?.id) { first = recent.firstOrNull()?.id; if (reel.firstVisibleItemIndex < 12) reel.scrollToItem(0) } }
    LazyColumn(Modifier.fillMaxSize(), list, padding) {
        item { Label("Home", Type.page, Modifier.padding(horizontal = Gutter, vertical = 8.dp)) }
        if (music.songs.isEmpty()) item { Empty("No music found", "Copy songs to the Music folder and they'll show up here.") }
        else {
            item { Label("Recently added", Type.section, Modifier.padding(Gutter, 8.dp, Gutter, 12.dp)) }
            item {
                LazyRow(state = reel, contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(recent, { it.id }) { a -> MeltCard(model, a) { go.open(a.key) } }
                }
            }
            item {
                WideButton("Shuffle all songs", Icons.Shuffle, Modifier.padding(Gutter, 22.dp, Gutter, 8.dp).widthIn(max = Wide).fillMaxWidth()) { go.play(music.songs, music.songs.indices.random(), true) }
            }
            item { Label("From your library", Type.section, Modifier.padding(Gutter, 18.dp, Gutter, 12.dp)) }
            grid(model, rest, across, go.open)
        }
    }
}

val Album.key get() = "a$id"
val Playlist.key get() = "p$id"

private fun columns(width: Dp) = ((width - Gutter) / 190.dp).toInt().coerceAtLeast(2)

private fun LazyListScope.grid(model: AppModel, albums: List<Album>, across: Int, open: (String) -> Unit) = items(albums.chunked(across), { it.first().id }) { pair ->
    Row(Modifier.fillMaxWidth().padding(Gutter, 0.dp, Gutter, 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for (a in pair) Column(Modifier.weight(1f).press(shrink = .97f) { open(a.key) }) {
            Thumb(model, a, Modifier.fillMaxWidth().aspectRatio(1f), Shapes.cover)
            Label(a.title, Type.row, Modifier.padding(top = 8.dp))
            Label(a.artist, Type.small, color = LocalPalette.current.soft)
        }
        repeat(across - pair.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
fun LibraryPage(model: AppModel, music: Music, width: Dp, lists: List<Playlist>, current: Long?, tab: Int, onTab: (Int) -> Unit, list: LazyListState, padding: PaddingValues, go: PageActions) = Box {
    val across = columns(width)
    LazyColumn(Modifier.fillMaxSize(), list, padding) {
        item { Label("Library", Type.page, Modifier.padding(horizontal = Gutter, vertical = 8.dp)) }
        item { Segments(listOf("Songs", "Albums", "Playlists"), tab, Modifier.padding(Gutter, 4.dp, Gutter, 14.dp).widthIn(max = Wide), onTab) }
        when (tab) {
            1 -> if (music.albums.isEmpty()) item { Empty("No albums yet", "Copy songs to the Music folder and they'll show up here.") } else grid(model, music.albums, across, go.open)
            2 -> items(lists, { "p${it.id}" }) { l ->
                val songs = remember(l, music) { l.songs(music) }
                Box(Modifier.padding(horizontal = Gutter)) {
                    Row(l.name, count(songs.size, "song"), lead = { Thumb(model, l, songs, Modifier.size(56.dp)) }, trail = { Glyph(Icons.Chevron, null, size = 20.dp, color = LocalPalette.current.soft) }) { go.open(l.key) }
                }
            }
            else -> if (music.songs.isEmpty()) item { Empty("No songs yet", "Copy songs to the Music folder and they'll show up here.") }
            else itemsIndexed(music.songs, { _, s -> s.id }) { i, s ->
                Box(Modifier.padding(horizontal = Gutter)) { SongRow(model, s, music.album(s.albumId), s.id == current, { go.menu(s, it, null) }) { go.play(music.songs, i, false) } }
            }
        }
    }
    if (tab == 0 && music.songs.size > 60) FastScroll(list, padding, 2, music.songs.size) { music.songs[it].title }
    if (tab == 1 && music.albums.size > 60) FastScroll(list, padding, 2, (music.albums.size + across - 1) / across) { music.albums[it * across].title }
}

/** A handle at the edge of long lists. It shows while the list moves; dragging it flies through the alphabet. */
@Composable
private fun BoxScope.FastScroll(list: LazyListState, padding: PaddingValues, first: Int, count: Int, name: (Int) -> String) {
    val c = LocalPalette.current
    var held by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(list.isScrollInProgress, held) { if (list.isScrollInProgress || held) shown = true else { delay(1200); shown = false } }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, label = "handle")
    if (alpha == 0f) return
    val top = padding.calculateTopPadding()
    BoxWithConstraints(Modifier.align(Alignment.TopEnd).padding(top = top, bottom = padding.calculateBottomPadding()).fillMaxHeight().width(120.dp).graphicsLayer { this.alpha = alpha }) {
        val track = constraints.maxHeight - with(LocalDensity.current) { 56.dp.toPx() }
        fun place() = ((list.firstVisibleItemIndex - first).coerceAtLeast(0).toFloat() / (count - list.layoutInfo.visibleItemsInfo.size + 1).coerceAtLeast(1)).coerceIn(0f, 1f)
        var at by remember { mutableFloatStateOf(0f) }
        Box(
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, ((if (held) at else place()) * track).roundToInt()) }.size(24.dp, 56.dp)
                .pointerInput(count, track) {
                    detectVerticalDragGestures(onDragStart = { at = place(); held = true }, onDragEnd = { held = false }, onDragCancel = { held = false }) { change, dy ->
                        change.consume()
                        at = (at + dy / track).coerceIn(0f, 1f)
                        list.requestScrollToItem(first + (at * (count - 1)).roundToInt())
                    }
                },
            Alignment.CenterEnd,
        ) { Box(Modifier.padding(end = 4.dp).size(if (held) 8.dp else 5.dp, 52.dp).clip(Shapes.round).background(c.ink.copy(alpha = if (held) .8f else .4f))) }
        if (held) Box(Modifier.offset { IntOffset(0, (at * track).roundToInt() - 4.dp.roundToPx()) }.size(64.dp).clip(Shapes.cover).background(c.accent), Alignment.Center) {
            val letter = name((at * (count - 1)).roundToInt()).firstOrNull { !it.isWhitespace() }?.uppercaseChar() ?: '#'
            Label(if (letter.isLetter()) letter.toString() else "#", Type.page, color = if (c.dark) Color.Black else Color.White)
        }
    }
}

@Composable
fun SearchPage(model: AppModel, music: Music, current: Long?, list: LazyListState, padding: PaddingValues, go: PageActions) {
    var query by rememberSaveable { mutableStateOf("") }
    // what was found, and for which words: with a big library this can lag a moment behind the typing
    val found by produceState(Triple("", emptyList<Song>(), emptyList<Album>()), music, query) {
        value = withContext(Dispatchers.Default) { music.search(query).let { (songs, albums) -> Triple(query, songs, albums.take(6)) } }
    }
    val (words, songs, albums) = found
    LazyColumn(Modifier.fillMaxSize().imePadding(), list, padding) {
        item { Label("Search", Type.page, Modifier.padding(horizontal = Gutter, vertical = 8.dp)) }
        item { Box(Modifier.padding(Gutter, 4.dp, Gutter, 16.dp)) { Field(query, "Songs, albums and artists", Icons.Search) { query = it } } }
        if (words.isNotBlank() && songs.isEmpty() && albums.isEmpty()) item { Empty("Nothing matches “${words.trim()}”", "Check the spelling, or try fewer words.") }
        items(albums, { "a" + it.id }) { a ->
            Box(Modifier.padding(horizontal = Gutter)) { Row(a.title, "Album, ${a.artist}", lead = { Thumb(model, a, Modifier.size(56.dp)) }) { go.open(a.key) } }
        }
        itemsIndexed(songs, { _, s -> s.id }) { i, s ->
            Box(Modifier.padding(horizontal = Gutter)) { SongRow(model, s, music.album(s.albumId), s.id == current, { go.menu(s, it, null) }) { go.play(songs, i, false) } }
        }
    }
}

@Composable
fun SettingsPage(model: AppModel, music: Music, look: Look, desk: LyricsDesk, linked: Boolean, list: LazyListState, padding: PaddingValues) {
    val taste by model.taste.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), list, padding) {
        item { Label("Settings", Type.page, Modifier.padding(horizontal = Gutter, vertical = 8.dp)) }
        item { Label("Appearance", Type.section, Modifier.padding(Gutter, 8.dp, Gutter, 12.dp)) }
        item { Segments(listOf("Automatic", "Light", "Dark"), look.ordinal, Modifier.padding(horizontal = Gutter).widthIn(max = Wide)) { model.setLook(Look.entries[it]) } }
        item { Choose("Moving background", "The colours around the cover drift slowly while music plays.", taste.drift) { model.setTaste(taste.copy(drift = it)) } }
        item { Choose("Keep the screen on", "While the player is open and music plays.", taste.awake) { model.setTaste(taste.copy(awake = it)) } }
        item { Label("CD mode", Type.section, Modifier.padding(Gutter, 28.dp, Gutter, 0.dp)) }
        item {
            val cd by model.cd.collectAsStateWithLifecycle()
            Choose("Show a CD", "Puts the cover on a spinning disc in the player.", cd, model::setCd)
            AnimatedVisibility(cd) {
                Column {
                    Choose("Spinning", Taste.Spins, taste.spin) { model.setTaste(taste.copy(spin = it)) }
                    Choose("Rainbow", Taste.Shines, taste.shine) { model.setTaste(taste.copy(shine = it)) }
                    Choose("Disc", listOf("With the cover", "Bare silver"), if (taste.silver) 1 else 0) { model.setTaste(taste.copy(silver = it == 1)) }
                    Choose("Light follows tilting", "Tilt the phone, and the rainbow moves across the disc.", taste.tilt) { model.setTaste(taste.copy(tilt = it)) }
                }
            }
        }
        item { Label("Sound", Type.section, Modifier.padding(Gutter, 28.dp, Gutter, 6.dp)) }
        item {
            val overlay = LocalOverlay.current
            val tone by model.equalizer.tone.collectAsStateWithLifecycle()
            Label(if (tone.changes) "The equalizer is on (${presetName(tone)}), so your music sounds different from the files." else "The equalizer is off, so Bysmuth leaves the sound of your files alone.", Type.body, Modifier.padding(horizontal = Gutter), LocalPalette.current.soft, 4)
            WideButton("Equalizer", Icons.Equalizer, Modifier.padding(Gutter, 14.dp, Gutter, 0.dp).widthIn(max = Wide).fillMaxWidth()) { overlay.equalizer = true }
        }
        item { Label("Music", Type.section, Modifier.padding(Gutter, 28.dp, Gutter, 6.dp)) }
        item {
            Label("${count(music.songs.size, "song")} on ${count(music.albums.size, "album")}. New files show up by themselves. Short clips without tags, such as voice messages, are left out.", Type.body, Modifier.padding(horizontal = Gutter), LocalPalette.current.soft, 5)
        }
        item { Label("Lyrics", Type.section, Modifier.padding(Gutter, 28.dp, Gutter, 6.dp)) }
        item {
            Label("Bysmuth shows the lyrics inside your files. To use .lrc files too, choose the folder they are in. An .lrc file needs the same name as its song.", Type.body, Modifier.padding(horizontal = Gutter), LocalPalette.current.soft, 9)
        }
        items(desk.folders, { it.uri.toString() }) { f ->
            Row(Modifier.padding(Gutter, 8.dp, Gutter - 12.dp, 0.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Label(f.name, Type.row, Modifier.weight(1f))
                IconButton(Icons.Trash, "Stop using ${f.name}", 48, 22, LocalPalette.current.soft) { desk.removeFolder(f) }
            }
        }
        item { WideButton(if (desk.folders.isEmpty()) "Choose folder" else "Add another folder", null, Modifier.padding(Gutter, 14.dp).widthIn(max = Wide).fillMaxWidth()) { desk.pickFolder() } }
        if (desk.canLook) item { Choose("Look for lyrics online", "For your songs without any. LRCLIB, a free database, then gets the title, artist, album and length.", taste.lookUp) { model.setTaste(taste.copy(lookUp = it)) } }
        item { Choose("Lyrics size", Taste.Sizes, taste.words) { model.setTaste(taste.copy(words = it)) } }
        spotifySettings(model.spotify, linked)
    }
}

@Composable
private fun Choose(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) = Switch(title, detail, on, Modifier.padding(Gutter, 10.dp, Gutter, 0.dp).widthIn(max = Wide), onChange)

@Composable
private fun Choose(title: String, options: List<String>, chosen: Int, onChoose: (Int) -> Unit) = Column(Modifier.padding(Gutter, 16.dp, Gutter, 0.dp).widthIn(max = Wide)) {
    Label(title, Type.row, Modifier.padding(bottom = 8.dp))
    Segments(options, chosen, onChoose = onChoose)
}

/** How far a cover at the top of a page starts below the screen's edge. The picture runs on behind the clock. */
internal fun coverDrop(padding: PaddingValues) = (padding.calculateTopPadding() - 30.dp).coerceAtLeast(0.dp)

/** The top of an album's page: its cover, [side] wide, melting into the page. [content] begins on the cover's lower edge. */
@Composable
internal fun MeltHeader(art: MeltArt?, drop: Dp, side: Dp, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalPalette.current
    val backdrop = LocalBackdrop.current
    val melt = remember { Melt() }
    val born = remember { SystemClock.uptimeMillis() }
    val shown = remember { Animatable(if (art == null) 0f else 1f) }
    LaunchedEffect(art != null) {
        if (art == null) return@LaunchedEffect
        if (SystemClock.uptimeMillis() - born < 150) shown.snapTo(1f) else shown.animateTo(1f, tween(280)) { backdrop?.touch() }        // only a cover that had to be waited for fades in
        backdrop?.touch()
    }
    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(drop + side * 1.42f).graphicsLayer { alpha = shown.value }) {
            val a = art ?: return@Canvas
            val w = side.toPx()
            val y = drop.toPx()
            with(melt) { scene(Cover(a, size.width / 2, y + w / 2, w / 2), null, c.background, (y + w * .92f)..(y + w * 1.12f)) }
        }
        Column(Modifier.padding(Gutter, drop + side * 1.04f, Gutter, 0.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

/** Keeps the clock readable once the list has moved past the cover. */
@Composable
internal fun CoverFade(padding: PaddingValues, side: Dp, list: LazyListState) {
    val titleAt = with(LocalDensity.current) { (coverDrop(padding) + side).toPx() }           // above the title there is only the cover, which may run behind the clock
    TopFade(padding.calculateTopPadding() - 14.dp) { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > titleAt }
}

@Composable
fun DetailPage(
    model: AppModel, music: Music, detail: Detail, current: Long?, list: LazyListState, padding: PaddingValues, width: Dp, side: Dp, editing: Boolean, onColors: (CoverColors) -> Unit, go: PageActions,
) {
    val cover = detail.album?.id ?: "${detail.title} ${detail.songs.firstOrNull()?.albumId} ${detail.songs.lastOrNull()?.albumId}"
    var art by remember(detail.key) { mutableStateOf<MeltArt?>(null) }
    val backdrop = LocalBackdrop.current
    LaunchedEffect(cover) { (if (detail.album != null) model.art(detail.album) else model.art(detail.list!!, detail.songs)).let { art = it; backdrop?.touch() } }
    // the small cover in the list already knows the page's colour, so the page doesn't start out in another one
    val first = remember(detail.key) { (if (detail.album != null) model.cachedThumb(detail.album) else model.cachedThumb(detail.list!!, detail.songs))?.let(CoverColors::of) }
    val colors = art?.colors ?: first
    LaunchedEffect(colors) { colors?.let(onColors) }
    val c = LocalPalette.current.tinted(colors)
    val drop = coverDrop(padding)
    val mover = remember(detail.key, editing) { Mover(list, detail.songs) }
    fun save() { detail.list?.let { l -> model.playlists.setEntries(l.id, mover.songs.map { it.entry() } + l.entries.filter { music.find(it) == null }) } }
    mover.AutoScroll()

    CompositionLocalProvider(LocalPalette provides c) { Box {
    LazyColumn(Modifier.fillMaxSize().background(c.background), list, PaddingValues(bottom = padding.calculateBottomPadding())) {
        item {
            MeltHeader(art, drop, side) {
                Label(detail.title, Type.title.copy(textAlign = TextAlign.Center), lines = 2)
                Label(detail.by, Type.artist)
                if (detail.year > 0) Label(detail.year.toString(), Type.small, color = c.ink.copy(alpha = .74f))
                if (detail.songs.isNotEmpty()) Row(Modifier.padding(top = 18.dp, bottom = 10.dp).widthIn(max = Wide).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    WideButton("Play", Icons.Play, Modifier.weight(1f), c.accent, c.background) { go.play(detail.songs, 0, false) }
                    WideButton("Shuffle", Icons.Shuffle, Modifier.weight(1f)) { go.play(detail.songs, detail.songs.indices.random(), true) }
                }
            }
        }
        if (detail.songs.isEmpty()) item {
            if (detail.list?.isFavorites == true) Empty("No favorites yet", "Tap the star in the player to keep a song here.") else Empty("No songs yet", "Open the menu at the top to add some.")
        }
        if (editing) items(mover.songs, { it.id }) { s ->
            val moving = mover.id == s.id
            Box(Modifier.zIndex(if (moving) 1f else 0f).then(if (moving) Modifier.graphicsLayer { translationY = mover.shift }.background(c.field) else Modifier.animateItem()).padding(horizontal = Gutter)) {
                Row(s.title, s.artist, leadWidth = 32.dp, lead = {
                    Box(Modifier.size(32.dp, 48.dp).press("Remove from playlist") { mover.songs.remove(s); save() }.semantics { contentDescription = "Remove ${s.title}" }, Alignment.Center) {
                        Box(Modifier.size(24.dp).clip(Shapes.round).background(Color(0xFFE5484D)), Alignment.Center) { Glyph(Icons.Minus, null, size = 16.dp, color = Color.White) }
                    }
                }, trail = {
                    Box(Modifier.size(48.dp).pointerInput(s.id) {
                        detectVerticalDragGestures(onDragStart = { mover.take(s.id) }, onDragEnd = { mover.drop(); save() }, onDragCancel = { mover.drop(); save() }) { change, dy -> change.consume(); mover.pull += dy; mover.drag(dy) }
                    }.semantics { contentDescription = "Drag to move ${s.title}" }, Alignment.Center) { Glyph(Icons.Grip, null, color = c.soft) }
                }) { }
            }
        } else itemsIndexed(detail.songs, { _, s -> s.id }) { i, s ->
            Box(Modifier.padding(horizontal = Gutter)) {
                if (detail.list != null) SongRow(model, s, music.album(s.albumId), s.id == current, { go.menu(s, it, detail.list) }, mark = true) { go.play(detail.songs, i, false) }
                else {
                    val dots = remember { Place() }
                    Row(
                        s.title, if (s.artist == detail.by) "" else s.artist, s.id == current, leadWidth = 26.dp, tall = false,
                        lead = { Label(if (s.track > 0) s.track.toString() else (i + 1).toString(), Type.small, color = c.soft) },
                        trail = { if (s.id == current) Glyph(Icons.Play, "Playing now", size = 16.dp); Dots(clock(s.durationMs), s.title, dots) { go.menu(s, it, null) } }, onHold = { go.menu(s, dots.rect, null) },
                    ) { go.play(detail.songs, i, false) }
                }
            }
        }
        if (detail.songs.isNotEmpty()) item { Label("${count(detail.songs.size, "song")}, ${count((detail.songs.sumOf { it.durationMs } / 60_000).toInt().coerceAtLeast(1), "minute")}", Type.small, Modifier.padding(Gutter, 14.dp), c.soft) }
    }
    CoverFade(padding, side, list)
    } }
}

/** Songs being put in a new order: the held one follows the finger and the others make room. */
private class Mover(private val list: LazyListState, start: List<Song>) {
    val songs = start.toMutableStateList()
    var id by mutableStateOf<Long?>(null)
    var shift by mutableFloatStateOf(0f)
    var pull = 0f                   // how far the finger itself has gone

    fun take(song: Long) { id = song; shift = 0f; pull = 0f }
    fun drop() { id = null; shift = 0f }

    fun drag(dy: Float) {
        shift += dy
        val me = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return
        val middle = me.offset + shift + me.size / 2f
        val over = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != id && it.key is Long && middle >= it.offset && middle < it.offset + it.size } ?: return
        val from = songs.indexOfFirst { it.id == id }
        val to = songs.indexOfFirst { it.id == over.key }
        if (from < 0 || to < 0) return
        // the list holds on to its topmost row, so moving that one would scroll everything along
        if (me.index == list.firstVisibleItemIndex || over.index == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        songs.add(to, songs.removeAt(from))
        shift += me.offset - if (to > from) over.offset + over.size - me.size else over.offset
    }

    @Composable
    fun AutoScroll() = LaunchedEffect(id) {
        var last = withFrameNanos { it }
        while (id != null) {
            val seconds = withFrameNanos { now -> ((now - last) / 1e9f).coerceAtMost(.05f).also { last = now } }
            val me = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val y = me.offset + shift + me.size / 2f
            val h = list.layoutInfo.viewportSize.height
            // the bars cover the bottom, so scrolling starts further from it. At most 0.6 screens a second
            val push = when { pull < 0 && y < h * .16f -> (y / h - .16f) / .16f; pull > 0 && y > h * .74f -> (y / h - .74f) / .2f; else -> 0f }
            val by = push.coerceIn(-1f, 1f) * .6f * h * seconds
            if (by != 0f) drag(list.scrollBy(by))
        }
    }
}

@Composable
private fun Empty(title: String, what: String) = Column(Modifier.padding(Gutter, 24.dp), Arrangement.spacedBy(4.dp)) {
    Label(title, Type.card)
    Label(what, Type.body, color = LocalPalette.current.soft, lines = 4)
}
