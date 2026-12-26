package app.bysmuth

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import app.bysmuth.glass.Backdrop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Builds for the store contain nothing of Spotify and don't use the internet. The real part is in src/spotify. */
@Suppress("UNUSED_PARAMETER")
class Spotify(app: Application, scope: CoroutineScope) {
    val offered get() = false
    val linked: StateFlow<Boolean> = MutableStateFlow(false)
    val inFront get() = false
    val deep get() = false
    val hasBack get() = false
    val browsing get() = false
    var takeOver: () -> Unit = {}
    var mine: () -> Boolean = { false }
    fun start() {}
    fun stop() {}
    fun mineStarted() {}
    fun back() {}
    fun toFront() {}
    fun at() = 0
    val colors: app.bysmuth.glass.CoverColors? get() = null
    fun backInPlayer() = false
}

@Composable fun spotifyGlyph() = Icons.Home
@Composable fun SpotifyPage(spotify: Spotify, list: LazyListState, padding: PaddingValues, side: Dp) {}
@Composable fun SpotifyBar(spotify: Spotify, stage: Stage, backdrop: Backdrop, watch: () -> Any?, modifier: Modifier) {}
@Composable fun SpotifyPlaying(spotify: Spotify, stage: Stage, barSide: Dp, barTop: Float, cd: Choice, onPage: () -> Unit) {}
fun LazyListScope.spotifySettings(spotify: Spotify, linked: Boolean) {}
