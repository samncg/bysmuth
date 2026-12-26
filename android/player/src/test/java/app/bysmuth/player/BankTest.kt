package app.bysmuth.player

import androidx.media3.common.C
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class BankTest {
    private val bass = listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)
    private fun tone(f: Double, rate: Int, frames: Int, channels: Int = 1, loud: Double = .5) = FloatArray(frames * channels) { (sin(2 * PI * f * (it / channels) / rate) * loud).toFloat() }
    private fun level(s: FloatArray, from: Int) = 20 * log10(sqrt(s.drop(from).sumOf { it.toDouble() * it } / (s.size - from)))

    @Test fun `with every slider in the middle, nothing changes`() {
        val s = FloatArray(9_000) { sin(it * .7f) * .9f }
        val same = s.copyOf()
        Bank(44_100, 2).run { aim(Tone.Flat); run(s, 4_500) }
        assertArrayEquals(same, s, 0f)
    }

    @Test fun `each band changes by what its slider says`() {
        for (rate in listOf(44_100, 48_000, 96_000, 192_000)) for (sliders in listOf(bass, listOf(-3f, -2f, -1f, 1f, 3f, 4f, 3.5f, 2f, 0f, -1f), List(10) { 12f }, List(10) { if (it % 2 == 0) 8f else -8f })) {
            val setting = Bank.solve(sliders, rate)
            for (i in sliders.indices) assertEquals("$rate Hz, band $i of $sliders", sliders[i].toDouble(), Bank.effect(setting.gains, Bank.BANDS[i], rate), .15)
        }
    }

    @Test fun `the sound itself follows, on both channels`() {
        for ((i, f) in Bank.BANDS.withIndex().filter { it.index % 3 == 1 }) {
            val bank = Bank(48_000, 2)
            val s = tone(f, 48_000, 48_000, 2)
            val was = level(s, 48_000)
            bank.aim(bass)
            bank.run(s, 48_000)
            val before = Bank.solve(bass, 48_000).before
            for (c in 0..1) assertEquals("$f Hz", was + bass[i] + before, level(s.filterIndexed { k, _ -> k % 2 == c }.toFloatArray(), 24_000), .1)
        }
    }

    @Test fun `the curve on screen runs through every slider`() {
        val curve = Equalizer.curve(bass, 12)
        assertEquals(121, curve.size)
        for (i in bass.indices) assertEquals(bass[i], curve[6 + i * 12], .15f)
    }

    @Test fun `the curve doesn't ripple between equal sliders`() {
        val curve = Equalizer.curve(List(10) { 6f }, 12)
        assertTrue(curve.drop(6).dropLast(18).joinToString(), curve.drop(6).dropLast(18).all { it in 5.4f..6.4f })
    }

    @Test fun `the loudest sound stays within what a file can hold`() {
        val before = Bank.solve(bass, 44_100).before
        assertTrue("$before", before in -8.0..-6.0)
        for (f in listOf(25.0, 40.0, 62.5, 90.0, 1000.0)) { val s = tone(f, 44_100, 88_200, loud = 1.0); Bank(44_100, 1).run { aim(bass); run(s, 88_200) }; assertTrue("$f", s.drop(44_100).all { abs(it) <= 1.002f }) }
        assertEquals("only lower", 0.0, Bank.solve(bass.map { -it }, 44_100).before, .2)
    }

    @Test fun `a change while playing makes no click, and turning it off leaves the sound untouched again`() {
        for (f in listOf(45.0, 200.0, 1000.0, 9000.0)) for (sliders in listOf(bass, List(10) { 12f }, List(10) { -12f })) noClick(f, sliders)
    }

    private fun noClick(f: Double, sliders: List<Float>) {
        val bank = Bank(48_000, 1)
        val s = tone(f, 48_000, 96_000)
        val original = s.copyOf()
        bank.aim(Tone.Flat)
        val part = FloatArray(1_000)
        for (k in 0 until 96) {
            if (k == 20) bank.aim(sliders)
            if (k == 40) bank.aim(Tone.Flat)
            s.copyInto(part, 0, k * 1_000, k * 1_000 + 1_000); bank.run(part, 1_000); part.copyInto(s, k * 1_000)
        }
        val steepest = (1 until s.size).maxOf { abs(original[it] - original[it - 1]) }
        val worst = (1 until s.size).maxOf { abs(s[it] - s[it - 1]) } / steepest
        assertTrue("$f Hz, $sliders: $worst", worst < 1.15)
        assertArrayEquals(original.copyOfRange(90_000, 96_000), s.copyOfRange(90_000, 96_000), 0f)
    }

    @Test fun `bands above what a file holds are left alone`() {
        val s = Bank.solve(List(10) { 6f }, 22_050)
        assertEquals(0.0, s.gains[9], 0.0)
        assertTrue(s.gains.all { it.isFinite() })
    }

    @Test fun `samples of every size are read exactly`() {
        val b = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(2)
        b.putShort(-32768).putShort(16384); b.flip(); Samples.read(b, C.ENCODING_PCM_16BIT, out, 2); assertArrayEquals(floatArrayOf(-1f, .5f), out, 0f)
        b.clear(); b.put(byteArrayOf(0, 0, -128, 1, 0, 0)); b.flip(); Samples.read(b, C.ENCODING_PCM_24BIT, out, 2); assertArrayEquals(floatArrayOf(-1f, 1 / 8388608f), out, 0f)
        b.clear(); b.putInt(Int.MIN_VALUE).putInt(1 shl 29); b.flip(); Samples.read(b, C.ENCODING_PCM_32BIT, out, 2); assertArrayEquals(floatArrayOf(-1f, .25f), out, 0f)
        assertEquals(0, b.position())
    }
}
