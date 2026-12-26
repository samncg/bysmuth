package app.bysmuth.player

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.pow

/** Whether the equalizer is on, and where its ten sliders are, in decibels. [own] is the last setting made by hand, so that trying a ready-made one doesn't lose it. */
data class Tone(val on: Boolean = false, val sliders: List<Float> = Flat, val own: List<Float>? = null) {
    /** The sound is really changed. */
    val changes: Boolean get() = on && sliders != Flat

    companion object { val Flat = List(Bank.BANDS.size) { 0f } }
}

/** The equalizer for the listener's own music. The screen sets it, the playback service follows, and it is remembered. */
class Equalizer private constructor(context: Context) {
    private val kept = context.getSharedPreferences("sound", Context.MODE_PRIVATE)
    private val _tone = MutableStateFlow(Tone(kept.getBoolean("on", false), read("sliders") ?: Tone.Flat, read("own")))
    val tone: StateFlow<Tone> = _tone

    fun set(tone: Tone) {
        _tone.value = tone
        kept.edit { putBoolean("on", tone.on); putString("sliders", tone.sliders.joinToString(" ")); tone.own?.let { putString("own", it.joinToString(" ")) } }
    }

    private fun read(name: String) = kept.getString(name, null)?.split(' ')?.mapNotNull { it.toFloatOrNull()?.coerceIn(-MOST, MOST) }?.takeIf { it.size == Bands.size }

    companion object {
        /** The most a slider goes up or down. */
        const val MOST = 12f
        val Bands: List<Double> = Bank.BANDS.toList()

        /** What the [sliders] do to the sound, in decibels: [each] steps for every band, from half an octave below the first to half an octave above the last. */
        fun curve(sliders: List<Float>, each: Int): FloatArray {
            val s = Bank.solve(sliders, 48_000)
            return FloatArray(Bands.size * each + 1) { Bank.effect(s.gains, Bands[0] * 2.0.pow(it / each.toDouble() - .5), 48_000).toFloat() }
        }

        @Volatile private var one: Equalizer? = null
        /** The service and the screen share one. */
        fun of(context: Context): Equalizer = one ?: synchronized(this) { one ?: Equalizer(context.applicationContext).also { one = it } }
    }
}
