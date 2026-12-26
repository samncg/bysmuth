package app.bysmuth.player

import android.app.PendingIntent
import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.bysmuth.library.Album
import app.bysmuth.library.MusicLibrary
import app.bysmuth.library.Song
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val AddSongs = SessionCommand("app.bysmuth.ADD_SONGS", Bundle.EMPTY)

internal fun Song.mediaItem() = MediaItem.Builder().setMediaId(id.toString()).setUri(uri).setMediaMetadata(
    MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).setAlbumArtist(albumArtist)
        .setArtworkUri(Album.coverUriOf(albumId)).setIsPlayable(true).setIsBrowsable(false).build(),
).build()

/** Owns the player, so music carries on without the screen. Media3 adds the notification and lock screen controls. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val scope = MainScope()
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val store by lazy { QueueStore(this) }
    private val covers = CoverLoader(this)
    private lateinit var restoring: Job

    override fun onCreate() {
        super.onCreate()
        // Without float output, 24-bit files would be cut down to 16 bits on their way out.
        val equalizer = Equalizer.of(this)
        val output = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink? =
                super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams)?.let { sink -> ToneSink(sink) { equalizer.tone.value } }
        }
        player = ExoPlayer.Builder(this, output.setEnableAudioFloatOutput(true))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)                   // pause when headphones are pulled out
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        session = MediaSession.Builder(this, player).setCallback(Requests()).setBitmapLoader(CacheBitmapLoader(covers)).apply { open?.let(::setSessionActivity) }.build()
        restoring = scope.launch { restore() }
        inside = player
    }

    internal companion object {
        /** The player itself, for the screen in the same process: a controller only hears its position every few seconds. Main thread only. */
        var inside: ExoPlayer? = null
            private set
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        inside = null
        savePlace()
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        covers.close()
        super.onDestroy()
    }

    // ---- the queue outlives the app

    private suspend fun restore() {
        val (saved, items) = withContext(Dispatchers.IO) {
            val q = store.load() ?: return@withContext null to emptyList()
            val music = MusicLibrary(this@PlaybackService).read()
            q to q.songs.map { music.song(it)?.mediaItem() }
        }
        if (saved != null && player.mediaItemCount == 0 && items.any { it != null }) {
            val kept = items.indices.filter { items[it] != null }                 // files may have been deleted since
            val moved = kept.withIndex().associate { (new, old) -> old to new }
            val at = moved[store.index]
            player.shuffleModeEnabled = saved.shuffle
            player.repeatMode = saved.repeat
            player.setMediaItems(items.filterNotNull(), at ?: 0, if (at == null) 0 else store.positionMs)
            player.setShuffleOrder(DefaultShuffleOrder(saved.order.toList().mapNotNull(moved::get).toIntArray(), 0))
            player.prepare()
        }
        player.addListener(Keeper())
    }

    private fun savePlace() { if (player.mediaItemCount > 0) store.savePlace(player.currentMediaItemIndex, player.currentPosition) }

    private inner class Keeper : Player.Listener {
        private var ticking: Job? = null

        override fun onEvents(p: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED) && p.mediaItemCount > 0) {
                val q = SavedQueue(LongArray(p.mediaItemCount) { p.getMediaItemAt(it).mediaId.toLongOrNull() ?: -1 }, order(), p.shuffleModeEnabled, p.repeatMode)
                scope.launch(writer) { store.save(q) }
            }
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED)) savePlace()
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                ticking?.cancel()
                if (p.isPlaying) ticking = scope.launch { while (true) { delay(10_000); savePlace() } }        // in case the phone stops the app without warning
            }
        }
    }

    private fun order(): IntArray {
        val o = player.shuffleOrder
        var i = o.firstIndex
        return IntArray(o.length) { i.also { now -> i = o.getNextIndex(now) } }
    }

    /** Puts songs right after the current one, or at the very end, also when the queue is shuffled. */
    private fun add(items: List<MediaItem>, next: Boolean) {
        if (player.mediaItemCount == 0) { player.setMediaItems(items); player.prepare(); return }
        val old = order()
        val now = player.currentMediaItemIndex
        val at = if (next) now + 1 else player.mediaItemCount
        player.addMediaItems(at, items)
        val new = IntArray(items.size) { at + it }.toList()
        val moved = old.map { if (it >= at) it + items.size else it }
        val cut = if (next) moved.indexOf(now) + 1 else moved.size
        player.setShuffleOrder(DefaultShuffleOrder((moved.take(cut) + new + moved.drop(cut)).toIntArray(), 0))
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
    }

    /**
     * Any app may connect to this service, so an item only names a song in the media index.
     * Addresses sent along with it are ignored.
     */
    private inner class Requests : MediaSession.Callback {
        private fun known(items: List<MediaItem>) = items.mapNotNull { item -> item.mediaId.toLongOrNull()?.let { item.buildUpon().setUri(Song.uriOf(it)).build() } }

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (controller.packageName != packageName) return super.onConnect(session, controller)
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(AddSongs).build()).build()
        }

        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> =
            Futures.immediateFuture(known(mediaItems))

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            if (customCommand != AddSongs) return super.onCustomCommand(session, controller, customCommand, args)
            val ids = args.getLongArray("ids") ?: LongArray(0)
            scope.launch {
                val items = withContext(Dispatchers.IO) { MusicLibrary(this@PlaybackService).read().let { m -> ids.toList().mapNotNull { m.song(it)?.mediaItem() } } }
                if (items.isNotEmpty()) add(items, args.getBoolean("next"))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** Play was pressed on headphones or in the car while the app was closed. */
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                restoring.join()
                if (player.mediaItemCount == 0) result.setException(UnsupportedOperationException("nothing to resume"))
                else result.set(MediaSession.MediaItemsWithStartPosition(List(player.mediaItemCount, player::getMediaItemAt), player.currentMediaItemIndex, player.currentPosition))
            }
            return result
        }
    }
}
