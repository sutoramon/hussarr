package app.hussarr

import app.hussarr.data.HomeLayout
import app.hussarr.data.HomeSection
import app.hussarr.data.HomeSection.PHOTOS
import app.hussarr.data.HomeSection.PLAYING
import app.hussarr.data.HomeSection.SERVICES
import app.hussarr.data.HomeSection.SYSTEM
import app.hussarr.data.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private val servers = (1L..4L).map { ServerConfig(id = it, type = "SONARR", name = "$it", baseUrl = "http://host$it") }

    @Test
    fun `survives being saved`() {
        val layout = HomeLayout().move(SERVICES, -2).toggle(PHOTOS).toggle(PLAYING).moveTile(servers, 4, -3).toggleTile(2).copy(compactTiles = true)
        assertEquals(layout, HomeLayout.decode(layout.encode()))
        assertEquals(HomeLayout(), HomeLayout.decode(HomeLayout().encode()))
        listOf(null, "", "nonsense", ";;").forEach { assertEquals(HomeLayout(), HomeLayout.decode(it)) }
    }

    @Test
    fun `sections move within the list and no further`() {
        assertEquals(SERVICES, HomeLayout().move(SERVICES, -2).order.first())
        assertEquals(SERVICES, HomeLayout().move(SERVICES, -99).order.first())
        assertEquals(HomeSection.entries.size, HomeLayout().move(SERVICES, 3).order.toSet().size)
        assertFalse(SERVICES in HomeLayout().toggle(SERVICES).sections)
        assertFalse(HomeLayout().shows(PHOTOS))
    }

    @Test
    fun `what a later version adds comes at its usual place`() {
        val old = HomeLayout.decode("SERVICES,PLAYING,REMOVED_SECTION,HISTORY;PLAYING;;;false")
        assertEquals(HomeSection.entries.toSet(), old.order.toSet())
        assertEquals(old.order.indexOf(SERVICES) + 1, old.order.indexOf(SYSTEM))
        assertTrue(old.order.indexOf(SERVICES) < old.order.indexOf(PLAYING))
        assertEquals(setOf(PLAYING, SYSTEM, PHOTOS), old.hidden)
    }

    @Test
    fun `new servers come after the arranged ones`() {
        val layout = HomeLayout().moveTile(servers.take(3), 3, -2)
        assertEquals(listOf(3L, 1L, 2L, 4L), layout.arrange(servers).map { it.id })
        // A deleted server leaves no gap.
        assertEquals(listOf(1L, 2L, 4L), layout.arrange(servers.filter { it.id != 3L }).map { it.id })
    }
}
