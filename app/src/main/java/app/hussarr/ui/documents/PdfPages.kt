package app.hussarr.ui.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.Os
import android.system.OsConstants
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlin.math.sqrt

/**
 * The pages of a PDF, drawn by Android itself. It only reads from a file, so the document is given
 * to it as one that exists in memory: documents are never written to the phone's storage.
 */
class PdfPages private constructor(private val renderer: PdfRenderer) {
    private var closed = false

    val count: Int = renderer.pageCount

    /** The page [width] pixels wide, or null when it can't be drawn. */
    suspend fun page(index: Int, width: Int): ImageBitmap? = runInterruptible(Dispatchers.IO) {
        // The renderer has one page open at a time.
        synchronized(this) {
            if (closed) null else runCatching { draw(index, width) }.getOrNull()
        }
    }

    private fun draw(index: Int, width: Int): ImageBitmap = renderer.openPage(index).use { page ->
        val ratio = page.height.toDouble() / page.width
        val fit = minOf(width.toDouble(), sqrt(MAX_PIXELS / ratio))
        val bitmap = Bitmap.createBitmap(fit.toInt().coerceAtLeast(1), (fit * ratio).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        // Pages have no background of their own.
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bitmap.asImageBitmap()
    }

    /** Returns at once; a page that is being drawn is finished first. */
    fun close() {
        CoroutineScope(Dispatchers.IO).launch {
            synchronized(this@PdfPages) {
                if (!closed) renderer.close()
                closed = true
            }
        }
    }

    companion object {
        private const val MAX_PIXELS = 8_000_000.0

        /** Null for a damaged file or one with a password. */
        suspend fun open(context: Context, bytes: ByteArray): PdfPages? = runInterruptible(Dispatchers.IO) {
            runCatching {
                val file = if (Build.VERSION.SDK_INT >= 30) memoryFile(bytes) else proxyFile(context, bytes)
                val renderer = try {
                    PdfRenderer(file)
                } catch (e: Exception) {
                    runCatching { file.close() }
                    throw e
                }
                PdfPages(renderer)
            }.getOrNull()
        }

        @androidx.annotation.RequiresApi(30)
        private fun memoryFile(bytes: ByteArray): ParcelFileDescriptor {
            val file = Os.memfd_create("document", 0)
            try {
                var written = 0
                while (written < bytes.size) written += Os.write(file, bytes, written, bytes.size - written)
                Os.lseek(file, 0, OsConstants.SEEK_SET)
                return ParcelFileDescriptor.dup(file)
            } finally {
                Os.close(file)
            }
        }

        /** Before Android 11: a file whose reads are answered by the app. */
        private fun proxyFile(context: Context, bytes: ByteArray): ParcelFileDescriptor {
            val thread = HandlerThread("document").apply { start() }
            val callback = object : ProxyFileDescriptorCallback() {
                override fun onGetSize() = bytes.size.toLong()

                override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
                    if (offset >= bytes.size) return 0
                    val length = minOf(size.toLong(), bytes.size - offset).toInt()
                    bytes.copyInto(data, 0, offset.toInt(), offset.toInt() + length)
                    return length
                }

                override fun onRelease() {
                    thread.quitSafely()
                }
            }
            return context.getSystemService(StorageManager::class.java)
                .openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, callback, Handler(thread.looper))
        }
    }
}
