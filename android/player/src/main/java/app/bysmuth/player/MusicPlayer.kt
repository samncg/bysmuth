package app.bysmuth.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.bysmuth.library.Song
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class Repeat { Off, All, One }

data class Playback(
    val queue: List<Long> = emptyList(),      // song ids, in the order they will play
    val at: Int = -1,                         // position in the queue
    val playing: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.Off,
    val sampleRate: Int = 0,
    val bits: Int = 0,
) {
    val songId: Long? get() = queue.getOrNull(at)
}

/** The screen's handle on the playback service. Main thread only. */
@OptIn(UnstableApi::class)
class MusicPlayer(private val context: Context) {
    private var pending: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var order: List<Int> = emptyList()       // queue position -> position in the player's own list
    private val _state = MutableStateFlow(Playback())
    private val _failed = MutableSharedFlow<Long>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val state: StateFlow<Playback> = _state
    /** Ids of songs that could not be played. */
    val failed: SharedFlow<Long> = _failed

    fun connect() {
        if (pending != null) return
        val f = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        pending = f
        f.addListener({
            val c = try { f.get() } catch (e: Exception) { pending = null; return@addListener }
            controller = c
            c.addListener(object : Player.Listener {
                private var failures = 0                 // so a queue of broken files can't skip forever
                override fun onEvents(player: Player, events: Player.Events) {
                    if (player.playbackState == Player.STATE_READY) failures = 0
                    publish(c, events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED))
                }
                override fun onPlayerError(error: PlaybackException) {
                    c.currentMediaItem?.mediaId?.toLongOrNull()?.let(_failed::tryEmit)
                    if (++failures < c.mediaItemCount && c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.prepare(); c.play() }
                }
            })
            publish(c, true)
        }, ContextCompat.getMainExecutor(context))
    }

    fun disconnect() {
        pending?.let(MediaController::releaseFuture)
        pending = null
        controller = null
    }

    val positionMs: Long get() = controller?.currentPosition ?: 0

    private val sound = SoundClock()
    /** The moment that can be heard right now, precise enough for lyrics. Ask at least every 50 ms while it matters. */
    val heardMs: Long get() = PlaybackService.inside?.run { sound.at(SystemClock.elapsedRealtime(), currentPosition, isPlaying, currentMediaItem?.mediaId) } ?: positionMs

    fun play(songs: List<Song>, at: Int, shuffle: Boolean = false) {
        val c = controller ?: return
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(songs.map { it.mediaItem() }, at.coerceIn(0, songs.lastIndex), C.TIME_UNSET)
        c.prepare()
        c.play()
    }

    /** Straight after the current song, or at the end of the queue. */
    fun add(songs: List<Song>, next: Boolean) = controller?.sendCustomCommand(AddSongs, Bundle().apply { putLongArray("ids", LongArray(songs.size) { songs[it].id }); putBoolean("next", next) })

    fun toggle() = controller?.run { if (isPlaying) pause() else { if (playbackState == Player.STATE_IDLE) prepare(); if (playbackState == Player.STATE_ENDED) seekToDefaultPosition(0); play() } }
    fun pause() { controller?.pause() }
    fun resume() { if (!_state.value.playing) toggle() }
    fun next() = controller?.seekToNextMediaItem()
    /** Back to the start of the song, or to the one before when it has only just begun. */
    fun previous() = controller?.seekToPrevious()
    fun previousSong() = controller?.seekToPreviousMediaItem()
    fun seekTo(ms: Long) = controller?.seekTo(ms)
    fun jumpTo(queuePosition: Int) = controller?.run { order.getOrNull(queuePosition)?.let { seekToDefaultPosition(it); play() } }
    fun setShuffle(on: Boolean) { controller?.shuffleModeEnabled = on }
    fun setRepeat(r: Repeat) { controller?.repeatMode = when (r) { Repeat.Off -> Player.REPEAT_MODE_OFF; Repeat.All -> Player.REPEAT_MODE_ALL; Repeat.One -> Player.REPEAT_MODE_ONE } }

    private fun publish(c: MediaController, queueChanged: Boolean) {
        val line = c.currentTimeline
        if (queueChanged) order = buildList {
            var i = line.getFirstWindowIndex(c.shuffleModeEnabled)
            while (i != C.INDEX_UNSET && size < line.windowCount) { add(i); i = line.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled) }
        }
        val format = c.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.getTrackFormat(0)
        _state.value = Playback(
            queue = if (queueChanged) order.map { c.getMediaItemAt(it).mediaId.toLongOrNull() ?: -1 } else _state.value.queue,
            at = if (line.isEmpty) -1 else order.indexOf(c.currentMediaItemIndex),
            playing = c.playWhenReady && c.playbackState != Player.STATE_ENDED && c.playbackState != Player.STATE_IDLE,
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            shuffle = c.shuffleModeEnabled,
            repeat = when (c.repeatMode) { Player.REPEAT_MODE_ONE -> Repeat.One; Player.REPEAT_MODE_ALL -> Repeat.All; else -> Repeat.Off },
            sampleRate = format?.sampleRate?.takeIf { it > 0 } ?: 0,
            bits = when (format?.pcmEncoding) { C.ENCODING_PCM_16BIT -> 16; C.ENCODING_PCM_24BIT -> 24; C.ENCODING_PCM_32BIT -> 32; else -> 0 },
        )
    }
}
