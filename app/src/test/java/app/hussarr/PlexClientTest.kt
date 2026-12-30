package app.hussarr

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.demo.DemoServer
import app.hussarr.net.ApiException
import app.hussarr.net.PlexClient
import app.hussarr.net.ServiceInfo
import app.hussarr.net.probe
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexClientTest {
    private val sessions = """{"MediaContainer":{"size":3,"Metadata":[
        {"type":"episode","title":"Pilot","grandparentTitle":"Show","parentIndex":1,"index":2,"duration":1000,"viewOffset":250,"User":{"title":"Anna"},"Player":{"title":"TV","state":"paused"},"Session":{"id":"s1"}},
        {"type":"movie","title":"Film","year":2020,"User":{"title":"Bence"},"Player":{"title":"","product":"Plex Web","state":"playing"},"Session":{"id":"s2"}},
        {"type":"track","title":"Song","grandparentTitle":"Band","User":{"title":"Cili"},"Player":{"title":"Phone","state":"playing"}}]}}"""

    private fun plex(terminate: Int = 200, sessionsCode: Int = 200) = FakeServer { c ->
        when (c.path) {
            "/" -> json("""{"MediaContainer":{"version":"1.43.0.10492-121068a07","friendlyName":"Tower"}}""")
            "/library/sections" -> json("""{"MediaContainer":{"Directory":[{"key":"1","type":"movie","title":"Movies"},{"key":"4","type":"show","title":"Shows"}]}}""")
            "/library/sections/1/all" -> json("""{"MediaContainer":{"size":1,"totalSize":412,"Metadata":[{"ratingKey":"7","type":"movie","title":"Film","year":2020,"thumb":"/library/metadata/7/thumb/1","duration":5400000,"audienceRating":7.5}]}}""")
            "/library/sections/4/all" -> json("""{"MediaContainer":{"size":0}}""")
            "/status/sessions" -> if (sessionsCode == 200) json(sessions) else status(sessionsCode)
            "/status/sessions/terminate" -> status(terminate)
            "/hubs/search" -> json("""{"MediaContainer":{"Hub":[{"type":"actor","Directory":[{"tag":"Somebody","type":"tag"}]},{"type":"show","Metadata":[{"ratingKey":"9","type":"show","title":"Show","leafCount":10}]},
                {"type":"movie","Metadata":[{"ratingKey":"7","type":"movie","title":"Film"},{"ratingKey":"7","type":"movie","title":"Film"}]},{"type":"episode"}]}}""")
            "/photo/:/transcode" -> status(500)
            "/library/metadata/7/thumb/1" -> MockResponse().setBody("jpg")
            else -> status(404)
        }
    }

    private fun FakeServer.client(id: Long = 1) = PlexClient(config(ServerType.PLEX).copy(id = id))

    @Test
    fun `libraries come with their newest items`() {
        val server = plex()
        val home = server.client().home()
        assertEquals("Tower", home.name)
        assertEquals(listOf(412, 0), home.libraries.map { it.total })
        val film = home.libraries[0].newest.single()
        assertEquals(listOf(90, 7.5, 2020), listOf(film.minutes, film.rating, film.year))
        assertEquals("addedAt:desc", server.calls.first { it.path.endsWith("/1/all") }.query["sort"])
        // The token is never part of an address.
        assertTrue(server.calls.none { "key" in it.query.values })
        assertEquals("key", server.web.takeRequest().getHeader("X-Plex-Token"))
        assertEquals(ServiceInfo.Version("1.43.0.10492"), runBlocking { probe(server.config(ServerType.PLEX)) }.getOrThrow())
    }

    @Test
    fun `what is playing can be stopped but not paused`() {
        val server = plex()
        val (show, film, song) = server.client().playing()!!
        assertEquals(listOf("Show", "S01E02  Pilot", "Anna", "TV", true), listOf(show.title, show.detail, show.user, show.device, show.paused))
        assertEquals(0.25f, show.progress)
        assertEquals("Plex Web" to "2020", film.device to film.detail)
        assertEquals("Song" to "Band", song.title to song.detail)
        assertTrue(show.controllable && !show.pausable && !song.controllable)
        server.client().stop("s1", "bye")
        val call = server.calls.last()
        assertEquals(listOf("POST", "s1", "bye"), listOf(call.method, call.query["sessionId"], call.query["reason"]))
    }

    @Test
    fun `a server that may not stop anybody loses the button`() {
        val client = plex(terminate = 401).client(id = 77)
        assertTrue(client.playing()!!.first().controllable)
        assertThrows(ApiException.NotOffered::class.java) { client.stop("s1", "") }
        assertFalse(client.playing()!!.first().controllable)
    }

    @Test
    fun `without the owner's token the libraries remain`() {
        val home = plex(sessionsCode = 403).client().home()
        assertNull(home.playing)
        assertEquals(2, home.libraries.size)
    }

    @Test
    fun `search finds titles only once, and posters fall back to the original`() {
        val client = plex().client()
        assertEquals(listOf("9", "7"), client.search("x").map { it.id })
        assertEquals("jpg", String(client.poster("/library/metadata/7/thumb/1")))
    }

    @Test
    fun `the demo has a Plex server`() {
        val config: ServerConfig = DemoServer.servers().first { it.type == "PLEX" }
        val client = PlexClient(config)
        val home = client.home()
        assertEquals(3, home.libraries.size)
        assertTrue(client.search(home.libraries[0].newest[0].title).isNotEmpty())
        client.stop(home.playing!!.single().id, "")
        assertTrue(client.playing()!!.isEmpty())
    }
}
