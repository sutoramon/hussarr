package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.MediaServerClient
import app.hussarr.net.SabClient
import app.hussarr.net.SpeedLimits
import app.hussarr.ui.Destination
import app.hussarr.ui.targets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTest {
    private val all = ServerType.entries.toSet()

    @Test
    fun `the first link of a shared text is found`() {
        assertEquals("https://example.org/a?b=1", Shared.link("A title\nhttps://example.org/a?b=1 more"))
        assertEquals("magnet:?xt=urn:btih:abc&dn=x", Shared.link("magnet:?xt=urn:btih:abc&dn=x"))
        assertNull(Shared.link("no link here"))
    }

    @Test
    fun `links go to the downloads`() {
        val link = Shared(emptyList(), "text/plain", "magnet:?x")
        assertEquals(listOf(Destination.DOWNLOADS), targets(link, all))
        assertEquals(emptyList<Destination>(), targets(link, setOf(ServerType.IMMICH)))
    }

    @Test
    fun `sabnzbd takes limits in kilobytes and the default category as a star`() {
        val server = FakeServer { call ->
            when (call.query["mode"]) {
                "queue" -> json("""{"queue":{"speedlimit":"50","speedlimit_abs":"5242880","slots":[]}}""")
                "get_cats" -> json("""{"categories":["*","movies","tv"]}""")
                else -> json("""{"status":true}""")
            }
        }
        val client = SabClient(server.config(ServerType.SABNZBD))
        assertEquals(SpeedLimits(5242880, null), client.limits())
        assertEquals(listOf("movies", "tv"), client.categories())
        client.setLimits(SpeedLimits(1048576, null))
        assertEquals("1024K", server.calls.last().query["value"])
        client.setCategory("id1", "")
        assertEquals("*", server.calls.last().query["value2"])
        client.addFile("a.nzb", byteArrayOf(1), "")
        assertEquals("addfile", server.calls.last().query["mode"])
        assertFalse("cat" in server.calls.last().query)
        assertTrue(server.calls.last().body.contains("name=\"nzbfile\"; filename=\"a.nzb\""))
    }

    @Test
    fun `playback is paused, resumed and stopped`() {
        val server = FakeServer { call ->
            if (call.method == "GET") {
                json(
                    """[{"Id":"s1","SupportsRemoteControl":true,"NowPlayingItem":{"Name":"A"},"PlayState":{"IsPaused":false}},
                       {"Id":"s2","NowPlayingItem":{"Name":"B"}}]""",
                )
            } else {
                status(204)
            }
        }
        val client = MediaServerClient(server.config(ServerType.EMBY))
        assertEquals(listOf(true, false), client.playing().map { it.controllable })
        client.setPaused("s1", true)
        client.setPaused("s1", false)
        client.stop("s1")
        assertEquals(listOf("Pause", "Unpause", "Stop").map { "/emby/Sessions/s1/Playing/$it" }, server.calls.takeLast(3).map { it.path })
    }
}
