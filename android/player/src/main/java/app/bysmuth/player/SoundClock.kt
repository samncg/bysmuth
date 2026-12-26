package app.bysmuth.player

/**
 * Tells where the sound is, for things that must keep time with it.
 *
 * To save power the player looks at its audio only about four times a second, and until then keeps giving the old answer,
 * up to a quarter of a second behind. A fresh answer is the one furthest ahead of a steady clock, so this remembers the
 * best one of the last second and carries on from there. Ask it often: at least every 50 milliseconds.
 */
internal class SoundClock {
    private var song: Any? = null
    private var start = 0L                                   // where it last stood still
    private var moving = false
    private var turn = 0L
    private var ahead = 0L                                   // position minus clock: the best of this window, and of the one before
    private var aheadBefore = 0L

    fun at(clock: Long, position: Long, playing: Boolean, item: Any?): Long {
        val a = position - clock
        if (!playing || item != song || moving && a < maxOf(ahead, aheadBefore) - JUMP) {
            song = item; start = position; moving = false
            return position
        }
        if (!moving) {
            if (position == start) return position          // asked to play, but no sound yet
            moving = true; turn = clock; ahead = a; aheadBefore = a
        }
        if (clock - turn > WINDOW) { aheadBefore = ahead; ahead = a; turn = clock } else if (a > ahead) ahead = a
        return clock + maxOf(ahead, aheadBefore)
    }

    private companion object {
        const val WINDOW = 700L
        const val JUMP = 450L                                // further back than an old answer can be: someone moved to another place
    }
}
