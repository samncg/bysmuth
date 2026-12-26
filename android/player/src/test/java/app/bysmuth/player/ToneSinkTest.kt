package app.bysmuth.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
class ToneSinkTest {
    private val heard = mutableListOf<Float>()
    private val offered = mutableListOf<ByteBuffer>()
    private var full = false                                                   // Android has no room for more right now
    private var format: Format? = null
    private var tone = Tone()

    private val android = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
        when (method.name) {
            "configure" -> { format = (args[0] as AudioSink.AudioSinkConfig).format; null }
            "handleBuffer" -> {
                val b = args[0] as ByteBuffer
                offered += b
                if (full) false else { val f = b.order(ByteOrder.nativeOrder()).asFloatBuffer(); while (f.hasRemaining()) heard += f.get(); b.position(b.limit()); true }
            }
            else -> null
        }
    } as AudioSink
    private val sink = ToneSink(android) { tone }

    private fun start(encoding: Int, rate: Int = 44_100) = sink.configure(
        AudioSink.AudioSinkConfig.Builder(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(encoding).setSampleRate(rate).setChannelCount(2).setEncoderDelay(576).build()).build(),
    )
    private fun shorts(n: Int) = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.LITTLE_ENDIAN).apply { for (i in 0 until n) putShort((i * 97 % 20_000 - 10_000).toShort()); flip() }

    @Test fun `switched off, every sample arrives as it was`() {
        start(C.ENCODING_PCM_16BIT)
        assertEquals(C.ENCODING_PCM_FLOAT, format!!.pcmEncoding)
        assertEquals("the trimming between songs stays", 576, format!!.encoderDelay)
        val b = shorts(2_000)
        assertTrue(sink.handleBuffer(b, 0, 1))
        assertFalse(b.hasRemaining())
        assertArrayEquals(FloatArray(2_000) { (it * 97 % 20_000 - 10_000) / 32768f }, heard.toFloatArray(), 0f)
    }

    @Test fun `when there is no room, the same sound is offered again and only heard once`() {
        tone = Tone(true, List(10) { 6f })
        start(C.ENCODING_PCM_16BIT)
        val b = shorts(2_000)
        full = true
        assertFalse(sink.handleBuffer(b, 0, 1))
        assertEquals("not taken yet", 4_000, b.remaining())
        assertFalse(sink.handleBuffer(b, 0, 1))
        full = false
        assertTrue(sink.handleBuffer(b, 0, 1))
        assertFalse(b.hasRemaining())
        assertSame(offered[0], offered[2])
        assertEquals(2_000, heard.size)
        assertNotEquals((97 - 10_000) / 32768f, heard[1])
    }

    @Test fun `a jump drops what was waiting`() {
        start(C.ENCODING_PCM_16BIT)
        full = true
        sink.handleBuffer(shorts(1_000), 0, 1)
        sink.flush()
        full = false
        assertTrue(sink.handleBuffer(shorts(400), 0, 1))
        assertEquals(400, heard.size)
    }

    @Test fun `songs of another kind can follow`() {
        tone = Tone(true, List(10) { 3f })
        start(C.ENCODING_PCM_16BIT)
        assertTrue(sink.handleBuffer(shorts(1_000), 0, 1))
        start(C.ENCODING_PCM_24BIT, 96_000)
        assertTrue(sink.handleBuffer(ByteBuffer.allocateDirect(600), 0, 1))
        assertEquals(1_000 + 200, heard.size)
        assertTrue(heard.takeLast(200).all { it == 0f })
    }
}
