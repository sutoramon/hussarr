package app.hussarr.demo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import app.hussarr.R
import java.io.ByteArrayOutputStream
import kotlin.math.sin
import kotlin.random.Random

/** Draws the pictures of the demo, so the app needs no real photos or posters. */
class DemoMedia(private val context: Context) : DemoPictures {
    override fun video(): ByteArray = context.resources.openRawResource(R.raw.demo_video).use { it.readBytes() }

    override fun landscape(seed: Int, width: Int, height: Int): ByteArray = jpeg(width, height) { canvas ->
        val random = Random(seed * 7919 + 13)
        val w = width.toFloat()
        val h = height.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val sky = SKIES[random.nextInt(SKIES.size)]
        val night = sky.first == NIGHT
        paint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.65f, hsv(sky.first, if (night) 0.7f else 0.5f, if (night) 0.25f else 0.85f),
            hsv(sky.second, if (night) 0.5f else 0.25f, if (night) 0.5f else 0.98f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        val size = minOf(w, h)
        val x = w * (0.15f + 0.7f * random.nextFloat())
        val y = h * (0.15f + 0.3f * random.nextFloat())
        paint.color = Color.argb(64, 255, 255, 255)
        canvas.drawCircle(x, y, size * 0.13f, paint)
        paint.color = Color.rgb(255, 246, 221)
        canvas.drawCircle(x, y, size * 0.075f, paint)

        val sea = random.nextInt(3) == 0
        val hue = if (sea) 205f else HILLS[random.nextInt(HILLS.size)]
        repeat(4) { k ->
            val base = h * (0.5f + 0.13f * k)
            val height1 = if (sea) h * 0.008f else h * (0.10f - 0.02f * k)
            val phase = random.nextFloat() * 6
            val waves = 1.2f + random.nextFloat() * 1.8f
            val path = Path().apply {
                moveTo(0f, h)
                for (i in 0..60) {
                    val t = i / 60f
                    lineTo(w * t, base - height1 * (sin(phase + t * waves * 3.1f) + 0.45f * sin(phase * 2 + t * waves * 7f)))
                }
                lineTo(w, h)
                close()
            }
            paint.color = hsv(hue, 0.28f + 0.12f * k, (0.72f - 0.15f * k) * if (night) 0.5f else 1f)
            canvas.drawPath(path, paint)
        }
    }

    override fun face(seed: Int): ByteArray = jpeg(240, 240) { canvas ->
        val hue = seed * 67f % 360
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(hsv(hue, 0.35f, 0.85f))
        paint.color = hsv(hue, 0.6f, 0.45f)
        canvas.drawOval(40f, 160f, 200f, 320f, paint)
        paint.color = Color.rgb(244, 214, 188)
        canvas.drawCircle(120f, 105f, 46f, paint)
    }

    private fun jpeg(width: Int, height: Int, draw: (Canvas) -> Unit): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap))
            return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun hsv(hue: Float, saturation: Float, value: Float) = Color.HSVToColor(floatArrayOf(hue, saturation, value))

    private companion object {
        const val NIGHT = 225f
        val SKIES = listOf(205f to 210f, 18f to 45f, 265f to 20f, 190f to 50f, NIGHT to 235f, 35f to 350f)
        val HILLS = listOf(150f, 95f, 215f, 30f)
    }
}
