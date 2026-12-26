package app.bysmuth.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Covers for the notification and the lock screen.
 * A song without an album has the song itself as its cover address. Media3's own loader would read that whole file into
 * memory, looking for a picture. Android hands out a small one instead.
 */
@OptIn(UnstableApi::class)
internal class CoverLoader(private val context: Context) : BitmapLoader {
    private val worker = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    override fun supportsMimeType(mimeType: String) = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = worker.submit(Callable { requireNotNull(BitmapFactory.decodeByteArray(data, 0, data.size)) { "Not a picture" } })

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = worker.submit(Callable {
        require(uri.authority == MediaStore.AUTHORITY) { "Not a cover from this device" }
        context.contentResolver.loadThumbnail(uri, Size(512, 512), null)
    })

    fun close() { worker.shutdown() }
}
