package app.bysmuth

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.core.content.edit

/** The finer choices on the Settings page. Both players follow them, the one for the listener's own music and the one for Spotify. */
@Immutable
data class Taste(
    /** How fast the disc turns: an entry in [Spins]. */
    val spin: Int = 2,
    /** How strong the rainbow on the disc is: an entry in [Shines]. */
    val shine: Int = 1,
    /** A bare disc instead of one with the cover on it. */
    val silver: Boolean = false,
    /** The light on the disc moves when the phone is tilted. */
    val tilt: Boolean = false,
    /** The colours around the cover drift while music plays. */
    val drift: Boolean = true,
    /** The screen stays on while the player is open and music plays. */
    val awake: Boolean = false,
    /** How large lyrics are: an entry in [Sizes]. */
    val words: Int = 1,
    /** Lyrics that the files don't have may be looked up on the internet. */
    val lookUp: Boolean = true,
) {
    /** In radians a second. */
    val pace: Float get() = floatArrayOf(0f, .4f, .8f, 2.4f)[spin]
    val shineBy: Float get() = floatArrayOf(.5f, .9f, 1.3f)[shine]
    fun sized(style: TextStyle): TextStyle = floatArrayOf(.84f, 1f, 1.2f)[words].let { if (it == 1f) style else style.copy(fontSize = style.fontSize * it, lineHeight = style.lineHeight * it) }

    fun keep(kept: SharedPreferences) = kept.edit {
        putInt("spin", spin); putInt("shine", shine); putBoolean("silver", silver); putBoolean("tilt", tilt)
        putBoolean("drift", drift); putBoolean("awake", awake); putInt("words", words); putBoolean("lookUp", lookUp)
    }

    companion object {
        val Spins = listOf("Still", "Slow", "Normal", "Fast")
        val Shines = listOf("Soft", "Normal", "Strong")
        val Sizes = listOf("Small", "Normal", "Large")

        fun of(kept: SharedPreferences) = Taste().let { d ->
            Taste(
                kept.getInt("spin", d.spin).coerceIn(Spins.indices), kept.getInt("shine", d.shine).coerceIn(Shines.indices), kept.getBoolean("silver", d.silver), kept.getBoolean("tilt", d.tilt),
                kept.getBoolean("drift", d.drift), kept.getBoolean("awake", d.awake), kept.getInt("words", d.words).coerceIn(Sizes.indices), kept.getBoolean("lookUp", d.lookUp),
            )
        }
    }
}

val LocalTaste = staticCompositionLocalOf { Taste() }
