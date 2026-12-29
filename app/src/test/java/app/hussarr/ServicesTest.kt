package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.BazarrClient
import app.hussarr.net.JobState
import app.hussarr.net.MediaServerClient
import app.hussarr.net.ProwlarrClient
import app.hussarr.net.Routes
import app.hussarr.net.SabClient
import app.hussarr.net.SeerrClient
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServicesTest {
    @Test
    fun `second address steps in, and the first gets another chance on a new network`() {
        val home = FakeServer { json("""{"version":"home"}""") }
        val away = FakeServer { json("""{"version":"away"}""") }
        val homeUrl = home.config(ServerType.SONARR).baseUrl
        val config = home.config(ServerType.SONARR).copy(altUrl = away.config(ServerType.SONARR).baseUrl)
        assertEquals("home", ArrClient(config).version())

        val gone = config.copy(baseUrl = "http://localhost:1")
        repeat(2) { assertEquals("away", ArrClient(gone).version()) }

        away.web.shutdown()
        assertEquals("home", ArrClient(gone.copy(baseUrl = homeUrl)).version())
        Routes.reset()
        assertThrows(ApiException.Unreachable::class.java) { ArrClient(gone).version() }
    }

    @Test
    fun `a request that may have arrived is not repeated at the second address`() {
        val home = FakeServer { json("").setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) }
        val away = FakeServer { json("{}") }
        val config = home.config(ServerType.SONARR).copy(altUrl = away.config(ServerType.SONARR).baseUrl)
        assertThrows(ApiException.Unreachable::class.java) { ArrClient(config).automaticSearch(1) }
        assertTrue(away.calls.isEmpty())
    }

    @Test
    fun `sabnzbd queue, control and wrong key`() {
        val server = FakeServer { call ->
            when {
                call.query["apikey"] != "key" -> json("""{"status":false,"error":"API Key Incorrect"}""")
                call.query["name"] != null -> json("""{"status":true}""")
                call.query["mode"] == "resume" -> json("""{"status":true}""")
                else -> json(
                    """{"queue":{"paused":true,"kbpersec":"2048.00","slots":[{"nzo_id":"n1","filename":"A","mb":"100.00","mbleft":"25.00","status":"Downloading","timeleft":"0:01:30"}]}}""",
                )
            }
        }
        val config = server.config(ServerType.SABNZBD)
        val downloads = SabClient(config).downloads()
        assertEquals(2048L * 1024, downloads.speeds.down)
        val job = downloads.jobs.single()
        assertEquals(0.75f, job.progress)
        assertEquals(90L, job.etaSeconds)
        assertEquals(JobState.STOPPED, job.state)
        SabClient(config).start("n1")
        assertEquals(listOf("queue", "resume", "queue"), server.calls.takeLast(3).map { it.query["mode"] })
        assertThrows(ApiException.Unauthorized::class.java) { SabClient(config.copy(apiKey = "bad")).downloads() }
    }

    @Test
    fun `prowlarr tells usenet from torrents`() {
        val server = FakeServer {
            json("""[{"title":"N","protocol":"usenet","downloadUrl":"http://p/n","guid":"g1","indexerId":3},{"title":"T","protocol":"torrent","seeders":5,"magnetUrl":"magnet:x","downloadUrl":"http://p/t","guid":"g2"}]""")
        }
        val client = ProwlarrClient(server.config(ServerType.PROWLARR))
        val (torrent, usenet) = client.search("q")
        assertEquals("magnet:x", torrent.link)
        assertTrue(usenet.usenet)
        assertEquals(null, usenet.seeders)
        client.grab(usenet)
        assertEquals("""{"guid":"g1","indexerId":3}""".length, server.calls.last().body.length)
    }

    @Test
    fun `bazarr downloads for episodes and movies`() {
        val server = FakeServer { call ->
            when (call.path) {
                "/api/movies/wanted" -> json("""{"data":[{"title":"M","radarrId":2,"missing_subtitles":[{"name":"Hungarian","code2":"hu","forced":false,"hi":true}]}]}""")
                "/api/episodes/wanted" -> json("""{"data":[{"seriesTitle":"S","episode_number":"1x2","episodeTitle":"E","sonarrSeriesId":3,"sonarrEpisodeId":4,"missing_subtitles":[{"name":"English","code2":"en","forced":false,"hi":false}]}]}""")
                else -> status(204)
            }
        }
        val client = BazarrClient(server.config(ServerType.BAZARR))
        val (movie, episode) = client.missing()
        client.download(movie, movie.languages.single())
        assertEquals("PATCH", server.calls.last().method)
        assertEquals(mapOf("language" to "hu", "forced" to "False", "hi" to "True", "radarrid" to "2"), server.calls.last().query)
        client.download(episode, episode.languages.single())
        assertEquals("4", server.calls.last().query["episodeid"])
        assertEquals("3", server.calls.last().query["seriesid"])
    }

    @Test
    fun `media servers list only what is playing`() {
        val server = FakeServer {
            json("""[{"UserName":"idle"},{"UserName":"Anna","DeviceName":"TV","PlayState":{"PositionTicks":50,"IsPaused":true},"NowPlayingItem":{"Name":"Pilot","SeriesName":"Show","ParentIndexNumber":1,"IndexNumber":2,"RunTimeTicks":200}}]""")
        }
        val session = MediaServerClient(server.config(ServerType.EMBY)).playing().single()
        assertEquals("Show", session.title)
        assertEquals("S01E02  Pilot", session.detail)
        assertEquals(0.25f, session.progress)
        assertEquals("/emby/Sessions", server.calls.last().path)
        MediaServerClient(server.config(ServerType.JELLYFIN)).playing()
        assertEquals("/Sessions", server.calls.last().path)
    }

    @Test
    fun `seerr requests are listed and decided`() {
        val server = FakeServer { call ->
            when {
                call.path.endsWith("/request") -> json("""{"results":[{"id":9,"type":"tv","createdAt":"2026-12-20T10:00:00.000Z","media":{"tmdbId":55},"requestedBy":{"displayName":"Anna"}}]}""")
                call.path.endsWith("/tv/55") -> json("""{"name":"Show","firstAirDate":"2020-01-02","posterPath":"/p.jpg"}""")
                else -> json("{}")
            }
        }
        val client = SeerrClient(server.config(ServerType.SEERR))
        val request = client.pending().single()
        val details = client.details(request)
        assertEquals("Show", details.title)
        assertEquals("2020", details.year)
        client.decide(request, approve = false)
        assertEquals("/api/v1/request/9/decline", server.calls.last().path)
        assertEquals("POST", server.calls.last().method)
    }
}
