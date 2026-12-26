package app.bysmuth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.bysmuth.library.Song
import app.bysmuth.lyrics.Line
import app.bysmuth.lyrics.Lyrics
import app.bysmuth.player.MusicPlayer
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max

/** The lyrics, in the place of the cover. [live] is false while nobody can see them. */
@Composable
fun LyricsPane(player: MusicPlayer, desk: LyricsDesk, song: Song, playing: Boolean, live: Boolean) {
    DisposableEffect(desk) { onDispose { desk.browsing = false } }
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val tall = maxHeight
            val tap = desk.tapping
            AnimatedContent(
                Triple(desk.found?.takeIf { it.songId == song.id }, tap, desk.looking), Modifier.fillMaxSize(), label = "lyrics", contentKey = { (f, t, looking) -> "${f?.songId} ${f?.text.hashCode()} ${t != null} $looking" },
                transitionSpec = { fadeIn(tween(320, 120)) togetherWith fadeOut(tween(160)) },
            ) { (f, t, looking) ->
                val space = PaddingValues(top = tall * .24f, bottom = tall * .62f)
                val l = f?.lyrics
                when {
                    f == null -> Box(Modifier.fillMaxSize())
                    t != null -> Tapping(player, t, space, live)
                    l == null && looking -> Looking()
                    l == null -> Nothing(desk, song, f.asked)
                    l.timed -> Timed(l, space, playing, live && f.songId == song.id, desk.browsing, { desk.browsing = it }, { player.heardMs + desk.nudge }, { player.seekTo(max(0, it - desk.nudge)) }, if (f.online) ({ Box(Modifier.padding(top = 26.dp)) { Source() } }) else null)
                    else -> Plain(l, tall.value, { desk.browsing = it }) {
                        Label("These lines have no times. Tap along once, and they will follow the song.", Type.body, color = LocalPalette.current.ink.copy(alpha = .8f), lines = 4)
                        PaneButton("Time the lines") { desk.startTapping(song) }
                        if (f.online) Source()
                    }
                }
            }
        }
        if (desk.tapping != null) TapBar(desk) else if (desk.nudging) NudgeBar(desk.nudge, desk::moveBy) { desk.nudging = false }
    }
}

/**
 * Lines start to light up this many milliseconds before they are sung. Lighting up takes time and so does the screen;
 * started right on time, they look late.
 */
private const val LEAD = 140L

/** Lines dissolve before they reach the title or the top of the screen. */
private fun Modifier.soft() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(0f to Color.Transparent, .09f to Color.Black, .84f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}

/** Lines that follow the song. [heard] is the place in the song, [seek] jumps to a line and is null when that isn't allowed. [end] comes after the last line. */
@Composable
internal fun Timed(
    lyrics: Lyrics, space: PaddingValues, playing: Boolean, live: Boolean, browsing: Boolean, onBrowse: (Boolean) -> Unit,
    heard: () -> Long, seek: ((Long) -> Unit)?, end: (@Composable () -> Unit)? = null,
) {
    val list = rememberLazyListState(lyrics.at(heard() + LEAD).coerceAtLeast(0))
    var now by remember(lyrics) { mutableLongStateOf(heard()) }
    val at by remember(lyrics) { derivedStateOf { lyrics.at(now + LEAD) } }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val owner = LocalLifecycleOwner.current

    LaunchedEffect(lyrics, playing, live) {
        if (live) owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = heard()
                val i = lyrics.at(now + LEAD)
                val line = lyrics.lines.getOrNull(i)
                // every frame while words fill, otherwise just in time for the next line
                if (playing && line != null && now < line.end && line.words.isNotEmpty()) withFrameNanos { }
                else delay(((lyrics.lines.getOrNull(i + 1)?.at ?: Long.MAX_VALUE) - LEAD - now).coerceIn(4, 40))
            }
        }
    }
    LaunchedEffect(at, browsing, live) { if (live && !browsing) list.glideTo(max(at, 0)) }
    LaunchedEffect(dragged, list.isScrollInProgress, playing) {
        if (dragged) onBrowse(true)
        else if (browsing && !list.isScrollInProgress && playing) { delay(3000); onBrowse(false) }
    }

    LazyColumn(Modifier.fillMaxSize().soft(), list, space) {
        itemsIndexed(lyrics.lines) { i, line ->
            LineRow(line, i == at, browsing, { now }, seek?.let { jump -> { onBrowse(false); jump(line.at) } })
        }
        if (end != null) item { end() }
    }
}

/** The same spring that moves the covers. */
private suspend fun LazyListState.glideTo(i: Int) {
    val line = layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }
    if (line == null) animateScrollToItem(i) else if (line.offset != 0) animateScrollBy(line.offset.toFloat(), spring(.96f, 144f, .5f))
}

@Composable
private fun LineRow(line: Line, on: Boolean, browsing: Boolean, now: () -> Long, onClick: (() -> Unit)?) {
    val c = LocalPalette.current
    val bright = animateFloatAsState(if (on) 1f else 0f, tween(180), label = "line")
    val rest = animateFloatAsState(if (browsing) .78f else if (c.dark) .44f else .5f, tween(300), label = "rest")
    var text by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
    val shape = Modifier.graphicsLayer { val s = .95f + .05f * bright.value; scaleX = s; scaleY = s; transformOrigin = TransformOrigin(if (text?.getParagraphDirection(0) == ResolvedTextDirection.Rtl) 1f else 0f, .5f) }
    Column((if (onClick != null) Modifier.press("Jump to this line", .97f, onClick = onClick) else Modifier).fillMaxWidth().then(shape).padding(vertical = 10.dp).semantics { selected = on }) {
        if (line.text.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(28.dp).semantics { contentDescription = "Pause without singing" }.drawWithContent {
                val p = if (bright.value > 0) (now() - line.at).toFloat() / max(1, line.end - line.at) else 0f
                for (i in 0..2) drawCircle(c.ink, 5.dp.toPx(), Offset((6 + 19 * i).dp.toPx(), size.height / 2), alpha = rest.value * .7f + (1 - rest.value * .7f) * bright.value * (p * 3 - i).coerceIn(0f, 1f))
            })
            return@Column
        }
        BasicText(line.text, Modifier.fillMaxWidth().drawWithContent {
            val t = text ?: return@drawWithContent
            drawText(t, c.ink, alpha = rest.value)
            if (bright.value > 0) if (line.words.isEmpty()) drawText(t, c.ink, alpha = bright.value) else sing(t, line, now(), c.ink, bright.value)
        }, LocalTaste.current.sized(Type.lyric).copy(color = c.ink, textDirection = TextDirection.Content), onTextLayout = { text = it })
        if (line.more.isNotEmpty()) Label(line.more, Type.artist.copy(textDirection = TextDirection.Content), Modifier.fillMaxWidth().padding(top = 3.dp).graphicsLayer { alpha = rest.value + (.86f - rest.value) * bright.value }, lines = 6)
    }
}

/** Lights up the words that have been sung, and the current one as far as it has come. */
private fun DrawScope.sing(t: TextLayoutResult, line: Line, now: Long, ink: Color, alpha: Float) {
    val sung = Path()
    for (w in line.words) {
        if (now < w.at) continue
        // a word can continue on the next row
        val rows = (t.getLineForOffset(w.from)..t.getLineForOffset(w.to - 1)).map { r ->
            val a = t.getBoundingBox(max(w.from, t.getLineStart(r)))
            val b = t.getBoundingBox(minOf(w.to, t.getLineEnd(r)) - 1)
            Rect(minOf(a.left, b.left) - 1, t.getLineTop(r), maxOf(a.right, b.right) + 1, t.getLineBottom(r))
        }
        if (now >= w.end) { rows.forEach { sung.addRect(it) }; continue }
        var left = (now - w.at).toFloat() / (w.end - w.at) * rows.sumOf { it.width.toDouble() }.toFloat()
        val leftwards = t.getBidiRunDirection(w.from) == ResolvedTextDirection.Rtl
        for (box in rows) {
            if (left <= 0) break
            val soft = minOf(12.dp.toPx(), box.width / 2)
            val reach = -soft + (left / box.width).coerceAtMost(1f) * (box.width + 2 * soft)
            val x = if (leftwards) box.right - reach else box.left + reach
            val bright = Brush.horizontalGradient(0f to ink.copy(alpha = if (leftwards) 0f else alpha), 1f to ink.copy(alpha = if (leftwards) alpha else 0f), startX = x - soft, endX = x + soft)
            clipRect(box.left, box.top, box.right, box.bottom) { drawText(t, bright) }
            left -= box.width
        }
    }
    clipPath(sung) { drawText(t, ink, alpha = alpha) }
}

@Composable
internal fun Plain(lyrics: Lyrics, tall: Float, onBrowse: (Boolean) -> Unit, end: @Composable () -> Unit) {
    val c = LocalPalette.current
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged, list.isScrollInProgress) { onBrowse(dragged || list.isScrollInProgress) }
    LazyColumn(Modifier.fillMaxSize().soft(), list, PaddingValues(top = (tall * .09f).dp, bottom = (tall * .2f).dp)) {
        itemsIndexed(lyrics.lines) { _, line -> if (line.text.isEmpty()) Spacer(Modifier.height(22.dp)) else Label(line.text, LocalTaste.current.sized(Type.verse).copy(textDirection = TextDirection.Content), Modifier.fillMaxWidth().padding(vertical = 4.dp), c.ink.copy(alpha = .94f), 20) }
        item {
            Column(Modifier.padding(top = 34.dp), Arrangement.spacedBy(12.dp)) { end() }
        }
    }
}

@Composable
private fun Nothing(desk: LyricsDesk, song: Song, asked: Boolean) {
    val c = LocalPalette.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
        Label("No lyrics yet", Type.title)
        Label(
            when {
                desk.missed -> "This song's file has none, and the online database didn't answer. "
                asked -> "Neither this song's file nor LRCLIB, a free online database, has any. "
                desk.online != null -> "This song's file has none, and without an artist's name Bysmuth can't look it up online. "
                desk.canLook -> "This song's file has none, and looking online is switched off in Settings. "
                else -> "This song's file has none. "
            } + if (desk.folders.isEmpty()) "If you keep .lrc files, choose their folder once and Bysmuth finds the right one for every song." else "Your lyrics folder has no .lrc file with the same name.",
            Type.body, Modifier.padding(bottom = 8.dp), c.ink.copy(alpha = .8f), 8,
        )
        if (desk.missed) PaneButton("Try again") { desk.again(song) }
        if (desk.folders.isEmpty()) PaneButton("Choose folder") { desk.pickFolder() }
        PaneButton("Open a lyrics file") { desk.openFile(song) }
        PaneButton("Write or paste") { desk.write(song) }
    }
}

/** The line to tap for is lit; the ones before it are done. */
@Composable
private fun Tapping(player: MusicPlayer, t: TapAlong, space: PaddingValues, live: Boolean) {
    LaunchedEffect(live) { while (live) { player.heardMs; delay(40) } }                  // keeps the clock warm, so a tap gets the right time
    val list = rememberLazyListState()
    val at = t.times.size
    LaunchedEffect(at) { list.glideTo(at.coerceAtMost(t.lines.lastIndex)) }
    LazyColumn(Modifier.fillMaxSize().soft(), list, space) { itemsIndexed(t.lines) { i, s -> LineRow(remember(s) { Line(0, 0, s) }, i == at, false, { 0 }, null) } }
}

@Composable
private fun TapBar(desk: LyricsDesk) {
    val c = LocalPalette.current
    Column(Modifier.padding(top = 6.dp, bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
        WideButton("Tap when the lit line starts", null, Modifier.fillMaxWidth(), c.ink, c.background, 64.dp) { desk.tap() }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            PaneButton("Stop", Modifier.weight(1f)) { desk.stop() }
            PaneButton("Go back a line", Modifier.weight(1f)) { desk.untap() }
        }
    }
}

@Composable
internal fun NudgeBar(n: Long, onMove: (Long) -> Unit, onDone: () -> Unit) {
    val c = LocalPalette.current
    Column(Modifier.padding(top = 6.dp, bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
        val by = "%.1f s".format(abs(n) / 1000f)
        Label(if (n == 0L) "Lines come at their usual time" else if (n > 0) "Lines come $by earlier" else "Lines come $by later", Type.artist.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, c.ink.copy(alpha = .86f))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            PaneButton("Earlier", Modifier.weight(1f)) { onMove(100) }
            PaneButton("Later", Modifier.weight(1f)) { onMove(-100) }
            WideButton("Done", null, Modifier.weight(1f), c.ink, c.background, onClick = onDone)
        }
    }
}

/** Quiet buttons that sit straight on the blurred cover. */
@Composable
internal fun PaneButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalPalette.current
    WideButton(text, null, modifier.then(Modifier.fillMaxWidth()), if (c.dark) Color.White.copy(alpha = .16f) else c.ink.copy(alpha = .09f), c.ink, onClick = onClick)
}

@Composable
internal fun Source(before: String = "") = Label(before + "Lyrics from LRCLIB", Type.body, color = LocalPalette.current.ink.copy(alpha = .72f), lines = 3)

/** Says nothing at first, because mostly the lyrics are there before anyone could read it. */
@Composable
internal fun Looking() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(900); slow = true }
    if (slow) Message("Looking for lyrics", "")
}

@Composable
internal fun Message(title: String, text: String, more: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
        Label(title, Type.title)
        if (text.isNotEmpty()) Label(text, Type.body, Modifier.padding(bottom = 8.dp), LocalPalette.current.ink.copy(alpha = .8f), 5)
        more()
    }
}
