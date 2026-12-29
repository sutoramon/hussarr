package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrRelease
import app.hussarr.net.MonitorChoice
import app.hussarr.net.QueueState
import app.hussarr.net.apiCall
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ArrClientTest {
    @Test
    fun `history is read from the paged response`() {
        val server = FakeServer {
            json("""{"page":1,"records":[{"date":"2026-12-28T10:00:00Z","sourceTitle":"Show.S01E01","eventType":"grabbed","quality":{"quality":{"name":"WEBDL-1080p"}}}]}""")
        }
        val entry = ArrClient(server.config(ServerType.SONARR)).history().single()
        assertEquals("Show.S01E01", entry.title)
        assertEquals("WEBDL-1080p", entry.quality)
        assertEquals("descending", server.calls.single().query["sortDirection"])
    }

    @Test
    fun `calendar keeps each series title and uses the local date`() {
        val server = FakeServer {
            json(
                """[{"seasonNumber":1,"episodeNumber":2,"title":"A","airDateUtc":"2026-12-28T23:30:00Z","series":{"title":"First"}},
                    {"seasonNumber":3,"episodeNumber":4,"title":null,"airDateUtc":"2026-12-30T20:00:00Z","series":{"title":"Second"}}]""",
            )
        }
        val day = LocalDate.of(2026, 12, 28)
        val list = ArrClient(server.config(ServerType.SONARR)).calendar(day, day.plusDays(7), ZoneId.of("Europe/Budapest"))
        assertEquals(listOf("First", "Second"), list.map { it.seriesTitle })
        assertEquals(LocalDate.of(2026, 12, 29), list[0].airDate)
        assertEquals("", list[1].title)
        assertEquals("true", server.calls.single().query["includeSeries"])
        assertEquals("2026-12-27T23:00:00Z", server.calls.single().query["start"])
    }

    @Test
    fun `radarr rating and file state are parsed`() {
        val server = FakeServer {
            json("""[{"id":1,"title":"M","year":2020,"hasFile":true,"ratings":{"tmdb":{"value":7.1},"imdb":{"value":7.5}},"images":[{"coverType":"poster","remoteUrl":"https://img/p.jpg"}]}]""")
        }
        val movie = ArrClient(server.config(ServerType.RADARR)).list().single()
        assertEquals(7.5, movie.rating, 0.0)
        assertEquals("https://img/p.jpg", movie.poster)
        assertFalse(movie.missing)
    }

    @Test
    fun `release search names what it is looking for`() {
        val server = FakeServer { json("[]") }
        ArrClient(server.config(ServerType.SONARR)).seasonReleases(7, 3)
        ArrClient(server.config(ServerType.RADARR)).movieReleases(9)
        assertEquals(mapOf("seriesId" to "7", "seasonNumber" to "3"), server.calls[0].query)
        assertEquals(mapOf("movieId" to "9"), server.calls[1].query)
    }

    @Test
    fun `adding sends the looked-up title back with the choices`() {
        val server = FakeServer { call ->
            when {
                call.path.endsWith("/lookup") -> json("""[{"title":"New","tvdbId":77,"seasons":[]},{"title":"Old","id":5}]""")
                else -> json("""{"id":12}""")
            }
        }
        val client = ArrClient(server.config(ServerType.SONARR))
        val (new, old) = client.lookup("n & o")
        assertEquals("n & o", server.calls[0].query["term"])
        assertEquals(null, new.libraryId)
        assertEquals(5L, old.libraryId)
        assertEquals(12L, client.add(new, 4, "/tv", MonitorChoice.FUTURE, search = true))
        val body = JSONObject(server.calls.last().body)
        assertEquals(77, body.getInt("tvdbId"))
        assertEquals(4, body.getInt("qualityProfileId"))
        assertEquals("/tv", body.getString("rootFolderPath"))
        assertEquals("future", body.getJSONObject("addOptions").getString("monitor"))
        assertTrue(body.getJSONObject("addOptions").getBoolean("searchForMissingEpisodes"))
    }

    @Test
    fun `monitoring a season changes only that season`() {
        val server = FakeServer { json("""{"id":3,"path":"/tv/x","seasons":[{"seasonNumber":1,"monitored":true},{"seasonNumber":2,"monitored":true}]}""") }
        ArrClient(server.config(ServerType.SONARR)).setSeasonMonitored(3, 2, false)
        val put = server.calls.last()
        assertEquals("PUT", put.method)
        val body = JSONObject(put.body)
        assertEquals("/tv/x", body.getString("path"))
        assertTrue(body.getJSONArray("seasons").getJSONObject(0).getBoolean("monitored"))
        assertFalse(body.getJSONArray("seasons").getJSONObject(1).getBoolean("monitored"))
    }

    @Test
    fun `queue explains what is stuck`() {
        val server = FakeServer {
            json(
                """{"records":[
                {"id":1,"title":"Show.S01E02","size":100,"sizeleft":0,"status":"completed","trackedDownloadStatus":"warning","trackedDownloadState":"importPending",
                 "statusMessages":[{"title":"Show.S01E02","messages":["No files found are eligible for import"]}],"series":{"title":"Show"},"episode":{"seasonNumber":1,"episodeNumber":2}},
                {"id":2,"title":"B","size":100,"sizeleft":25,"status":"downloading","trackedDownloadStatus":"ok","trackedDownloadState":"downloading","downloadId":"ABC"}]}""",
            )
        }
        val client = ArrClient(server.config(ServerType.SONARR))
        val (stuck, fine) = client.queue()
        assertEquals(QueueState.PROBLEM, stuck.state)
        assertEquals("Show S01E02", stuck.media)
        assertEquals(listOf("No files found are eligible for import"), stuck.messages)
        assertEquals(QueueState.DOWNLOADING, fine.state)
        assertEquals(0.75f, fine.progress)
        client.removeFromQueue(1, blocklist = true)
        assertEquals("DELETE", server.calls.last().method)
        assertEquals("true", server.calls.last().query["blocklist"])
    }

    @Test
    fun `grab escapes the guid and reports the server's reason`() = runBlocking {
        val server = FakeServer { status(409).setBody("""{"message":"Release not in cache"}""") }
        val release = ArrRelease("""a"b\c""", 4, "t", 1, "i", "q", 1, null, emptyList())
        val error = apiCall { ArrClient(server.config(ServerType.SONARR)).grab(release) }.exceptionOrNull()
        assertEquals("Release not in cache", (error as ApiException.Server).detail)
        assertEquals("""a"b\c""", JSONObject(server.calls.single().body).getString("guid"))
    }

    @Test
    fun `failures become typed errors instead of crashes`() = runBlocking {
        val replies = ArrayDeque(listOf(status(401), status(500), json("<html>"), status(301).addHeader("Location", "https://nas/")))
        val server = FakeServer { replies.removeAt(0) }
        val config = server.config(ServerType.RADARR)
        suspend fun fail() = apiCall { ArrClient(config).list() }.exceptionOrNull()
        assertTrue(fail() is ApiException.Unauthorized)
        assertEquals(500, (fail() as ApiException.Http).code)
        assertTrue(fail() is ApiException.BadResponse)
        assertEquals("https://nas/", (fail() as ApiException.Redirected).location)
        server.web.shutdown()
        assertTrue(apiCall { ArrClient(config).automaticSearch(1) }.exceptionOrNull() is ApiException.Unreachable)
        assertTrue(apiCall { ArrClient(config.copy(baseUrl = "nas:8989x")).list() }.exceptionOrNull() is ApiException.InvalidUrl)
    }

    @Test
    fun `movie details and file are read`() {
        val server = FakeServer { call ->
            if (call.path.endsWith("/credit")) {
                json("""[{"type":"crew","personName":"D","order":0},{"type":"cast","personName":"B","character":"Y","order":2},{"type":"cast","personName":"A","character":"X","order":1,"images":[{"remoteUrl":"https://i/a.jpg"}]}]""")
            } else {
                json(
                    """[{"id":1,"title":"M","genres":["Drama"],"collection":{"title":"C"},"imdbId":"tt1","digitalRelease":"2020-05-01T12:00:00Z",
                    "ratings":{"imdb":{"value":8.3},"rottenTomatoes":{"value":87}},"hasFile":true,
                    "movieFile":{"id":5,"relativePath":"M.mkv","size":9,"quality":{"quality":{"name":"Bluray-1080p"}},
                    "mediaInfo":{"resolution":"1920x1080","videoCodec":"x265","videoDynamicRangeType":"HDR10","audioChannels":5.1,"audioLanguages":"hun/eng/hun","subtitles":"hun"}}}]""",
                )
            }
        }
        val client = ArrClient(server.config(ServerType.RADARR))
        val movie = client.list().single()
        assertEquals(listOf("IMDb", "Rotten Tomatoes"), movie.about.ratings.map { it.source })
        assertTrue(movie.about.ratings[1].percent)
        assertEquals(LocalDate.of(2020, 5, 1), movie.about.digitalRelease)
        assertEquals(listOf("hun", "eng"), movie.file?.audioLanguages)
        assertEquals("5.1", movie.file?.audioChannels)
        assertEquals(listOf("A", "B"), client.cast(1).map { it.name })
        client.deleteTitle(1, deleteFiles = true)
        assertEquals("true", server.calls.last().query["deleteFiles"])
    }
}
