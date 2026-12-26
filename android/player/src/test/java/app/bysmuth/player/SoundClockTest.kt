package app.bysmuth.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Plays a pretend song whose position is only refreshed every 260 ms, as on a real phone. */
class SoundClockTest {
    private var clock = 5000L
    private var truth = 0L
    private var seen = 0L
    private var looked = 0L
    private val sound = SoundClock()

    private fun run(ms: Long, playing: Boolean = true, item: String = "a", silent: Long = 0, check: (Long) -> Unit = {}) {
        val from = clock
        while (clock < from + ms) {
            clock += 40
            if (playing && clock - from > silent) truth += 40
            if (clock - looked >= 260) { seen = truth; looked = clock }
            check(sound.at(clock, seen, playing, item))
        }
    }

    private fun seek(ms: Long) { truth = ms; seen = ms; looked = clock }

    @Test fun staysCloseBetweenLooks() {
        run(1000, silent = 150)
        run(20_000) { assertTrue("$it instead of $truth", abs(it - truth) <= 45) }
    }

    @Test fun followsSeeksPausesAndSongs() {
        run(3000)
        seek(90_000); assertEquals(90_000, sound.at(clock, seen, true, "a")); run(1200); run(2000) { assertTrue(abs(it - truth) <= 45) }
        seek(10_000); assertEquals(10_000, sound.at(clock, seen, true, "a")); run(1200); run(2000) { assertTrue(abs(it - truth) <= 45) }
        run(300, playing = false); run(2000, playing = false) { assertEquals(truth, it) }
        run(1200, silent = 200); run(2000) { assertTrue(abs(it - truth) <= 45) }
        seek(0); assertEquals(0, sound.at(clock, 0, true, "b")); run(1200, item = "b"); run(2000, item = "b") { assertTrue(abs(it - truth) <= 45) }
    }
}
