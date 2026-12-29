package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.ImmichClient
import app.hussarr.net.Photo
import app.hussarr.net.PhotoMonth
import app.hussarr.net.PhotoPlace
import app.hussarr.net.PhotoScope
import app.hussarr.net.PhotoUpload
import app.hussarr.ui.photos.PhotoSource
import app.hussarr.ui.photos.Timeline
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Requests that change something, as Immich 4.0.1 documents them. */
class ImmichEditTest {
    private var trash = true
    private var domain = ""
    private var permissions = """["all"]"""
    private val server = FakeServer { c ->
        when {
            c.path == "/api/api-keys/me" -> json("""{"permissions":$permissions}""")
            c.path == "/api/server/features" -> json("""{"trash":$trash}""")
            c.path == "/api/server/config" -> json("""{"trashDays":30,"externalDomain":"$domain"}""")
            c.path == "/api/assets" && c.method == "POST" -> status(201).setBody("""{"id":"new","status":"created"}""")
            c.path == "/api/albums" -> status(201).setBody("""{"id":"album"}""")
            c.path.endsWith("/assets") && c.path.startsWith("/api/albums/") ->
                json("""[{"id":"a","success":true},{"id":"b","success":false,"error":"duplicate"},{"id":"c","success":false,"error":"no_permission"}]""")
            c.path == "/api/people/merge" -> json("""[{"id":"1","success":true},{"id":"2","success":true}]""")
            c.path == "/api/search/places" -> json("""[{"name":"Bled","admin1name":"Radovljica","latitude":46.37,"longitude":14.11},{"name":"Broken"}]""")
            c.path == "/api/shared-links" && c.method == "GET" -> json("[$OLD_LINK]")
            c.path == "/api/shared-links" -> status(201).setBody(NEW_LINK)
            c.path == "/api/trash/restore/assets" -> json("""{"count":1}""")
            else -> status(204)
        }
    }
    private val client = ImmichClient(server.config(ServerType.IMMICH))
    private val last get() = server.calls.last()

    @Test
    fun `deleting only ever moves to the trash`() {
        client.moveToTrash(listOf("a", "b"))
        assertEquals("DELETE" to "/api/assets", last.method to last.path)
        assertEquals(false, JSONObject(last.body).get("force"))
        assertEquals("""["a","b"]""", JSONObject(last.body).getJSONArray("ids").toString())
        client.restore(listOf("a"))
        assertEquals("POST" to "/api/trash/restore/assets", last.method to last.path)
    }

    @Test
    fun `without a trash on the server nothing is deleted`() {
        assertTrue(client.rights().trash)
        // Turned off after the app asked for the rights.
        trash = false
        assertThrows(ApiException.Rejected::class.java) { client.moveToTrash(listOf("a")) }
        assertTrue(server.calls.none { it.method == "DELETE" })
        client.rights().run { assertFalse(trash); assertTrue(trashIsOff) }
    }

    @Test
    fun `rights follow the key`() {
        permissions = """["asset.read","asset.update","albumAsset.create"]"""
        client.rights().run {
            assertTrue(edit && addToAlbum && any)
            assertFalse(trash || trashIsOff || upload || createAlbum || editAlbum || deleteAlbum || removeFromAlbum || renamePerson || mergePeople)
            assertEquals(30, trashDays)
        }
        permissions = """["asset.read"]"""
        assertFalse(client.rights().any)
    }

    @Test
    fun `properties of photos are changed`() {
        fun body() = JSONObject(last.body)
        client.setFavorite(listOf("a"), true)
        assertEquals("PATCH" to "/api/assets", last.method to last.path)
        assertEquals(true, body().get("isFavorite"))
        client.setArchived(listOf("a"), true)
        assertEquals("archive", body().get("visibility"))
        client.setArchived(listOf("a"), false)
        assertEquals("timeline", body().get("visibility"))
        client.setPlace(listOf("a"), PhotoPlace("Bled", "", 46.37, 14.11))
        assertEquals(46.37 to 14.11, body().getDouble("latitude") to body().getDouble("longitude"))
        client.setDescription("a", " ")
        assertTrue(body().isNull("description") && body().has("description"))
        client.setDate("a", LocalDateTime.of(2026, 7, 1, 23, 10), ZoneId.of("Europe/Budapest"))
        assertEquals("/api/assets/a", last.path)
        assertEquals("2026-07-01T23:10:00+02:00", body().get("dateTimeOriginal"))
    }

    @Test
    fun `albums and people are managed`() {
        assertEquals("album", client.createAlbum(" Summer ", listOf("a")))
        assertEquals("Summer", JSONObject(last.body).get("albumName"))
        assertEquals("what is there already is no failure", 1, client.addToAlbum("x", listOf("a", "b", "c")))
        assertEquals("PUT" to "/api/albums/x/assets", last.method to last.path)
        client.removeFromAlbum("x", listOf("a"))
        assertEquals("DELETE" to "/api/albums/x/assets", last.method to last.path)
        client.renameAlbum("x", "Winter")
        assertEquals("PATCH" to "/api/albums/x", last.method to last.path)
        client.deleteAlbum("x")
        assertEquals("DELETE" to "/api/albums/x", last.method to last.path)
        client.renamePerson("1", "Anna")
        assertEquals("PATCH" to "/api/people/1", last.method to last.path)
        client.mergePeople("1", "2")
        // The first one stays.
        assertEquals("""["1","2"]""", JSONObject(last.body).getJSONArray("ids").toString())
        assertEquals(listOf("Bled"), client.places("bled").map { it.name })
    }

    @Test
    fun `a photo is uploaded with its date and checksum`() {
        val at = Instant.parse("2026-12-24T17:30:00Z")
        val sent = client.upload(PhotoUpload("tél.jpg", "image/jpeg", 4, "abcd", at) { "jpeg".byteInputStream() })
        assertEquals("new" to false, sent.id to sent.duplicate)
        for (part in listOf("fileCreatedAt", "fileModifiedAt")) assertTrue(Regex("name=\"$part\"[\\s\\S]*?2026-12-24T17:30:00Z").containsMatchIn(last.body))
        assertTrue("name=\"assetData\"; filename=\"tél.jpg\"" in last.body)
        assertEquals("abcd", server.web.takeRequest().getHeader("x-immich-checksum"))
    }

    @Test
    fun `archive and trash have their own timelines`() {
        val lists = FakeServer { json("[]") }
        val c = ImmichClient(lists.config(ServerType.IMMICH))
        c.months(PhotoScope(archive = true))
        assertEquals(mapOf("visibility" to "archive"), lists.calls.last().query)
        c.months(PhotoScope(trash = true))
        assertEquals(mapOf("isTrashed" to "true"), lists.calls.last().query)
        assertEquals(PhotoScope(), PhotoSource.Library.scope)
    }

    @Test
    fun `photos leave a page without disturbing the others`() {
        fun photo(id: String) = Photo(id, false, 0, false, null, "")
        val t = Timeline(
            months = listOf(PhotoMonth("2026-12-01", 2), PhotoMonth("2026-11-01", 1), PhotoMonth("2026-10-01", 5)),
            photos = mapOf("2026-12-01" to listOf(photo("a"), photo("b")), "2026-11-01" to listOf(photo("c"))),
            matches = 8,
        )
        val left = t.without(setOf("a", "c", "unknown"))
        assertEquals(listOf(PhotoMonth("2026-12-01", 1), PhotoMonth("2026-10-01", 5)), left.months)
        assertEquals("b", left.photoAt(0)?.id)
        assertNull(left.photoAt(1))
        assertEquals(6, left.total)
        assertEquals(6, left.matches)
        assertEquals(t, t.without(setOf("unknown")))
        assertEquals(listOf(false, true), t.change(setOf("b")) { it.copy(favorite = true) }.photos.getValue("2026-12-01").map { it.favorite })
    }

    @Test
    fun `photos and albums are shared with links`() {
        val base = server.config(ServerType.IMMICH).baseUrl
        val expires = Instant.parse("2027-01-06T10:00:00Z")
        val link = client.share(listOf("a", "b"), null, expires, download = false)
        val body = JSONObject(server.calls.last { it.method == "POST" }.body)
        assertEquals(listOf("INDIVIDUAL", "2027-01-06T10:00:00Z", false, false), listOf("type", "expiresAt", "allowDownload", "showMetadata").map(body::get))
        assertEquals("$base/share/k1", link.url)
        assertEquals(expires, link.expires)
        assertEquals(2, link.count)

        domain = "https://photos.example.org"
        client.share(emptyList(), "album", null, download = true)
        val album = JSONObject(server.calls.last { it.method == "POST" }.body)
        assertEquals("ALBUM" to "album", album.getString("type") to album.getString("albumId"))
        assertTrue(album.isNull("expiresAt") && !album.has("assetIds"))
        val old = client.links().single()
        assertEquals("https://photos.example.org/s/summer", old.url)
        assertEquals("Summer" to 40, old.album to old.count)
        assertNull(old.expires)
        client.deleteLink("l2")
        assertEquals("DELETE" to "/api/shared-links/l2", last.method to last.path)
    }

    private companion object {
        const val NEW_LINK =
            """{"id":"l1","key":"k1","slug":null,"type":"INDIVIDUAL","assets":[{},{}],"expiresAt":"2027-01-06T10:00:00.000Z","allowDownload":false,"createdAt":"2026-12-30T10:00:00.000Z"}"""
        const val OLD_LINK =
            """{"id":"l2","key":"k2","slug":"summer","type":"ALBUM","assets":[],"album":{"albumName":"Summer","assetCount":40},"expiresAt":null,"allowDownload":true,"createdAt":"2026-08-30T10:00:00.000Z"}"""
    }
}
