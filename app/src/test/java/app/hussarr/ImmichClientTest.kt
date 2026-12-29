package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.ImmichClient
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PhotoMonth
import app.hussarr.net.PhotoPerson
import app.hussarr.net.PhotoSize
import app.hussarr.net.TextMatch
import app.hussarr.ui.photos.Timeline
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ImmichClientTest {
    private val server = FakeServer { call ->
        when (call.path) {
            "/api/api-keys/me" -> json("""{"permissions":["asset.read","album.read"]}""")
            "/api/server/version" -> json("""{"major":4,"minor":0,"patch":1,"prerelease":null}""")
            "/api/timeline/buckets" -> json("""[{"timeBucket":"2026-12-01","count":2},{"timeBucket":"2026-11-01","count":1}]""")
            "/api/timeline/bucket" -> json(
                """{"id":["a","b"],"isImage":[true,false],"duration":[null,65000],"isFavorite":[false,true],
                "fileCreatedAt":["2026-12-24T17:30:00.000Z","2026-12-05T23:30:00"],"localOffsetHours":[1,1],"city":["Budapest",null],"country":["Hungary",null]}""",
            )
            "/api/search/metadata", "/api/search/smart" -> json(
                """{"assets":{"count":1,"nextCursor":"n2","nextPage":null,"items":[{"id":"s","type":"VIDEO","duration":6500,"isFavorite":true,
                "localDateTime":"2026-07-01T23:10:00.000Z","width":1600,"height":900,"exifInfo":{"city":"Bled","country":"Slovenia"}}]}}""",
            )
            "/api/search/statistics" -> json("""{"total":41}""")
            "/api/people" -> json("""{"hidden":0,"total":2,"hasNextPage":false,"people":[{"id":"1","name":""},{"id":"2","name":"Anna"}]}""")
            "/api/memories" -> json(
                """[{"id":"m1","data":{"year":2023},"assets":[{"id":"a","type":"IMAGE","localDateTime":"2023-12-28T10:00:00.000Z"}]},
                {"id":"m2","data":{"year":2025},"assets":[]},{"id":"m3","data":{"year":2024},"assets":[{"id":"b","type":"IMAGE"}]}]""",
            )
            "/api/assets/a" -> json(
                """{"originalFileName":"IMG_1.jpg","width":4000,"height":3000,"people":[{"name":"Anna"},{"name":""}],
                "exifInfo":{"make":"Google","model":"Pixel 9","fNumber":1.68,"exposureTime":"1/120","iso":80,"focalLength":6,"fileSizeInByte":3000,"city":"Budapest","state":null,"country":"Hungary"}}""",
            )
            "/api/assets/a/thumbnail", "/api/people/2/thumbnail" -> json("jpeg")
            else -> status(403)
        }
    }
    private val client = ImmichClient(server.config(ServerType.IMMICH))

    @Test
    fun `version checks the key`() {
        assertEquals("4.0.1", client.version())
        assertEquals("/api/api-keys/me", server.calls.first().path)
        val wrong = FakeServer { status(401) }
        assertThrows(ApiException.Unauthorized::class.java) { ImmichClient(wrong.config(ServerType.IMMICH)).version() }
    }

    @Test
    fun `timeline columns become photos in local time`() {
        val months = client.months(null)
        assertEquals("timeline", server.calls.last().query["visibility"])
        val (photo, video) = client.photos(months[0], null)
        assertEquals("2026-12-01", server.calls.last().query["timeBucket"])
        assertEquals(LocalDateTime.of(2026, 12, 24, 18, 30), photo.takenAt)
        assertEquals("Budapest, Hungary", photo.place)
        assertTrue(video.isVideo && video.favorite)
        assertEquals(65, video.durationSeconds)
        assertEquals(LocalDateTime.of(2026, 12, 6, 0, 30), video.takenAt)
        client.months("x")
        assertEquals(mapOf("albumId" to "x"), server.calls.last().query)
    }

    @Test
    fun `details are readable`() {
        val d = client.details("a")
        assertEquals("Google Pixel 9", d.camera)
        assertEquals(listOf("f/1.7", "1/120 s", "ISO 80", "6 mm"), d.exposure)
        assertEquals("Budapest, Hungary", d.place)
        assertEquals(listOf("Anna"), d.people)
    }

    @Test
    fun `images carry the size, and missing permissions are named`() {
        assertEquals("jpeg", String(client.image("a", PhotoSize.PREVIEW)))
        assertEquals("preview", server.calls.last().query["size"])
        assertThrows(ApiException.Forbidden::class.java) { client.queues() }
    }

    @Test
    fun `filters become conditions, and only a content search is ranked`() {
        val filter = PhotoFilter(
            text = " dog ", match = TextMatch.FILE_NAME, videos = false, favorites = true, person = PhotoPerson("2", "Anna"), country = "Hungary",
            from = LocalDate.of(2026, 1, 1), to = LocalDate.of(2026, 1, 31), notInAlbum = true,
        )
        val page = client.search(filter, "n1")
        val call = server.calls.last()
        assertEquals("/api/search/metadata", call.path)
        val body = JSONObject(call.body)
        val f = body.getJSONObject("filter")
        assertEquals("n1", body.getString("cursor"))
        assertFalse(body.has("query"))
        assertEquals("""{"like":"dog"}""", f.getJSONObject("originalFileName").toString())
        assertEquals("""{"eq":"IMAGE"}""", f.getJSONObject("type").toString())
        assertEquals("""{"all":["2"]}""", f.getJSONObject("personIds").toString())
        assertEquals(false, f.getJSONObject("hasAlbums").getBoolean("eq"))
        assertEquals("timeline", f.getJSONObject("visibility").getString("eq"))
        val zone = ZoneId.systemDefault()
        assertEquals(LocalDate.of(2026, 1, 1).atStartOfDay(zone).toInstant().toString(), f.getJSONObject("takenAt").getString("gte"))
        assertEquals(LocalDate.of(2026, 2, 1).atStartOfDay(zone).toInstant().toString(), f.getJSONObject("takenAt").getString("lt"))
        assertEquals("n2", page.next)
        assertEquals(41, client.count(filter))

        client.search(PhotoFilter(text = "dog"))
        assertEquals("/api/search/smart", server.calls.last().path)
        assertEquals("dog", JSONObject(server.calls.last().body).getString("query"))
        assertEquals(null, client.count(PhotoFilter(text = "dog")))
        assertTrue(PhotoFilter(text = " ", match = TextMatch.FILE_NAME).isEmpty)
        assertFalse(PhotoFilter(favorites = true).isEmpty)
    }

    @Test
    fun `found photos keep their local time and shape`() {
        val p = client.search(PhotoFilter(favorites = true)).photos.single()
        assertEquals(LocalDateTime.of(2026, 7, 1, 23, 10), p.takenAt)
        assertEquals(6, p.durationSeconds)
        assertEquals("Bled, Slovenia", p.place)
        assertEquals(1.78f, p.ratio, 0.01f)
    }

    @Test
    fun `people with a name come first, and empty memories are left out`() {
        assertEquals(listOf("Anna", ""), client.people().map { it.name })
        assertEquals(listOf(2024, 2023), client.memories(LocalDate.of(2026, 12, 28)).map { it.year })
        assertEquals("2026-12-28", server.calls.last().query["for"])
        client.image("2", PhotoSize.FACE).size
    }

    @Test
    fun `a video is requested with the key`() {
        val v = client.video("a")
        assertTrue(v.url.endsWith("/api/assets/a/video/playback"))
        assertEquals("key", v.headers["x-api-key"])
        assertEquals(listOf("memory.read", "person.read"), ImmichClient.missing(ImmichClient.PERMISSIONS - setOf("memory.read", "person.read")))
        assertEquals(emptyList<String>(), ImmichClient.missing(listOf("all")))
    }

    @Test
    fun `this client only reads`() {
        client.version(); client.months(null); client.details("a"); client.image("a", PhotoSize.THUMBNAIL)
        assertTrue(server.calls.all { it.method == "GET" })
        assertTrue(ImmichClient.canWrite(listOf("all")))
        assertTrue(ImmichClient.canWrite(listOf("asset.read", "asset.delete")))
        assertFalse(ImmichClient.canWrite(listOf("asset.read", "asset.view", "server.versionCheck")))
    }

    @Test
    fun `a position in the whole timeline finds its month and photo`() {
        val months = client.months(null)
        val t = Timeline(months = months, photos = mapOf(months[0].key to client.photos(months[0], null)))
        assertEquals(3, t.total)
        assertEquals("b", t.photoAt(1)?.id)
        assertEquals("2026-11-01", t.monthAt(2)?.key)
        assertEquals(null, t.photoAt(2))
        assertEquals(null, t.monthAt(3))
        assertEquals(2, t.startOf(PhotoMonth("2026-11-01", 1)))
    }
}
