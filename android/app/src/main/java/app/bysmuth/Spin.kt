package app.bysmuth

import android.animation.ValueAnimator
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import app.bysmuth.glass.Disc
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/** How the disc in CD mode turns. Like a real one it takes a moment to get up to speed, and to stop. */
@Stable
class Spin {
    /** In radians, clockwise. */
    var angle by mutableFloatStateOf(0f)
        private set
    private var speed = 0f
    private var push = 0f
    private var pushes by mutableIntStateOf(0)

    /** Skipping to a song on the same disc spins it forwards or back for a moment. */
    fun push(direction: Int) { push = 10f * direction; pushes++ }

    /** [pace] is its speed while music plays. [near] is whether the disc is large on screen; the small one in the bar, and any that turns slowly, need no more than 60 frames a second. */
    @Composable
    fun Turn(playing: Boolean, pace: Float, near: () -> Boolean, seen: () -> Boolean) = LaunchedEffect(playing, pace, pushes) {
        if (!ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        var last = withFrameNanos { it }
        val goal = if (playing) pace else 0f
        while (goal > 0 || abs(speed) + abs(push) > .02f) {
            val s = withFrameNanos { now -> ((now - last) / 1e9f).coerceAtMost(.05f).also { last = now } }
            speed += (goal - speed) * (1 - exp(-2.6f * s))
            push *= exp(-4.5f * s)
            if (!seen()) delay(120) else { angle = (angle + (speed + push) * s).mod((2 * PI).toFloat()); if (!near() || abs(speed) + abs(push) < 1.5f) delay(10) }
        }
        speed = 0f; push = 0f
    }
}

/** The small disc at the bar's left end. Only this layer is drawn again while it turns, not the bar. */
@Composable
internal fun BarDisc(stage: Stage) {
    val disc = remember { Disc() }
    val next = remember { Disc() }
    val taste = LocalTaste.current
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = stage.cd.value }) {
        val a = stage.bar ?: return@Canvas
        val y = size.height / 2
        val fade = stage.barFade.value
        with(disc) { disc(a, 33.dp.toPx(), y, 21.dp.toPx(), stage.spin.angle, 1f, taste.shineBy, taste.silver) }
        stage.barNext?.let { with(next) { disc(it, 33.dp.toPx(), y, 21.dp.toPx(), stage.spin.angle, fade, taste.shineBy, taste.silver) } }
    }
}

/**
 * How far the phone is tilted away from how it is being held, for the light on the disc. However it is held, after a few seconds that
 * counts as level again. Stays at zero, with the sensor off, unless [on].
 */
@Composable
internal fun rememberLean(on: Boolean): State<Offset> {
    val view = LocalView.current
    val lean = remember { mutableStateOf(Offset.Zero) }
    LifecycleStartEffect(on) {
        val sensors = view.context.getSystemService(SensorManager::class.java)
        val sensor = if (on) sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
        val listener = object : SensorEventListener {
            var usual: Offset? = null
            var now = Offset.Zero
            override fun onSensorChanged(e: SensorEvent) {
                val (x, y) = e.values
                val (right, up) = when (view.display?.rotation) {
                    Surface.ROTATION_90 -> -y to x
                    Surface.ROTATION_180 -> -x to -y
                    Surface.ROTATION_270 -> y to -x
                    else -> x to y
                }
                val held = Offset(atan2(right, hypot(up, e.values[2])), atan2(up, e.values[2]))
                val level = usual ?: held.also { now = it }
                usual = level + (held - level) * .006f                              // fifty times a second
                now += (held - now) * .25f
                val far = (now - level) * .9f
                val next = Offset(-far.x.coerceIn(-.28f, .28f), far.y.coerceIn(-.28f, .28f))
                if ((next - lean.value).getDistance() > .002f) lean.value = next
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        if (sensor != null) sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onStopOrDispose { sensors.unregisterListener(listener); lean.value = Offset.Zero }
    }
    return lean
}
