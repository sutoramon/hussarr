package app.hussarr.ui.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.hypot

private const val LONGEST = 2400

private fun shot(context: Context) = File(File(context.cacheDir, "scan").apply { mkdirs() }, "page.jpg")

/** Where the camera app puts its picture. It is deleted as soon as it was read. */
fun scanTarget(context: Context): Uri = FileProvider.getUriForFile(context, "${context.packageName}.scan", shot(context))

/** Null when the camera left nothing that can be read. */
fun takeScan(context: Context): ImageBitmap? {
    val file = shot(context)
    val bytes = runCatching { file.readBytes() }.getOrNull()
    file.delete()
    if (bytes == null || bytes.isEmpty()) return null
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    var sample = 1
    while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= LONGEST) sample *= 2
    val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val turn = when (runCatching { ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }
    return if (turn == 0) picture.asImageBitmap() else turned(picture, turn).asImageBitmap()
}

private fun turned(picture: Bitmap, degrees: Int): Bitmap =
    Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

fun turnScan(picture: ImageBitmap): ImageBitmap = turned(picture.asAndroidBitmap(), 90).asImageBitmap()

/** Cuts out what lies between the [corners], given as parts of the width and height, and makes it a rectangle. */
fun finishScan(picture: ImageBitmap, corners: List<Offset>, whiten: Boolean): JpegPage {
    val source = picture.asAndroidBitmap()
    val points = corners.map { Offset(it.x * source.width, it.y * source.height) }
    fun side(a: Int, b: Int) = hypot(points[a].x - points[b].x, points[a].y - points[b].y)
    val w = maxOf(side(0, 1), side(3, 2))
    val h = maxOf(side(0, 3), side(1, 2))
    val scale = minOf(1f, LONGEST / maxOf(w, h, 1f))
    val width = (w * scale).toInt().coerceAtLeast(1)
    val height = (h * scale).toInt().coerceAtLeast(1)
    val page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val matrix = Matrix()
    matrix.setPolyToPoly(
        points.flatMap { listOf(it.x, it.y) }.toFloatArray(), 0,
        floatArrayOf(0f, 0f, width.toFloat(), 0f, width.toFloat(), height.toFloat(), 0f, height.toFloat()), 0, 4,
    )
    Canvas(page).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    if (whiten) {
        val pixels = IntArray(width * height)
        page.getPixels(pixels, 0, width, 0, 0, width, height)
        whiten(pixels, width, height)
        page.setPixels(pixels, 0, width, 0, 0, width, height)
    }
    val out = ByteArrayOutputStream()
    page.compress(Bitmap.CompressFormat.JPEG, if (whiten) 70 else 82, out)
    page.recycle()
    return JpegPage(out.toByteArray(), width, height)
}
