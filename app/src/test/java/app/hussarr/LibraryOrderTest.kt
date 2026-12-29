package app.hussarr

import app.hussarr.net.ArrAbout
import app.hussarr.net.ArrItem
import app.hussarr.net.MediaFile
import app.hussarr.ui.library.LibraryFilter
import app.hussarr.ui.library.LibrarySort
import app.hussarr.ui.library.arranged
import app.hussarr.ui.library.resolutionLabel
import app.hussarr.ui.library.sameCollection
import app.hussarr.ui.library.similarTo
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryOrderTest {
    private fun item(title: String, year: Int, monitored: Boolean = true, files: Int = 1) = ArrItem(
        year.toLong(), title, title.lowercase(), year, "", monitored, 0.0, "", "", "", 0, "", 0, files, 1,
    )

    private val items = listOf(item("Beta", 2001), item("alpha", 2003, files = 0), item("Gamma", 2002, monitored = false, files = 0))

    private fun titles(query: String, filter: LibraryFilter, sort: LibrarySort) = items.arranged(query, filter, sort).map { it.title }

    @Test
    fun `filters, search and order combine`() {
        assertEquals(listOf("alpha", "Beta", "Gamma"), titles("", LibraryFilter.ALL, LibrarySort.TITLE))
        assertEquals(listOf("alpha", "Gamma", "Beta"), titles("", LibraryFilter.ALL, LibrarySort.YEAR))
        assertEquals(listOf("alpha"), titles("", LibraryFilter.MISSING, LibrarySort.TITLE))
        assertEquals(listOf("Gamma"), titles(" GAM ", LibraryFilter.UNMONITORED, LibrarySort.TITLE))
    }

    @Test
    fun `collections and similar titles come from the library`() {
        fun movie(id: Long, rating: Double, collection: String, vararg genres: String) =
            item("M$id", id.toInt()).copy(rating = rating, about = ArrAbout(genres = genres.toList(), collection = collection))
        val me = movie(1, 5.0, "Saga", "Drama", "Crime")
        val all = listOf(me, movie(3, 9.0, "Saga", "Drama", "Crime"), movie(2, 5.0, "Saga"), movie(4, 6.0, "", "Drama", "Crime"), movie(5, 8.0, "", "Crime", "Drama"), movie(6, 9.9, "", "Drama"))
        assertEquals(listOf("M2", "M3"), all.sameCollection(me).map { it.title })
        assertEquals(listOf("M5", "M4"), all.similarTo(me).map { it.title })
        assertEquals(listOf("M6", "M5", "M4", "M3", "M1"), all.arranged("", LibraryFilter.ALL, LibrarySort.YEAR, "Drama").map { it.title })
    }

    @Test
    fun `resolution is judged by width as well`() {
        val file = MediaFile(1, "", 0, "", "", "1920x800", "", "", "", "", emptyList(), emptyList(), "")
        assertEquals("1080p", file.resolutionLabel())
        assertEquals("4K", file.copy(resolution = "3840x1600").resolutionLabel())
        assertEquals(null, file.copy(resolution = "").resolutionLabel())
    }
}
