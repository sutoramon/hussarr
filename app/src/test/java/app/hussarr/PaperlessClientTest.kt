package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.LabelKind
import app.hussarr.net.PaperFile
import app.hussarr.net.PaperFilter
import app.hussarr.net.PaperStats
import app.hussarr.net.PaperlessClient
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PaperlessClientTest {
    private val page = """{"count":61,"next":"http://internal/api/documents/?page=2","previous":null,"results":[
        {"id":7,"title":"Bill","correspondent":3,"document_type":null,"tags":[1,4],"created":"2026-03-05","added":"2026-03-06T10:00:00.123+01:00",
         "page_count":2,"original_file_name":"scan.pdf","archive_serial_number":null},
        {"id":8,"title":"Note","correspondent":null,"document_type":2,"tags":[],"created":null,"added":null,"page_count":null}]}"""

    private fun paperless(api: Int = 10, answer: (Call) -> MockResponse) =
        FakeServer { answer(it).setHeader("X-Api-Version", api).setHeader("X-Version", if (api < 10) "2.20.15" else "3.5.1") }

    private fun FakeServer.client() = PaperlessClient(config(ServerType.PAPERLESS))

    @Test
    fun `documents are read, filtered and paged`() {
        val server = paperless { json(page) }
        val filter = PaperFilter(inbox = true).with(LabelKind.CORRESPONDENT, 3).with(LabelKind.TAG, 4)
        val first = server.client().search(filter)
        assertEquals(61, first.total)
        assertEquals(2, first.next)
        val (bill, note) = first.documents
        assertEquals(LocalDate.of(2026, 3, 5), bill.created)
        assertEquals(LocalDate.of(2026, 3, 6), bill.added)
        assertEquals(listOf(1L, 4L), bill.tags)
        assertEquals(3L, bill.correspondent)
        assertNull(bill.type)
        assertNull(bill.archiveNumber)
        assertTrue(note.created == null && note.pages == 0 && note.fileName.isEmpty())

        val call = server.calls.single()
        // Paperless redirects an address without the last slash.
        assertEquals("/api/documents/", call.path)
        assertEquals(listOf("true", "3", "4", "-created"), listOf("is_in_inbox", "correspondent__id", "tags__id__all", "ordering").map { call.query[it] })
        assertFalse("content" in call.query["fields"]!!.split(','))
    }

    @Test
    fun `token and api version are sent`() {
        val server = paperless { json("""{"documents_total":5,"documents_inbox":null}""") }
        val config = server.config(ServerType.PAPERLESS)
        assertEquals("3.5.1", PaperlessClient(config).version())
        assertEquals(PaperStats(5, null), PaperlessClient(config.copy(apiKey = " Token key ")).stats())
        repeat(2) {
            val request = server.web.takeRequest()
            assertEquals("Token key", request.getHeader("Authorization"))
            assertEquals("application/json; version=9", request.getHeader("Accept"))
        }
    }

    @Test
    fun `text search fits the version of the server`() {
        val new = paperless { json(page) }
        new.client().search(PaperFilter("bill"))
        assertEquals(listOf("bill" to null), new.calls.map { it.query["text"] to it.query["ordering"] })

        // An old server ignores "text" and would show every document as a match.
        val old = paperless(api = 9) { c -> json(if (c.query["title_content"] == "bill") """{"count":1,"next":null,"results":[{"id":7,"title":"Bill"}]}""" else page) }
        val found = old.client().search(PaperFilter(" bill "))
        assertEquals(listOf(7L), found.documents.map { it.id })
        assertNull(found.next)
    }

    @Test
    fun `labels have colors, and are left out when they may not be seen`() {
        val server = paperless { c ->
            if (c.path == "/api/tags/") json("""{"count":2,"results":[{"id":1,"name":"Tax","color":"#a6cee3"},{"id":2,"name":"Odd","color":"red"}]}""") else status(403)
        }
        assertEquals(listOf(0xA6CEE3, null), server.client().labels(LabelKind.TAG).map { it.color })
        assertTrue(server.client().labels(LabelKind.TYPE).isEmpty())
        assertThrows(ApiException.Forbidden::class.java) { server.client().search(PaperFilter()) }
    }

    @Test
    fun `only a pdf of reasonable size is opened`() {
        val server = paperless { c ->
            when (c.path) {
                "/api/documents/1/preview/" -> json("%PDF").setHeader("Content-Type", "application/pdf")
                "/api/documents/2/preview/" -> json("a,b").setHeader("Content-Type", "text/plain; charset=utf-8")
                "/api/documents/3/preview/" ->
                    MockResponse().setChunkedBody(Buffer().write(ByteArray(PaperlessClient.MAX_FILE.toInt() + 1)), 1 shl 20).setHeader("Content-Type", "application/pdf")
                else -> status(404)
            }
        }
        val client = server.client()
        assertArrayEquals("%PDF".toByteArray(), (client.file(1) as PaperFile.Pdf).bytes)
        assertEquals(PaperFile.OtherFormat, client.file(2))
        assertEquals(PaperFile.TooLarge, client.file(3))
        assertThrows(ApiException.Http::class.java) { client.file(4) }
    }

    @Test
    fun `wrong token and foreign pages are recognized`() {
        assertThrows(ApiException.Unauthorized::class.java) { paperless { status(401) }.client().version() }
        assertThrows(org.json.JSONException::class.java) { paperless { json("<html>") }.client().version() }
    }

    @Test
    fun `nothing but reading is ever asked for`() {
        val server = paperless { c -> if (c.path == "/api/statistics/") json("""{"documents_total":5}""") else json(page) }
        server.client().run { version(); stats(); search(PaperFilter("x")); LabelKind.entries.forEach(::labels); thumbnail(1); file(1) }
        assertTrue(server.calls.all { it.method == "GET" })
    }
}
