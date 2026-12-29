package app.hussarr

import app.hussarr.data.PhotoLayout
import app.hussarr.net.Photo
import app.hussarr.net.PhotoMonth
import app.hussarr.ui.photos.PHOTO_GAP
import app.hussarr.ui.photos.PhotoRow
import app.hussarr.ui.photos.PhotoSource
import app.hussarr.ui.photos.Timeline
import app.hussarr.ui.photos.photoRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class PhotoRowsTest {
    private val december = PhotoMonth("2026-12-01", 7)
    private val november = PhotoMonth("2026-11-01", 5)
    private val ratios = listOf(1.33f, 0.75f, 1.78f, 1f, 5f, 0.2f, 1.33f)
    private val photos = ratios.mapIndexed { i, r -> Photo("$i", false, 0, false, LocalDateTime.of(2026, 12, 24 - i / 3, 10, 0), "", r) }
    private val timeline = Timeline(months = listOf(december, november), photos = mapOf(december.key to photos))

    /** Every photo is in exactly one row, whatever the layout. */
    @Test
    fun `no layout loses a photo`() {
        for (layout in PhotoLayout.entries) for (byDay in listOf(false, true)) for (width in listOf(320f, 411f, 900f)) {
            val rows = photoRows(timeline, layout, byDay, width)
            val positions = rows.flatMap { row ->
                when (row) {
                    is PhotoRow.Strip -> row.widths.indices.map { row.start + it }
                    is PhotoRow.Entry -> listOf(row.start)
                    else -> emptyList()
                }
            }
            assertEquals("$layout $byDay $width", (0 until 12).toList(), positions)
            assertEquals("keys are unique", rows.size, rows.map { it.key }.toSet().size)
            rows.filterIsInstance<PhotoRow.Strip>().forEach { r ->
                assertTrue("$layout fits", r.widths.sum() + PHOTO_GAP * (r.widths.size - 1) <= width + 0.5f)
            }
        }
    }

    @Test
    fun `days have titles once their month is loaded`() {
        val days = photoRows(timeline, PhotoLayout.MEDIUM, true, 400f).filterIsInstance<PhotoRow.DayTitle>()
        assertEquals(listOf(24, 23, 22), days.map { it.day.dayOfMonth })
        assertEquals(listOf(0, 3, 6), days.map { it.start })
    }

    @Test
    fun `full mosaic rows reach the edge`() {
        val rows = photoRows(timeline, PhotoLayout.MOSAIC, false, 400f).filterIsInstance<PhotoRow.Strip>()
        assertEquals(400f, rows.first().run { widths.sum() + PHOTO_GAP * (widths.size - 1) }, 0.5f)
    }

    @Test
    fun `ranked results have no titles, others are sorted into months`() {
        val source = PhotoSource.Library
        assertTrue(photoRows(Timeline.of(source, photos, byDate = false), PhotoLayout.LARGE, true, 400f).all { it is PhotoRow.Strip })
        val byDate = Timeline.of(source, photos + photos.first().copy(id = "x", takenAt = null), byDate = true, next = "n")
        assertEquals(listOf(7, 1), byDate.months!!.map { it.count })
        assertEquals("x", byDate.photoAt(7)?.id)
    }
}
