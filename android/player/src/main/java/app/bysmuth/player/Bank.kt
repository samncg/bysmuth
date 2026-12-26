package app.bysmuth.player

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * Ten filters in a row, one for each band of the equalizer, for sound at one sample rate.
 *
 * Neighbouring filters overlap, so each is turned a little further or less far than its slider, until the sound changes by exactly what the
 * sliders say. Whatever is boosted would push loud music past the loudest a file can hold, so everything is turned down by that much first.
 */
internal class Bank(val rate: Int, val channels: Int) {
    /** How far every filter is turned, and how much quieter everything gets first. All in decibels. */
    class Setting(val gains: DoubleArray, val before: Double)

    private val now = DoubleArray(BANDS.size)
    private var before = 0.0
    private var aim = Setting(DoubleArray(BANDS.size), 0.0)
    private var left = 0                                                       // steps still to go to the aim
    private var fresh = true
    private val a1 = DoubleArray(BANDS.size); private val a2 = DoubleArray(BANDS.size)
    private val b0 = DoubleArray(BANDS.size); private val b1 = DoubleArray(BANDS.size); private val b2 = DoubleArray(BANDS.size)
    private val wides = DoubleArray(BANDS.size) { sin(2 * PI * BANDS[it] / rate) / (2 * Q) }
    private val middles = DoubleArray(BANDS.size) { -2 * cos(2 * PI * BANDS[it] / rate) }
    private val memory = DoubleArray(BANDS.size * channels * 2)
    private var level = 1.0
    private var idle = true

    /** Where the sliders are, in decibels. Changes glide for a moment, so they make no clicks. */
    fun aim(sliders: List<Float>) {
        aim = solve(sliders, rate)
        if (fresh) jump() else { left = STEPS; idle = false }
    }

    private fun jump() { aim.gains.copyInto(now); before = aim.before; left = 0; tune(); idle = still() }
    private fun still() = left == 0 && before == 0.0 && now.all { it == 0.0 } && memory.all { it == 0.0 }

    private fun tune() {
        level = 10.0.pow(before / 20)
        for (i in now.indices) {
            if (!holds(BANDS[i], rate)) { b0[i] = 1.0; b1[i] = 0.0; b2[i] = 0.0; a1[i] = 0.0; a2[i] = 0.0; continue }
            val a = 10.0.pow(now[i] / 40); val wide = wides[i]; val n = 1 + wide / a
            b0[i] = (1 + wide * a) / n; b1[i] = middles[i] / n; b2[i] = (1 - wide * a) / n; a1[i] = b1[i]; a2[i] = (1 - wide / a) / n
        }
    }

    /** Works on [frames] moments of sound, with the channels side by side. While every slider is in the middle it changes nothing at all. */
    fun run(sound: FloatArray, frames: Int) {
        fresh = false
        var from = 0
        while (from < frames && !idle) {
            val to = minOf(from + if (left > 0) STEP else 512, frames)
            if (left > 0) {
                for (i in now.indices) now[i] = if (left == 1) aim.gains[i] else now[i] + (aim.gains[i] - now[i]) / left
                before = if (left == 1) aim.before else before + (aim.before - before) / left
                left--
                tune()
            }
            for (c in 0 until channels) {
                for (k in from until to) sound[k * channels + c] = (sound[k * channels + c] * level).toFloat()
                for (i in now.indices) filter(sound, from, to, i, c)
            }
            if (left == 0 && before == 0.0) idle = still()
            from = to
        }
    }

    private fun filter(sound: FloatArray, from: Int, to: Int, i: Int, c: Int) {
        val m = (i * channels + c) * 2
        var s = memory[m]; var t = memory[m + 1]
        if (now[i] == 0.0 && s == 0.0 && t == 0.0) return
        val b0 = b0[i]; val b1 = b1[i]; val b2 = b2[i]; val a1 = a1[i]; val a2 = a2[i]
        for (k in from until to) {
            val x = sound[k * channels + c].toDouble()
            val y = b0 * x + s
            s = b1 * x - a1 * y + t
            t = b2 * x - a2 * y
            sound[k * channels + c] = y.toFloat()
        }
        // a filter turned back to the middle rings out before it stops; cutting it off would be heard as a tick
        val silent = now[i] == 0.0 && left == 0 && abs(s) < 1e-8 && abs(t) < 1e-8
        memory[m] = if (silent || abs(s) < 1e-30) 0.0 else s; memory[m + 1] = if (silent || abs(t) < 1e-30) 0.0 else t
    }

    /** Forgets the sound so far, for a jump to another place. */
    fun clear() { memory.fill(0.0); jump(); fresh = true }

    companion object {
        /** The middle of each band, in hertz. Every band spans one octave. */
        val BANDS = doubleArrayOf(31.25, 62.5, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
        /** Wide enough that a row of equal sliders makes a level line instead of ten bumps. */
        private const val Q = 1.05
        private const val STEP = 8                                             // small steps, or the last one can be heard as a faint tick
        private const val STEPS = 480                                          // 80 ms

        /** What a file with fewer samples doesn't hold can't be changed either. */
        private fun holds(hz: Double, rate: Int) = hz < rate * .46

        /** What a filter for band [i], turned by [gain], does at the frequency [f], in decibels. */
        private fun effect(i: Int, gain: Double, f: Double, rate: Int): Double {
            if (gain == 0.0) return 0.0
            val w = 2 * PI * BANDS[i] / rate; val v = 2 * PI * f / rate
            val a = 10.0.pow(gain / 40); val wide = sin(w) / (2 * Q)
            // both polynomials are symmetric enough to write their size with cosines only
            fun size(k: Double): Double { val p = 1 + k; val q = -2 * cos(w); val r = 1 - k; val c = cos(v); return p * p + q * q + r * r + 2 * (p * q + q * r) * c + 2 * p * r * (2 * c * c - 1) }
            return 10 * log10(size(wide * a) / size(wide / a))
        }
        fun effect(gains: DoubleArray, f: Double, rate: Int): Double { var sum = 0.0; for (i in gains.indices) sum += effect(i, gains[i], f, rate); return sum }

        fun solve(sliders: List<Float>, rate: Int): Setting {
            val gains = DoubleArray(BANDS.size)
            val bands = BANDS.indices.filter { holds(BANDS[it], rate) }
            if (bands.any { sliders[it] != 0f }) repeat(16) { for (i in bands) gains[i] = (gains[i] + (sliders[i] - effect(gains, BANDS[i], rate))).coerceIn(-30.0, 30.0) }
            for (i in gains.indices) if (abs(gains[i]) < .005) gains[i] = 0.0
            var most = 0.0
            var f = 18.0
            while (f < rate * .5) { most = maxOf(most, effect(gains, f, rate)); f *= 1.045 }
            return Setting(gains, -most)
        }
    }
}
