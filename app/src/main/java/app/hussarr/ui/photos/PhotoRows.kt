package app.hussarr.ui.photos

import app.hussarr.data.PhotoLayout
import app.hussarr.net.Photo
import app.hussarr.net.PhotoMonth
import java.time.LocalDate

/** One line of a page of photos. [start] is the position of its first photo within the whole list. */
sealed interface PhotoRow {
    val key: String
    val start: Int

    data class MonthTitle(override val key: String, override val start: Int, val month: PhotoMonth) : PhotoRow

    data class DayTitle(override val key: String, override val start: Int, val day: LocalDate, val count: Int) : PhotoRow

    /** Photos side by side. Their [widths] and the [height] are in dp. */
    data class Strip(override val key: String, override val start: Int, val month: PhotoMonth, val widths: List<Float>, val height: Float) : PhotoRow

    data class Entry(override val key: String, override val start: Int, val month: PhotoMonth) : PhotoRow
}

const val PHOTO_GAP = 2f

/**
 * Splits photos into the rows of a list that is [width] dp wide. Months that are not loaded yet get
 * as many empty places as they have photos, so the list has its final length from the start.
 */
fun photoRows(timeline: Timeline, layout: PhotoLayout, byDay: Boolean, width: Float): List<PhotoRow> {
    val rows = mutableListOf<PhotoRow>()
    var position = 0
    timeline.months.orEmpty().forEach { month ->
        if (month.key.isNotEmpty()) rows += PhotoRow.MonthTitle("month-${month.key}", position, month)
        val photos = timeline.photos[month.key]
        val groups = if (byDay && photos != null && month.key.isNotEmpty()) days(photos) else listOf(null to month.count)
        var offset = 0
        groups.forEach { (day, count) ->
            if (day != null) rows += PhotoRow.DayTitle("day-${month.key}-$offset", position + offset, day, count)
            rows += strips(month, position, offset, count, photos, layout, width)
            offset += count
        }
        position += month.count
    }
    return rows
}

/** Consecutive photos of the same day, with how many there are. */
private fun days(photos: List<Photo>): List<Pair<LocalDate?, Int>> {
    val groups = mutableListOf<Pair<LocalDate?, Int>>()
    photos.forEach { p ->
        val day = p.takenAt?.toLocalDate()
        val last = groups.lastOrNull()
        if (last != null && last.first == day) groups[groups.lastIndex] = day to last.second + 1 else groups += day to 1
    }
    return groups
}

private fun strips(
    month: PhotoMonth, monthStart: Int, offset: Int, count: Int, photos: List<Photo>?, layout: PhotoLayout, width: Float,
): List<PhotoRow> {
    fun key(i: Int) = "${month.key}-$i"
    val range = offset until offset + count
    if (layout == PhotoLayout.LIST) return range.map { PhotoRow.Entry(key(it), monthStart + it, month) }
    if (layout == PhotoLayout.MOSAIC) return mosaic(range, photos, width) { from, widths, height ->
        PhotoRow.Strip(key(from), monthStart + from, month, widths, height)
    }
    val side = when (layout) {
        PhotoLayout.SMALL -> 62f
        PhotoLayout.LARGE -> 170f
        else -> 92f
    }
    val columns = ((width + PHOTO_GAP) / (side + PHOTO_GAP)).toInt().coerceAtLeast(2)
    val cell = (width - PHOTO_GAP * (columns - 1)) / columns
    return range.chunked(columns).map { PhotoRow.Strip(key(it.first()), monthStart + it.first(), month, List(it.size) { cell }, cell) }
}

/** Whole photos in rows that fill the width, each row with its own height. */
private fun mosaic(range: IntRange, photos: List<Photo>?, width: Float, row: (Int, List<Float>, Float) -> PhotoRow): List<PhotoRow> {
    val target = (width / 3).coerceIn(110f, 190f)
    val rows = mutableListOf<PhotoRow>()
    var from = range.first
    val ratios = mutableListOf<Float>()
    fun space() = width - PHOTO_GAP * (ratios.size - 1)
    fun close(height: Float) {
        rows += row(from, ratios.map { it * height }, height)
        from += ratios.size
        ratios.clear()
    }
    range.forEach { i ->
        // Panoramas and long screenshots are cropped a little, or they would spoil their row.
        ratios += (photos?.getOrNull(i)?.ratio ?: 1f).coerceIn(0.55f, 2.4f)
        if (ratios.sum() * target >= space()) close(space() / ratios.sum())
    }
    // The last row is as high as the others, or fills the width when it is nearly full.
    if (ratios.isNotEmpty()) close((space() / ratios.sum()).takeIf { it <= target * 1.3f } ?: target)
    return rows
}
