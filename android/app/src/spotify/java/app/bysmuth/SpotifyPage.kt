package app.bysmuth

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bysmuth.spotify.Artist
import app.bysmuth.spotify.Found
import app.bysmuth.spotify.Remote
import app.bysmuth.spotify.Shelf
import app.bysmuth.spotify.Track
import app.bysmuth.spotify.Trouble
import kotlinx.coroutines.delay

private const val COLLECTION = "spotify:collection"
internal val Liked = Shelf(COLLECTION, "Liked Songs", "", null, Shelf.Kind.Liked)
/** Spotify allows at most twenty things in a row, followed by a way into its own app. */
private const val MOST = 20

/** In lists, Spotify's covers are shown whole and unaltered, with the corners its guidelines ask for. */
@Composable
internal fun Picture(spotify: Spotify, address: String?, modifier: Modifier) {
    val c = LocalPalette.current
    val backdrop = LocalBackdrop.current
    val shape = RoundedCornerShape(if (LocalConfiguration.current.smallestScreenWidthDp >= 600) 8.dp else 4.dp)
    val picture by key(address) { produceState(address?.let(spotify::cached)) { if (value == null && address != null) { value = spotify.picture(address); backdrop?.touch() } } }
    Box(modifier.clip(shape).background(c.field)) { picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
}

/** Says where the music comes from. Spotify's own drawing, in plain black or white and never smaller than 21 dp. */
@Composable
internal fun SpotifyMark(size: Dp) = Glyph(spotifyGlyph(), "Spotify", size = size, color = if (LocalPalette.current.dark) Color.White else Color.Black)

@Composable
fun spotifyGlyph() = ImageVector.vectorResource(app.bysmuth.spotify.R.drawable.spotify_icon)

@Composable
fun SpotifyPage(spotify: Spotify, list: LazyListState, padding: PaddingValues, side: Dp) {
    val c = LocalPalette.current.let { it.copy(accent = it.ink) }                      // no colours from the listener's own covers here
    val context = LocalContext.current
    val now by spotify.remote.now.collectAsStateWithLifecycle()
    LaunchedEffect(spotify) { spotify.playlists.fresh(); spotify.albums.fresh() }
    LaunchedEffect(spotify) { spotify.remote.refused.collect { toast(context, if (it == "queue") "Spotify didn't add it to the queue" else "Spotify can't do that right now") } }
    val places = rememberSaveableStateHolder()                                        // so that going back finds every row of covers where it was
    CompositionLocalProvider(LocalPalette provides c) { Box(Modifier.fillMaxSize()) {
        AnimatedContent(spotify.inside, transitionSpec = { slideOver((targetState?.depth ?: 0) > (initialState?.depth ?: 0)) }, contentKey = { it?.key }, label = "spotify") { inside ->
            val look = c.tinted(inside?.colors)
            CompositionLocalProvider(LocalPalette provides look) { Box(Modifier.fillMaxSize().background(look.background)) {
                places.SaveableStateProvider(inside?.key ?: "front") { when {
                    inside?.works != null -> ArtistPage(spotify, inside, inside.works, now?.track?.uri, padding, side)
                    inside?.shelf != null -> ShelfPage(spotify, inside, now?.track?.uri, padding, side)
                    inside != null -> AllPage(spotify, inside, padding)
                    else -> FrontPage(spotify, now?.track?.uri, list, padding)
                } }
                if (inside == null) TopFade(padding.calculateTopPadding() - 14.dp)
                else if (inside.pictured) CoverFade(padding, side, inside.list)
                else Box(Modifier.fillMaxWidth().height(padding.calculateTopPadding() + 52.dp).drawBehind { drawRect(Brush.verticalGradient(0f to c.background, .84f to c.background, 1f to c.background.copy(alpha = 0f))) })
                // covers may not be bent or covered, so they end before the glass bars instead of passing behind them
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(padding.calculateBottomPadding() + 14.dp).drawBehind { drawRect(Brush.verticalGradient(0f to look.background.copy(alpha = 0f), .06f to look.background, 1f to look.background)) })
            } }
        }
    } }
}

@Composable
private fun FrontPage(spotify: Spotify, current: String?, list: LazyListState, padding: PaddingValues) {
    val context = LocalContext.current
    val query = spotify.query
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, tries) {
        val words = query.trim()
        if (words.isEmpty()) { spotify.answer = "" to null; return@LaunchedEffect }
        if (spotify.answer.let { it.first == words && it.second is Found }) return@LaunchedEffect        // back from one of the results
        delay(350)                                                                   // not for every letter: Spotify limits how often it may be asked
        spotify.search(words)
    }
    LaunchedEffect(spotify) { spotify.finds.once() }
    LazyColumn(Modifier.fillMaxSize().imePadding(), list, padding) {
        item {
            Row(Modifier.padding(horizontal = Gutter, vertical = 5.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Image(painterResource(app.bysmuth.spotify.R.drawable.spotify_logo), "Spotify", Modifier.height(38.dp), colorFilter = ColorFilter.tint(if (LocalPalette.current.dark) Color.White else Color.Black))
                TextLink("Open Spotify") { spotify.show(context) }
            }
        }
        item { Connection(spotify) }
        item { Box(Modifier.padding(Gutter, 4.dp, Gutter, 16.dp)) { Field(query, "Search Spotify", Icons.Search) { spotify.query = it } } }
        val (words, found) = spotify.answer
        if (query.isNotBlank()) when {
            found is Found && found.tracks.isEmpty() && found.albums.isEmpty() && found.playlists.isEmpty() && found.artists.isEmpty() -> item { Note("Nothing matches “$words”", "Check the spelling, or try fewer words.") }
            found is Found -> {
                // an artist who was asked for by name comes first, the others after the songs
                val named = found.artists.take(1).filter { it.title.startsWith(words, ignoreCase = true) }
                items(named, { "n" + it.uri }) { ShelfRow(spotify, it) }
                items(found.tracks, { "t" + it.uri }) { t -> TrackRow(spotify, t, t.uri == current, true) { spotify.play(t.uri) } }
                items(found.artists.take(3) - named.toSet(), { "r" + it.uri }) { ShelfRow(spotify, it) }
                items(found.albums, { "a" + it.uri }) { ShelfRow(spotify, it) }
                items(found.playlists, { "p" + it.uri }) { ShelfRow(spotify, it) }
                item { MoreLink("More results in Spotify") { spotify.show(context, "spotify:search:" + android.net.Uri.encode(words)) } }
            }
            found is Trouble.Kind -> item { TroubleNote(found) { tries++ } }
        } else {
            item { ShelfRow(spotify, Liked) }
            discover(spotify)
            reel(spotify, "Your playlists", spotify.playlists, "$COLLECTION:playlists", { spotify.openAll(Shelf.Kind.Playlist) }) { it.by }
            reel(spotify, "Your albums", spotify.albums, "$COLLECTION:albums", { spotify.openAll(Shelf.Kind.Album) }) { it.by }
        }
    }
}

/** Songs that go with some of the liked ones, but aren't among them. */
private fun LazyListScope.discover(spotify: Spotify) {
    val finds = spotify.finds
    item("discover") {
        Column(Modifier.padding(Gutter, 22.dp, Gutter, 12.dp)) {
            Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Discover songs", Type.section, Modifier.weight(1f))
                if (finds.total > 0 && !finds.busy) TextLink("New songs") { finds.fresh(true) }
            }
            val from = spotify.because.joinToString(", ") { it.title }
            if (finds.busy) Label("Looking for songs that go with ones you like", Type.small, Modifier.heightIn(min = 38.dp), LocalPalette.current.soft)
            else if (finds.total > 0) Label("Because you like $from", Type.small, Modifier.heightIn(min = 38.dp), LocalPalette.current.soft, lines = 2)
        }
    }
    item("discover row") {
        val context = LocalContext.current
        val overlay = LocalOverlay.current
        val list = rememberLazyListState()
        var newest by rememberSaveable { mutableStateOf("") }
        LaunchedEffect(finds.items.firstOrNull()) { finds.items.firstOrNull()?.uri?.let { if (it != newest) { newest = it; list.scrollToItem(0) } } }
        if (finds.items.isEmpty() && !finds.busy) {
            if (finds.trouble != null) TroubleNote(finds.trouble!!, "songs") { finds.fresh(true) }
            else if (finds.total == 0) Note("Nothing to suggest yet", "Bysmuth looks for songs that go with your Liked Songs in Spotify.")
        } else LazyRow(Modifier.height(212.dp).graphicsLayer { alpha = if (finds.busy) .45f else 1f }, list, PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (finds.items.isEmpty()) items(3) { Box(Modifier.size(150.dp).clip(RoundedCornerShape(4.dp)).background(LocalPalette.current.field)) }
            items(finds.items, { it.uri }) { t ->
                val place = remember { Place() }
                Column(Modifier.width(150.dp).place(place).press(shrink = .97f, onHold = { overlay.menu = Menu(choices(spotify, context, overlay, t, place.rect), place.rect) }) { spotify.playFrom(finds.items, t) }) {
                    Picture(spotify, t.picture, Modifier.fillMaxWidth().aspectRatio(1f))
                    Label(t.title, Type.row, Modifier.padding(top = 8.dp))
                    Label(t.by, Type.small, color = LocalPalette.current.soft)
                }
            }
        }
    }
}

/** A row of covers to swipe through. [more] is where Spotify's own app shows all of them. */
private fun LazyListScope.reel(spotify: Spotify, title: String, rows: Rows<Shelf>, more: String, all: (() -> Unit)? = null, detail: (Shelf) -> String) {
    val own = all != null
    if (!own && rows.total == 0) return                                             // an artist without albums needs no empty heading
    item(title) {
        Row(Modifier.padding(Gutter, 22.dp, Gutter, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(title, Type.section, Modifier.weight(1f))
            if (all != null && rows.total > MOST) TextLink("Show all ${rows.total}", onClick = all)
        }
    }
    item("$title row") {
        val trouble = rows.trouble
        val context = LocalContext.current
        if (rows.items.isEmpty() && trouble != null) TroubleNote(trouble) { rows.fresh(true) }
        else if (rows.total == 0) Note(if (rows === spotify.albums) "No saved albums" else "No playlists", "What you save in Spotify shows up here.")
        else LazyRow(Modifier.height(212.dp), contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(rows.items.take(MOST), { i, s -> "$i ${s.uri}" }) { i, s ->
                if (i > rows.items.size - 4 && rows.items.size < MOST) LaunchedEffect(rows.items.size) { rows.more() }
                Column(Modifier.width(150.dp).press(shrink = .97f) { spotify.open(s) }) {
                    Picture(spotify, s.picture, Modifier.fillMaxWidth().aspectRatio(1f))
                    Label(s.title, Type.row, Modifier.padding(top = 8.dp))
                    detail(s).let { if (it.isNotEmpty()) Label(it, Type.small, color = LocalPalette.current.soft) }
                }
            }
            if (rows.items.isNotEmpty() && (own || rows.total > MOST)) item("more") {
                Box(Modifier.size(150.dp).press(shrink = .97f) { spotify.show(context, more) }, Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) { SpotifyMark(40.dp); Label("Open Spotify", Type.button, color = LocalPalette.current.accent) }
                }
            }
        }
    }
}

/** Every playlist or saved album, as plain rows. */
@Composable
private fun AllPage(spotify: Spotify, inside: Inside, padding: PaddingValues) {
    val rows = if (inside.all == Shelf.Kind.Album) spotify.albums else spotify.playlists
    LazyColumn(Modifier.fillMaxSize(), inside.list, padding) {
        item { Label(if (inside.all == Shelf.Kind.Album) "Your albums" else "Your playlists", Type.page, Modifier.padding(Gutter, 48.dp, Gutter, 14.dp)) }
        itemsIndexed(rows.items, { i, s -> "$i ${s.uri}" }) { i, s ->
            if (i > rows.items.size - 10) LaunchedEffect(rows.items.size) { rows.more() }
            ShelfRow(spotify, s)
        }
        rows.trouble?.let { item { TroubleNote(it) { rows.more() } } }
    }
}

/**
 * One album, playlist or mix, with the same melting cover as the listener's own albums. Like the player's, that goes against
 * Spotify's guidelines, and stays in private builds (see PLAN.md).
 */
@Composable
private fun ShelfPage(spotify: Spotify, inside: Inside, current: String?, padding: PaddingValues, side: Dp) {
    LaunchedEffect(inside) { inside.cover?.let { if (inside.art == null) inside.art = spotify.meltPicture(it) } }
    val overlay = LocalOverlay.current
    val context = LocalContext.current
    val shelf = inside.shelf!!
    val tracks = inside.tracks!!
    val mix = shelf.kind == Shelf.Kind.Mix
    LazyColumn(Modifier.fillMaxSize(), inside.list, PaddingValues(top = if (inside.pictured) 0.dp else padding.calculateTopPadding() + 48.dp, bottom = padding.calculateBottomPadding())) {
        item {
            Head(inside, padding, side) {
                Label(shelf.title, Type.title.copy(textAlign = TextAlign.Center), lines = 2)
                val names = remember { Place() }
                if (shelf.artists.isNotEmpty()) Row(Modifier.place(names).press("Show artist", shrink = .97f) { overlay.pick(shelf.artists, names.rect, spotify::open) }.padding(10.dp, 4.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                    Label(shelf.by, Type.artist, Modifier.weight(1f, fill = false)); Glyph(Icons.Chevron, null, size = 16.dp, color = LocalPalette.current.soft)
                } else if (shelf.by.isNotEmpty()) Label(shelf.by, Type.artist)
                if (mix && tracks.items.isEmpty()) { if (tracks.busy) Label("Looking for songs", Type.artist, Modifier.padding(top = 10.dp), LocalPalette.current.soft) }
                else PlayButtons({ if (mix) spotify.playFrom(tracks.items, tracks.items.first()) else spotify.play(shelf.uri, if (shelf.kind == Shelf.Kind.Liked) -1 else 0) }) {     // from the top, where Spotify itself would go on from last time
                    if (mix) tracks.items.shuffled().let { spotify.playFrom(it, it.first()) } else spotify.shuffle(shelf, tracks.total)
                }
                if (shelf.kind == Shelf.Kind.Album || shelf.kind == Shelf.Kind.Playlist) InSpotify(spotify, shelf.uri)
            }
        }
        itemsIndexed(tracks.items, { i, t -> "$i ${t.uri}" }) { i, t ->
            if (i > tracks.items.size - 15) LaunchedEffect(tracks.items.size) { tracks.more() }
            TrackRow(spotify, t, t.uri == current, shelf.kind != Shelf.Kind.Album, if (shelf.kind != Shelf.Kind.Album || t.by != shelf.by) t.by else "") {       // in an album, only guests are worth a second line
                if (mix || shelf.kind == Shelf.Kind.Liked) spotify.playFrom(tracks.items, t) else spotify.play(shelf.uri, t.place)
            }
        }
        val trouble = tracks.trouble
        if (trouble != null) item { TroubleNote(trouble, if (mix) "songs" else null) { if (mix) tracks.fresh(true) else tracks.more() } }
        else if (tracks.total == 0 && mix) item { Note("No songs found", "Too few people have played this one with others yet.") }
        else if (tracks.total == 0) item { Note("Nothing in here yet", "Add songs in Spotify and they'll show up here.") }
    }
}

/** One artist: their photo, songs, albums, and others whom the same people play. */
@Composable
private fun ArtistPage(spotify: Spotify, inside: Inside, works: Works, current: String?, padding: PaddingValues, side: Dp) {
    val shelf = inside.shelf!!
    val songs = inside.tracks!!
    LaunchedEffect(inside, inside.known) { if (inside.known && inside.art == null) inside.art = spotify.meltPicture(inside.cover) }
    LazyColumn(Modifier.fillMaxSize(), inside.list, PaddingValues(bottom = padding.calculateBottomPadding())) {
        item("head") {
            Head(inside, padding, side) {
                Label(shelf.title, Type.page.copy(textAlign = TextAlign.Center), lines = 2)
                PlayButtons({ spotify.play(shelf.uri) }) { spotify.shuffle(shelf, -1) }
                InSpotify(spotify, shelf.uri)
            }
        }
        if (songs.total != 0) item("songs") { Label("Songs", Type.section, Modifier.padding(Gutter, 14.dp, Gutter, 4.dp)) }
        val some = if (inside.every) songs.items.toList() else songs.items.take(5)
        items(some, { "s" + it.uri }) { t -> TrackRow(spotify, t, t.uri == current, true, t.album) { spotify.playFrom(songs.items, t) } }
        songs.trouble?.let { item("trouble") { TroubleNote(it) { songs.fresh(true) } } }
        if (!inside.every && songs.items.size > 5) item("every") { MoreLink("Show more songs") { inside.every = true } }
        reel(spotify, "Albums", works.albums, shelf.uri) { it.year }
        reel(spotify, "Singles and EPs", works.singles, shelf.uri) { it.year }
        if (works.alike.total != 0 && works.alike.trouble == null) item("alike") {
            val ready = songs.total > 0
            LaunchedEffect(ready) { if (ready) works.alike.once() }                       // only once someone scrolls this far, since it takes a dozen questions
            if (works.alike.items.isEmpty()) Label(if (works.alike.busy) "Looking for similar artists" else "", Type.small, Modifier.padding(Gutter, 22.dp), LocalPalette.current.soft)
        }
        if (works.alike.items.isNotEmpty()) reel(spotify, "Similar artists", works.alike, shelf.uri) { "" }
    }
}

/** The top of a page: its picture melting into the page if there is one, and [about] below it. */
@Composable
private fun Head(inside: Inside, padding: PaddingValues, side: Dp, about: @Composable ColumnScope.() -> Unit) {
    if (inside.pictured) MeltHeader(inside.art, coverDrop(padding), side, about)
    else Column(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalAlignment = Alignment.CenterHorizontally, content = about)
}

@Composable
private fun PlayButtons(play: () -> Unit, shuffle: () -> Unit) = Row(Modifier.padding(top = 18.dp, bottom = 10.dp).widthIn(max = Wide).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
    WideButton("Play", Icons.Play, Modifier.weight(1f), LocalPalette.current.accent, LocalPalette.current.background, onClick = play)
    WideButton("Shuffle", Icons.Shuffle, Modifier.weight(1f), onClick = shuffle)
}

@Composable
private fun InSpotify(spotify: Spotify, uri: String) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { SpotifyMark(24.dp); TextLink("Open in Spotify") { spotify.show(context, uri) } }
}

/** Opens the one artist there is, or asks which of several. */
internal fun Overlay.pick(artists: List<Artist>, from: Rect, open: (Artist) -> Unit) {
    if (artists.size == 1) open(artists[0]) else menu = Menu(artists.take(8).map { a -> Choice(Icons.Person, a.name) { open(a) } }, from)
}

/** What can be done with a song of Spotify's. */
private fun choices(spotify: Spotify, context: Context, overlay: Overlay, t: Track, from: Rect): List<Choice> = listOfNotNull(
    Choice(Icons.Queue, "Add to Spotify queue") { spotify.remote.queue(t.uri) { toast(context, "Added to Spotify's queue") } },
    if (t.uri.startsWith("spotify:track:")) Choice(Icons.Compass, "Songs like this") { spotify.openLike(t) } else null,
    if (t.artists.isNotEmpty()) Choice(Icons.Person, "Go to artist") { overlay.pick(t.artists, from, spotify::open) } else null,
    Choice(Icons.Chevron, "Open in Spotify") { spotify.show(context, t.uri) },
)

@Composable
private fun ShelfRow(spotify: Spotify, s: Shelf) = Box(Modifier.padding(horizontal = Gutter)) {
    val what = when (s.kind) { Shelf.Kind.Album -> "Album, ${s.by}"; Shelf.Kind.Playlist -> if (s.by.isEmpty()) "Playlist" else "Playlist, ${s.by}"; Shelf.Kind.Liked -> "Saved in Spotify"; Shelf.Kind.Artist -> "Artist"; Shelf.Kind.Mix -> "" }
    Row(s.title, what, lead = {
        if (s.kind == Shelf.Kind.Liked) Box(Modifier.size(56.dp).clip(RoundedCornerShape(4.dp)).background(LocalPalette.current.field), Alignment.Center) { Glyph(Icons.Check, null, color = LocalPalette.current.soft) }
        else Picture(spotify, s.picture, Modifier.size(56.dp))
    }, trail = { Glyph(Icons.Chevron, null, size = 20.dp, color = LocalPalette.current.soft) }) { spotify.open(s) }
}

@Composable
private fun TrackRow(spotify: Spotify, t: Track, current: Boolean, picture: Boolean, detail: String = t.by, onClick: () -> Unit) = Box(Modifier.padding(horizontal = Gutter)) {
    val c = LocalPalette.current
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val dots = remember { Place() }
    fun menu(from: Rect) { overlay.menu = Menu(choices(spotify, context, overlay, t, from), from) }
    if (!t.playable) Row(t.title, "Not available", detailColor = c.soft, leadWidth = if (picture) 56.dp else 26.dp, tall = picture, lead = { if (picture) Box(Modifier.size(56.dp)) }) { }
    else Row(
        t.title, detail, current,
        leadWidth = if (picture) 56.dp else 26.dp, tall = picture,
        lead = { if (picture) Picture(spotify, t.picture, Modifier.size(56.dp)) else Label("${t.place + 1}", Type.small, color = c.soft) },
        trail = { if (current) Glyph(Icons.Play, "Playing now", size = 16.dp); Dots(clock(t.durationMs), t.title, dots, ::menu) }, onHold = { menu(dots.rect) }, onClick = onClick,
    )
}

/** Shown only when the Spotify app can't be reached: what is wrong, and the way out. */
@Composable
private fun Connection(spotify: Spotify) {
    val context = LocalContext.current
    val why by spotify.remote.why.collectAsStateWithLifecycle()
    val (title, text, button) = when (why ?: return) {
        Remote.Why.NoApp -> Triple("The Spotify app isn't installed", "Bysmuth plays Spotify's music through its app. Install it and sign in, then come back.", "Get Spotify free")
        Remote.Why.LoggedOut -> Triple("Nobody is signed in to Spotify", "Sign in to the Spotify app, then come back.", "Open Spotify")
        Remote.Why.NotAllowed -> Triple("Spotify needs your permission again", "Bysmuth may no longer control the Spotify app.", "Connect again")
        Remote.Why.Rejected -> Triple("Spotify doesn't recognise this version of Bysmuth", "Check the package name and the fingerprint at developer.spotify.com.", "Try again")
        Remote.Why.OfflineMode -> Triple("Spotify is in offline mode", "Switch offline mode off in Spotify's settings, then come back.", "Open Spotify")
        Remote.Why.TooOld -> Triple("The Spotify app is too old", "Update it, then come back.", "Open Google Play")
        Remote.Why.NoAnswer -> Triple("The Spotify app doesn't answer", "Open it once, then come back to Bysmuth.", "Open Spotify")
        Remote.Why.Lost -> Triple("The connection to Spotify broke off", "Spotify may have been closed.", "Try again")
    }
    Column(Modifier.padding(Gutter, 4.dp, Gutter, 16.dp).fillMaxWidth().clip(Shapes.cover).background(LocalPalette.current.field).padding(18.dp), Arrangement.spacedBy(4.dp)) {
        Label(title, Type.card, lines = 2)
        Label(text, Type.body, color = LocalPalette.current.soft, lines = 4)
        TextLink(button, Modifier.padding(top = 4.dp)) {
            when (why) {
                Remote.Why.NoApp, Remote.Why.TooOld -> spotify.install(context)
                Remote.Why.NotAllowed -> spotify.signIn(context)
                Remote.Why.Rejected, Remote.Why.Lost -> spotify.remote.join()
                else -> spotify.show(context)
            }
        }
    }
}

@Composable
private fun TroubleNote(kind: Trouble.Kind, looking: String? = null, again: () -> Unit) {
    val (title, text) = if (looking != null && kind != Trouble.Kind.Offline) "Couldn't look for $looking" to "The service that knows what goes together didn't answer. Try again in a moment." else when (kind) {
        Trouble.Kind.Offline -> "No internet connection" to "Your own music still plays. Spotify's lists need the internet."
        Trouble.Kind.Busy -> "Spotify is busy" to "It limits how often an app may ask. Wait a moment, then try again."
        Trouble.Kind.Refused -> "Spotify doesn't share this" to "You can still open it in the Spotify app."
        Trouble.Kind.Missing -> "This isn't available" to "It may have been removed, or Spotify keeps it to its own app."
        else -> "Spotify didn't answer properly" to "Try again in a moment."
    }
    Column { Note(title, text); if (looking != null || kind != Trouble.Kind.Refused && kind != Trouble.Kind.Missing) TextLink("Try again", Modifier.padding(horizontal = Gutter), again) }
}

@Composable
private fun Note(title: String, what: String) = Column(Modifier.padding(Gutter, 18.dp), Arrangement.spacedBy(4.dp)) {
    Label(title, Type.card, lines = 2)
    Label(what, Type.body, color = LocalPalette.current.soft, lines = 4)
}

@Composable
private fun MoreLink(text: String, onClick: () -> Unit) = TextLink(text, Modifier.padding(Gutter, 10.dp), onClick)

@Composable
internal fun TextLink(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.press(shrink = .95f, onClick = onClick).height(44.dp), Alignment.CenterStart) { Label(text, Type.button, color = LocalPalette.current.accent) }

internal fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

fun LazyListScope.spotifySettings(spotify: Spotify, linked: Boolean) {
    if (!spotify.offered) return
    item {
        Row(Modifier.padding(Gutter, 28.dp, Gutter, 6.dp).semantics { contentDescription = "Spotify" }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { SpotifyMark(26.dp); Label("Spotify", Type.section) }
    }
    item {
        Label(
            if (linked) "Connected. The Spotify app plays the music and Bysmuth controls it. Your playlists and searches are only read while you look at them, and nothing from Spotify is stored. To suggest songs and similar artists, Bysmuth asks ListenBrainz, a free database, which gets titles and names of artists."
            else "Control the Spotify app from Bysmuth, and browse your playlists and saved music. This needs the Spotify app and Spotify Premium. You sign in on Spotify's own page. Bysmuth never sees your password.",
            Type.body, Modifier.padding(horizontal = Gutter), LocalPalette.current.soft, 12,
        )
    }
    if (spotify.problem != null) item { Label(spotify.problem.orEmpty(), Type.body, Modifier.padding(Gutter, 10.dp, Gutter, 0.dp), lines = 4) }
    item {
        val context = LocalContext.current
        WideButton(if (linked) "Disconnect Spotify" else "Connect Spotify", null, Modifier.padding(Gutter, 14.dp, Gutter, 4.dp).widthIn(max = Wide).fillMaxWidth()) { if (linked) spotify.disconnect() else spotify.signIn(context) }
    }
    if (linked) item {
        val context = LocalContext.current
        Column(Modifier.padding(horizontal = Gutter)) {
            Label("Disconnecting removes your key from this device at once. To withdraw the permission at Spotify too, remove Bysmuth from your list of apps there.", Type.small, Modifier.padding(top = 8.dp), LocalPalette.current.soft, 5)
            TextLink("Apps in your Spotify account") { spotify.page(context, "https://www.spotify.com/account/apps/") }
        }
    }
}
