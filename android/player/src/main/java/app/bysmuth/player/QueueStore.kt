package app.bysmuth.player

import android.content.Context
import android.util.AtomicFile
import androidx.core.content.edit
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** What was playing, kept for the next start. */
internal class SavedQueue(val songs: LongArray, val order: IntArray, val shuffle: Boolean, val repeat: Int)

/** The list is written only when it changes. The place in it changes all the time, so that is kept apart and stays tiny. */
internal class QueueStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "queue"))
    private val place = context.getSharedPreferences("place", Context.MODE_PRIVATE)

    val index: Int get() = place.getInt("index", 0)
    val positionMs: Long get() = place.getLong("position", 0)

    fun savePlace(index: Int, positionMs: Long) = place.edit { putInt("index", index).putLong("position", positionMs) }

    fun save(q: SavedQueue) {
        val out = file.startWrite()
        try {
            val d = DataOutputStream(out.buffered())
            d.writeInt(1)
            d.writeBoolean(q.shuffle)
            d.writeInt(q.repeat)
            d.writeInt(q.songs.size)
            q.songs.forEach(d::writeLong)
            q.order.forEach(d::writeInt)
            d.flush()
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)             // the last good one stays
        }
    }

    fun load(): SavedQueue? = try {
        DataInputStream(file.openRead().buffered()).use { d ->
            if (d.readInt() != 1) return null
            val shuffle = d.readBoolean()
            val repeat = d.readInt()
            val n = d.readInt()
            SavedQueue(LongArray(n) { d.readLong() }, IntArray(n) { d.readInt() }, shuffle, repeat)
        }
    } catch (e: Exception) {
        null                                // none yet, or not readable
    }
}
