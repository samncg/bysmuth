package app.bysmuth.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.min

/** Album covers: small ones from Android's own cache for lists, full ones from inside the file for the player. */
class Covers(private val context: Context) {
    private val thumbs = object : LruCache<Long, Bitmap>(24 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount / 1024
    }
    private val none = HashSet<Long>()
    private val gate = Semaphore(4)

    fun cachedThumb(album: Album): Bitmap? = thumbs[album.id]

    suspend fun thumb(album: Album, px: Int = 384): Bitmap? = thumbs[album.id] ?: gate.withPermit {
        withContext(Dispatchers.IO) {
            if (synchronized(none) { album.id in none }) return@withContext null
            val b = (system(album, px) ?: embedded(album, px))?.onGpu()
            if (b != null) thumbs.put(album.id, b) else synchronized(none) { none += album.id }
            b
        }
    }

    fun trim() = thumbs.trimToSize(6 * 1024)

    suspend fun full(album: Album, px: Int = 1024): Bitmap? = withContext(Dispatchers.IO) { embedded(album, px) ?: system(album, px) }

    /** Lists only ever draw these, so they don't need a second copy in the app's own memory. */
    private fun Bitmap.onGpu() = if (config == Bitmap.Config.HARDWARE) this else copy(Bitmap.Config.HARDWARE, false)?.also { recycle() } ?: this

    private fun system(album: Album, px: Int): Bitmap? = try {
        context.contentResolver.loadThumbnail(album.coverUri, Size(px, px), null)
    } catch (e: Exception) {
        null                    // most often: this album has no picture
    }

    private fun embedded(album: Album, px: Int): Bitmap? = try {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, album.songs.first().uri)
            r.embeddedPicture?.let { data ->
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(data, 0, data.size, o)
                var sample = 1
                while (min(o.outWidth, o.outHeight) / (sample * 2) >= px) sample *= 2
                BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } finally {
            r.release()
        }
    } catch (e: Exception) {
        null
    }
}
