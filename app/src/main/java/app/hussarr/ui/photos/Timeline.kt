package app.hussarr.ui.photos

import app.hussarr.net.Photo
import app.hussarr.net.PhotoAlbum
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PhotoMemory
import app.hussarr.net.PhotoMonth
import app.hussarr.net.PhotoScope
import app.hussarr.ui.common.UiText
import java.time.LocalDate

/** Where the photos of a page come from. */
sealed interface PhotoSource {
    data object Library : PhotoSource
    data class Album(val album: PhotoAlbum) : PhotoSource
    data object Archive : PhotoSource
    data object Trash : PhotoSource
    data class Memory(val memory: PhotoMemory) : PhotoSource
    data class Search(val filter: PhotoFilter) : PhotoSource

    val scope: PhotoScope
        get() = when (this) {
            is Album -> PhotoScope(albumId = album.id)
            Archive -> PhotoScope(archive = true)
            Trash -> PhotoScope(trash = true)
            else -> PhotoScope()
        }
}

/**
 * The photos of one page, by month. For the library and albums only the size of every month is known
 * at first, and photos arrive month by month; so a position in the whole list is valid before its
 * photo is. Search results grow at the end instead, while [next] is set.
 */
data class Timeline(
    val source: PhotoSource = PhotoSource.Library,
    /** Null until loaded. A single month without a key means that the order is not by date. */
    val months: List<PhotoMonth>? = null,
    val photos: Map<String, List<Photo>> = emptyMap(),
    val failed: Set<String> = emptySet(),
    val error: UiText? = null,
    val next: String? = null,
    /** All results of a search, when the server counts them. */
    val matches: Int? = null,
) {
    val total: Int by lazy { months.orEmpty().sumOf { it.count } }

    /** Index of the first photo of each month within the whole list. */
    private val starts: List<Int> by lazy { months.orEmpty().runningFold(0) { sum, m -> sum + m.count } }

    fun monthAt(index: Int): PhotoMonth? {
        val months = months ?: return null
        val found = starts.binarySearch(index)
        return months.getOrNull(if (found >= 0) found else -found - 2)
    }

    fun photoAt(index: Int): Photo? {
        val month = monthAt(index) ?: return null
        return photos[month.key]?.getOrNull(index - startOf(month))
    }

    fun startOf(month: PhotoMonth): Int = starts[months!!.indexOf(month)]

    /** The same page after photos left it. */
    fun without(ids: Set<String>): Timeline {
        val left = photos.mapValues { (_, list) -> list.filter { it.id !in ids } }
        val gone = photos.mapValues { (key, list) -> list.size - left.getValue(key).size }
        if (gone.values.all { it == 0 }) return this
        return copy(
            months = months?.map { m -> m.copy(count = m.count - (gone[m.key] ?: 0)) }?.filter { it.count > 0 },
            photos = left.filterValues { it.isNotEmpty() },
            matches = matches?.minus(gone.values.sum()),
        )
    }

    fun change(ids: Set<String>, edit: (Photo) -> Photo): Timeline =
        copy(photos = photos.mapValues { (_, list) -> if (list.none { it.id in ids }) list else list.map { if (it.id in ids) edit(it) else it } })

    companion object {
        /** A page whose photos are all known. */
        fun of(source: PhotoSource, photos: List<Photo>, byDate: Boolean, next: String? = null, matches: Int? = null): Timeline {
            val groups = photos.groupBy { p ->
                if (byDate) p.takenAt?.toLocalDate()?.withDayOfMonth(1)?.toString() ?: LocalDate.ofEpochDay(0).toString() else ""
            }
            return Timeline(source, groups.map { (key, list) -> PhotoMonth(key, list.size) }, groups, next = next, matches = matches)
        }
    }
}
