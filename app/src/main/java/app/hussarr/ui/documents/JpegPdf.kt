package app.hussarr.ui.documents

import java.io.ByteArrayOutputStream

class JpegPage(val jpeg: ByteArray, val width: Int, val height: Int)

/**
 * A PDF with one picture on each page. The JPEGs go in as they are; Android's own PdfDocument would
 * unpack them and make files that are many times larger.
 */
fun jpegPdf(pages: List<JpegPage>): ByteArray {
    val out = ByteArrayOutputStream()
    val offsets = mutableListOf<Int>()
    fun write(text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))
    fun begin() {
        offsets += out.size()
        write("${offsets.size} 0 obj\n")
    }
    write("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
    begin()
    write("<</Type/Catalog/Pages 2 0 R>>\nendobj\n")
    begin()
    // Every page takes three objects: the page, what it draws, and the picture.
    val kids = pages.indices.joinToString(" ") { "${3 + it * 3} 0 R" }
    write("<</Type/Pages/Count ${pages.size}/Kids[$kids]>>\nendobj\n")
    pages.forEachIndexed { i, page ->
        val first = 3 + i * 3
        // As large as A4 on its longer side, in points.
        val scale = 842f / maxOf(page.width, page.height)
        val w = (page.width * scale).toInt()
        val h = (page.height * scale).toInt()
        begin()
        write("<</Type/Page/Parent 2 0 R/MediaBox[0 0 $w $h]/Contents ${first + 1} 0 R/Resources<</XObject<</P ${first + 2} 0 R>>>>>>\nendobj\n")
        val draw = "q $w 0 0 $h 0 0 cm /P Do Q"
        begin()
        write("<</Length ${draw.length}>>\nstream\n$draw\nendstream\nendobj\n")
        begin()
        write(
            "<</Type/XObject/Subtype/Image/Width ${page.width}/Height ${page.height}/ColorSpace/DeviceRGB/BitsPerComponent 8" +
                "/Filter/DCTDecode/Length ${page.jpeg.size}>>\nstream\n",
        )
        out.write(page.jpeg)
        write("\nendstream\nendobj\n")
    }
    val table = out.size()
    write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
    offsets.forEach { write("%010d 00000 n \n".format(java.util.Locale.ROOT, it)) }
    write("trailer\n<</Size ${offsets.size + 1}/Root 1 0 R>>\nstartxref\n$table\n%%EOF\n")
    return out.toByteArray()
}

/**
 * Makes paper white and writing dark, in place, also where a shadow lies on the page. Every small
 * area is compared with its own brightest spot, which is the paper.
 */
fun whiten(pixels: IntArray, width: Int, height: Int) {
    val cell = maxOf(8, maxOf(width, height) / 60)
    val columns = (width + cell - 1) / cell
    val rows = (height + cell - 1) / cell
    fun light(p: Int) = (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 151 + (p and 255) * 28) shr 8
    val paper = IntArray(columns * rows)
    // Not the very brightest, which may be a reflection: nine tenths of a cell are darker.
    val counts = IntArray(256)
    for (r in 0 until rows) for (c in 0 until columns) {
        counts.fill(0)
        var n = 0
        for (y in r * cell until minOf(height, (r + 1) * cell)) for (x in c * cell until minOf(width, (c + 1) * cell)) {
            counts[light(pixels[y * width + x])]++
            n++
        }
        var above = 0
        var level = 255
        while (level > 0 && above + counts[level] < n / 10 + 1) above += counts[level--]
        paper[r * columns + c] = level
    }
    // A cell inside a dark picture or a thick letter has no paper of its own and asks its neighbours.
    val smooth = IntArray(paper.size) { i ->
        val r = i / columns
        val c = i % columns
        var best = 0
        for (y in maxOf(0, r - 1)..minOf(rows - 1, r + 1)) for (x in maxOf(0, c - 1)..minOf(columns - 1, c + 1)) best = maxOf(best, paper[y * columns + x])
        maxOf(best, 48)
    }
    for (y in 0 until height) {
        val fy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, rows - 1f)
        val r = fy.toInt()
        val below = minOf(rows - 1, r + 1)
        val dy = fy - r
        for (x in 0 until width) {
            val fx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, columns - 1f)
            val c = fx.toInt()
            val right = minOf(columns - 1, c + 1)
            val dx = fx - c
            val top = smooth[r * columns + c] * (1 - dx) + smooth[r * columns + right] * dx
            val bottom = smooth[below * columns + c] * (1 - dx) + smooth[below * columns + right] * dx
            val white = top * (1 - dy) + bottom * dy
            val i = y * width + x
            // From 85 percent of the paper on, everything is white.
            val v = ((light(pixels[i]) / white - 0.25f) / 0.6f * 255).toInt().coerceIn(0, 255)
            pixels[i] = (255 shl 24) or (v shl 16) or (v shl 8) or v
        }
    }
}
