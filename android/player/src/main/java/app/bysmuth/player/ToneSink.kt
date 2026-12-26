package app.bysmuth.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Puts the equalizer between the decoder and Android. Media3 skips its own sound effects for files with more than 16 bits, so this doesn't
 * rely on them. All sound goes on as 32-bit float, which holds 16 and 24 bits exactly: with the equalizer off, every sample stays what it was.
 */
@OptIn(UnstableApi::class)
internal class ToneSink(next: AudioSink, private val tone: () -> Tone) : ForwardingAudioSink(next) {
    private var bank: Bank? = null
    private var set: List<Float>? = null
    private var encoding = C.ENCODING_INVALID
    private var room: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var sound = FloatArray(0)
    private var done: ByteBuffer? = null                                       // worked on already, but not taken yet

    override fun configure(config: AudioSink.AudioSinkConfig) {
        val f = config.format
        if (f.sampleMimeType != MimeTypes.AUDIO_RAW || Samples.size(f.pcmEncoding) == 0) { bank = null; return super.configure(config) }
        // songs that follow each other without a gap keep the same filters
        if (bank?.run { rate == f.sampleRate && channels == f.channelCount } != true) { bank = Bank(f.sampleRate, f.channelCount); set = null }
        encoding = f.pcmEncoding
        super.configure(
            AudioSink.AudioSinkConfig.Builder(f.buildUpon().setPcmEncoding(C.ENCODING_PCM_FLOAT).build()).setPreferredBufferSizeOverride(config.preferredBufferSizeOverride)
                .apply { config.outputChannelMapping?.let(::setOutputChannelMapping) }.setTimeline(config.timeline).setMediaPeriodId(config.mediaPeriodId).build(),
        )
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val bank = bank ?: return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        val out = done ?: work(bank, buffer).also { done = it }
        if (!super.handleBuffer(out, presentationTimeUs, encodedAccessUnitCount)) return false        // the same buffer comes again
        done = null
        buffer.position(buffer.limit())
        return true
    }

    private fun work(bank: Bank, buffer: ByteBuffer): ByteBuffer {
        val want = tone().let { if (it.on) it.sliders else Tone.Flat }
        if (want != set) { set = want; bank.aim(want) }
        val n = buffer.remaining() / Samples.size(encoding)
        if (sound.size < n) sound = FloatArray(n)
        Samples.read(buffer, encoding, sound, n)
        bank.run(sound, n / bank.channels)
        if (room.capacity() < n * 4) room = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        room.clear()
        room.asFloatBuffer().put(sound, 0, n)
        room.limit(n * 4)
        return room
    }

    override fun flush() { done = null; bank?.clear(); super.flush() }
    override fun reset() { done = null; bank?.clear(); super.reset() }
}

/** Reads samples as numbers from -1 to 1. */
@OptIn(UnstableApi::class)
internal object Samples {
    /** The bytes one sample takes, or 0 for kinds that aren't read here. */
    fun size(encoding: Int) = when (encoding) { C.ENCODING_PCM_16BIT -> 2; C.ENCODING_PCM_24BIT -> 3; C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4; else -> 0 }

    /** Takes [n] samples from where the [buffer] stands, without moving it. */
    fun read(buffer: ByteBuffer, encoding: Int, to: FloatArray, n: Int) {
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        when (encoding) {
            C.ENCODING_PCM_FLOAT -> b.asFloatBuffer().get(to, 0, n)
            C.ENCODING_PCM_16BIT -> { val s = b.asShortBuffer(); for (i in 0 until n) to[i] = s.get(i) / 32768f }
            C.ENCODING_PCM_32BIT -> { val s = b.asIntBuffer(); for (i in 0 until n) to[i] = s.get(i) / 2147483648f }
            C.ENCODING_PCM_24BIT -> { val at = b.position(); for (i in 0 until n) { val p = at + i * 3; to[i] = ((b.get(p + 2).toInt() shl 16) or (b.get(p + 1).toInt() and 255 shl 8) or (b.get(p).toInt() and 255)) / 8388608f } }
        }
    }
}
