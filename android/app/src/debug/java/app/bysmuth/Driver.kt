package app.bysmuth

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.bysmuth.library.MusicLibrary
import app.bysmuth.library.Song
import app.bysmuth.player.PlaybackService

/**
 * Debug builds only. Plays touches into this app's own window, for phones that refuse `adb shell input`:
 *   adb shell am broadcast -a app.bysmuth.DRIVE --es do "'tap 600 2400; wait 500; swipe 600 2300 600 800 300; back; mute'"
 * Measure speed with `adb shell dumpsys gfxinfo app.bysmuth.debug framestats`, and by hand: the test phone only runs at 120 Hz for real fingers.
 * Only senders holding android.permission.DUMP (the adb shell) are heard.
 */
class Driver : ContentProvider() {
    private val main = Handler(Looper.getMainLooper())
    private var front: Activity? = null
    private var remote: MediaController? = null

    override fun onCreate(): Boolean {
        val app = context!!.applicationContext as Application
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { front = a }
            override fun onActivityPaused(a: Activity) { if (front === a) front = null }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                front?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)      // so the phone doesn't lock mid-test
                run(app, i.getStringExtra("do").orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() })
            }
        }, IntentFilter("app.bysmuth.DRIVE"), "android.permission.DUMP", main, ContextCompat.RECEIVER_EXPORTED)
        MusicLibrary.extra = pretend(app.getSharedPreferences("driver", Context.MODE_PRIVATE).getInt("songs", 0))
        return true
    }

    /** Songs that exist only on screen: titles from A to Z, twelve to an album. They can't be played. */
    private fun pretend(n: Int): List<Song> {
        val words = "Amber Bridge Copper Delta Ember Fields Garden Harbor Island Juniper Kites Lantern Meadow North Orchard Paper Quiet River Silver Timber Under Valley Winter Xenon Yellow Zephyr".split(' ')
        return List(n) { i ->
            val a = i / 12
            Song(1_000_000_000_000 + i, "${words[i * 7 % 26]} ${words[(i / 26 + 3) % 26]} $i", "Artist ${a % 180}", "${words[a % 26]} ${words[a / 26 % 26]} $a", 1_000_000_000_000 + a, "Artist ${a % 180}", 1, i % 12 + 1, 1990 + a % 36, 180_000L + i % 90 * 1000, "audio/flac", 1_600_000_000L + a, "Music/pretend/$i.flac")
        }
    }

    /** Text goes to whichever view of ours has the keyboard. */
    private fun composer(v: View?): View? = when {
        v == null -> null
        v.isFocused && v.onCheckIsTextEditor() -> v
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { composer(v.getChildAt(it)) }
        else -> null
    }

    private fun run(app: Application, steps: List<String>) {
        val step = steps.firstOrNull() ?: return
        val a = step.split(' ')
        val n = a.drop(1).mapNotNull { it.toFloatOrNull() }
        fun then(after: Long) { main.postDelayed({ run(app, steps.drop(1)) }, after) }
        when (a[0]) {
            "tap" -> { swipe(n[0], n[1], n[0], n[1], 60); then(140) }
            "swipe" -> { swipe(n[0], n[1], n[2], n[3], n[4].toLong()); then(n[4].toLong() + 60) }
            "hold" -> { swipe(n[0], n[1], n[2], n[3], n[4].toLong(), n[5].toLong()); then(n[4].toLong()) }        // still down for n[5] ms after moving
            "back" -> { (front as? ComponentActivity)?.onBackPressedDispatcher?.onBackPressed(); then(60) }
            "hz" -> { front?.window?.let { w -> w.attributes = w.attributes.apply { preferredRefreshRate = n[0] } }; then(100) }        // 0 leaves it to Android
            // turns this app only: 1 is sideways, 0 leaves it to the phone
            "turn" -> { front?.requestedOrientation = if (n[0] == 1f) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED; then(600) }
            "type" -> { composer(front?.window?.decorView)?.onCreateInputConnection(EditorInfo())?.commitText(step.removePrefix("type "), 1); then(200) }
            // pretend songs, for trying a big library. Takes effect when the app next starts
            "songs" -> { app.getSharedPreferences("driver", Context.MODE_PRIVATE).edit().putInt("songs", n[0].toInt()).commit(); then(0) }
            // the play button on a pair of headphones
            "headphones" -> {
                for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                    app.sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(ComponentName(app, MediaButtonReceiver::class.java)).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY)))
                then(100)
            }
            "wait" -> then(n[0].toLong())
            "mute", "unmute" -> {
                val f = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
                f.addListener({ remote = f.get().apply { volume = if (a[0] == "mute") 0f else 1f }; Log.i("Driver", "volume ${remote?.volume}"); then(0) }, ContextCompat.getMainExecutor(app))
            }
            else -> Log.w("Driver", "unknown step: $step")
        }
    }

    private fun swipe(x0: Float, y0: Float, x1: Float, y1: Float, ms: Long, hold: Long = 0) {
        val view = front?.window?.decorView ?: return
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, k: Float) {
            val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x0 + (x1 - x0) * k, y0 + (y1 - y0) * k, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            view.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 0f)
        val move = object : Runnable {
            override fun run() {
                val k = ((SystemClock.uptimeMillis() - start).toFloat() / ms).coerceAtMost(1f)
                if (x0 != x1 || y0 != y1) send(MotionEvent.ACTION_MOVE, k)
                if (k < 1f) main.postDelayed(this, 8) else main.postDelayed({ send(MotionEvent.ACTION_UP, 1f) }, hold)
            }
        }
        main.postDelayed(move, 8)
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
