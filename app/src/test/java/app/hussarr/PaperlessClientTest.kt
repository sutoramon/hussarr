package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.LabelKind
import app.hussarr.net.PaperDocument
import app.hussarr.net.PaperFile
import app.hussarr.net.PaperFilter
import app.hussarr.net.PaperStats
import app.hussarr.net.PaperTask
import app.hussarr.net.PaperUpload
import app.hussarr.net.PaperlessClient
import java.time.LocalDate
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `a file is uploaded with what is known about it`() {
        val server = paperless { json("\"6f1c-task\"") }
        val content = "%PDF-1.7 árvíztűrő".toByteArray()
        val upload = PaperUpload("számla.pdf", "application/pdf", content.size.toLong(), " Villanyszámla ", correspondent = 3, tags = setOf(1, 4)) { content.inputStream() }
        assertEquals("6f1c-task", server.client().upload(upload))
        val call = server.calls.single()
        assertEquals("POST" to "/api/documents/post_document/", call.method to call.path)
        fun fields(name: String) = Regex("name=\"$name\"(?:;[^\r\n]*)?\r\n(?:[^\r\n]+\r\n)*\r\n([^\r\n]*)").findAll(call.body).map { it.groupValues[1] }.toList()
        assertEquals(listOf("Villanyszámla"), fields("title"))
        assertEquals(listOf("3"), fields("correspondent"))
        assertEquals(listOf("1", "4"), fields("tags"))
        assertEquals(emptyList<String>(), fields("document_type"))
        assertEquals(listOf("%PDF-1.7 árvíztűrő"), fields("document"))
        assertTrue("filename=\"számla.pdf\"" in call.body)
    }

    @Test
    fun `a refused upload says why`() {
        val upload = PaperUpload("a.exe", "application/octet-stream", 1) { byteArrayOf(1).inputStream() }
        val picky = paperless { status(400).setBody("""{"document":["File type application/x-dosexec not supported"]}""") }
        val e = assertThrows(ApiException.Server::class.java) { picky.client().upload(upload) }
        assertEquals("File type application/x-dosexec not supported", e.detail)
        assertThrows(ApiException.Forbidden::class.java) { paperless { status(403) }.client().upload(upload) }
    }

    @Test
    fun `an upload is followed until its end`() {
        fun task(body: String) = paperless { json(body) }.client().task("t")
        assertEquals(PaperTask.Running, task("[]"))
        assertEquals(PaperTask.Running, task("""[{"status":"STARTED","result":null}]"""))
        assertEquals(PaperTask.Done, task("""[{"status":"SUCCESS","result":"Success. New document id 5 created"}]"""))
        assertEquals(PaperTask.Failed("It is a duplicate"), task("""[{"status":"FAILURE","result":"It is a duplicate"}]"""))
        assertNull(paperless { status(403) }.client().task("t"))
    }

    @Test
    fun `permission to upload is known beforehand`() {
        fun can(body: String) = paperless { json(body) }.client().rights()?.add
        assertEquals(true, can("""{"user":{"is_superuser":false},"permissions":["view_document","add_document"]}"""))
        assertEquals(true, can("""{"user":{"is_superuser":true},"permissions":[]}"""))
        assertEquals(false, can("""{"user":{"is_superuser":false},"permissions":["view_document"]}"""))
        assertNull(paperless { status(403) }.client().rights()?.add)
    }

    @Test
    fun `looking around changes nothing`() {
        val server = paperless { c -> if (c.path == "/api/statistics/") json("""{"documents_total":5}""") else json(page) }
        server.client().run { version(); stats(); search(PaperFilter("x")); LabelKind.entries.forEach(::labels); thumbnail(1); file(1) }
        assertTrue(server.calls.all { it.method == "GET" })
    }

    @Test
    fun `only what was changed is sent`() {
        val answer = """{"id":7,"title":"Water bill","correspondent":null,"document_type":null,"tags":[4,9],"created":"2026-03-05","archive_serial_number":12,"user_can_change":false}"""
        val server = paperless { if (it.method == "PATCH") json(answer) else json(page) }
        val old = server.client().search(PaperFilter()).documents.first()
        val new = server.client().change(old, old.copy(title = "Water bill ", correspondent = null, tags = listOf(4, 9), archiveNumber = 12))
        val call = server.calls.last()
        assertEquals("PATCH" to "/api/documents/7/", call.method to call.path)
        val body = JSONObject(call.body)
        assertEquals(setOf("title", "correspondent", "tags", "archive_serial_number"), body.keys().asSequence().toSet())
        assertTrue(body.isNull("correspondent"))
        assertEquals("Water bill", body.getString("title"))
        assertEquals(12L, new.archiveNumber)
        assertFalse(new.canChange)
        // Nothing to do, nothing sent.
        assertEquals(old, server.client().change(old, old.copy(tags = old.tags.reversed())))
        assertEquals(2, server.calls.size)
    }

    @Test
    fun `a refused change says why`() {
        val server = paperless { status(400).setBody("""{"archive_serial_number":["Document with this Archive Serial Number already exists."]}""") }
        val document = PaperDocument(1, "a", null, null, emptyList(), null, null, 1, "", null)
        val error = assertThrows(ApiException.Server::class.java) { server.client().change(document, document.copy(archiveNumber = 3)) }
        assertTrue(error.detail.startsWith("Document with this"))
    }
}
