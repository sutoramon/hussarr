package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.JobState
import app.hussarr.net.QbClient
import app.hussarr.net.SpeedLimits
import app.hussarr.net.Speeds
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QbClientTest {
    private var session = 0

    /** Like the real server: parameters only from the POST body, 403 without a valid session. */
    private fun qbittorrent(version: Int) = FakeServer { call ->
        val action = call.path.substringAfter("/api/v2/")
        val current = if (version >= 5) listOf("stop", "start") else listOf("pause", "resume")
        when {
            action == "auth/login" -> MockResponse().setBody("Ok.").addHeader("Set-Cookie", "SID=${++session}; HttpOnly; path=/")
            call.cookie != "SID=$session" -> status(403)
            action == "transfer/info" -> json("""{"dl_info_speed":2048,"up_info_speed":1024}""")
            action == "torrents/info" ->
                json("""[{"hash":"abc","infohash_v1":"zzz","name":"T","progress":0.5,"state":"stoppedDL","dlspeed":1,"eta":60}]""")
            action.substringAfter("torrents/") in current + "delete" ->
                status(if ("hashes=abc" in call.body) 200 else 400)
            else -> status(404)
        }
    }

    @Test
    fun `speeds and torrents are read`() {
        val client = QbClient(qbittorrent(5).config(ServerType.QBITTORRENT))
        assertEquals(Speeds(2048, 1024), client.transfer())
        val torrent = client.torrents().single()
        assertEquals("abc", torrent.id)
        assertEquals(JobState.STOPPED, torrent.state)
        assertTrue(torrent.stopped)
    }

    @Test
    fun `controls work on version 5`() {
        val server = qbittorrent(5)
        QbClient(server.config(ServerType.QBITTORRENT)).run { stop("abc"); start("abc"); delete("abc", true) }
        assertTrue(server.calls.last().body.contains("deleteFiles=true"))
    }

    @Test
    fun `controls fall back on version 4`() {
        val server = qbittorrent(4)
        QbClient(server.config(ServerType.QBITTORRENT)).run { stop("abc"); start("abc") }
        assertEquals("/api/v2/torrents/resume", server.calls.last().path)
    }

    @Test
    fun `one login is reused and renewed when it expires`() {
        val server = qbittorrent(5)
        val config = server.config(ServerType.QBITTORRENT)
        repeat(3) { QbClient(config).transfer() }
        assertEquals(1, server.calls.count { it.path.endsWith("login") })
        session = 50
        QbClient(config).transfer()
        assertEquals(2, server.calls.count { it.path.endsWith("login") })
    }

    @Test
    fun `links are added and a refusal is reported`() {
        var answer = "Ok."
        val server = FakeServer { call -> if (call.path.endsWith("login")) json("Ok.") else json(answer) }
        val client = QbClient(server.config(ServerType.QBITTORRENT))
        client.add("magnet:?xt=1&dn=a b")
        assertEquals("urls=magnet%3A%3Fxt%3D1%26dn%3Da%20b", server.calls.last().body)
        answer = "Fails."
        assertThrows(ApiException.Rejected::class.java) { client.add("x") }
    }

    @Test
    fun `wrong password is reported as such`() {
        val server = FakeServer { json("Fails.") }
        assertThrows(ApiException.Unauthorized::class.java) {
            QbClient(server.config(ServerType.QBITTORRENT)).transfer()
        }
    }

    @Test
    fun `limits and categories are read and changed`() {
        val server = FakeServer { call ->
            when (call.path.substringAfter("/api/v2/")) {
                "transfer/downloadLimit" -> json("1048576")
                "transfer/uploadLimit" -> json("-1")
                "torrents/categories" -> json("""{"movies":{"name":"movies"},"Books":{"name":"Books"}}""")
                else -> json("Ok.")
            }
        }
        val client = QbClient(server.config(ServerType.QBITTORRENT))
        assertEquals(SpeedLimits(1048576, 0), client.limits())
        assertEquals(listOf("Books", "movies"), client.categories())
        client.setCategory("abc", "")
        assertEquals("hashes=abc&category=", server.calls.last().body)
        client.setLimits(SpeedLimits(2048, 0))
        assertEquals(listOf("limit=2048", "limit=0"), server.calls.takeLast(2).map { it.body })
        client.addFile("a.torrent", byteArrayOf(1, 2), "movies")
        assertTrue(server.calls.last().body.contains("name=\"torrents\"; filename=\"a.torrent\""))
        assertTrue(server.calls.last().body.contains("movies"))
    }
}
