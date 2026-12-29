package app.hussarr

import app.hussarr.ui.documents.JpegPage
import app.hussarr.ui.documents.jpegPdf
import app.hussarr.ui.documents.whiten
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanTest {
    /** Lines of writing on paper that gets darker towards the right. */
    private fun page(width: Int, height: Int) = IntArray(width * height) { i ->
        val x = i % width
        val paper = 240 - 150 * x / width
        val v = if (isInk(x, i / width)) paper / 5 else paper
        (255 shl 24) or (v shl 16) or (v shl 8) or v * 9 / 10
    }

    private fun isInk(x: Int, y: Int) = y % 24 in 0..2 && x % 9 < 6

    @Test
    fun `a shadow on the paper disappears`() {
        val pixels = page(600, 800)
        whiten(pixels, 600, 800)
        fun at(x: Int, y: Int) = pixels[y * 600 + x] and 255
        for (y in 12 until 790 step 24) for (x in 5 until 600 step 45) assertTrue("paper at $x,$y is ${at(x, y)}", at(x, y) > 235)
        for (y in 25 until 790 step 24) for (x in 1 until 590 step 45) assertTrue("ink at $x,$y is ${at(x, y)}", at(x, y) < 60)
    }

    @Test
    fun `the pdf points to all of its parts`() {
        val jpeg = ByteArray(300) { it.toByte() }
        val pdf = jpegPdf(listOf(JpegPage(jpeg, 600, 800), JpegPage(jpeg, 600, 800)))
        val text = String(pdf, Charsets.ISO_8859_1)
        val table = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("xref\n0 9\n", table))
        text.substring(table).lines().drop(3).take(8).forEachIndexed { i, line ->
            assertEquals(20, line.length + 1)
            assertTrue(text.startsWith("${i + 1} 0 obj\n", line.take(10).toInt()))
        }
        assertTrue("/Count 2" in text)
    }
}
