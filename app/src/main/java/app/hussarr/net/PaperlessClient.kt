package app.hussarr.net

import app.hussarr.data.ServerConfig
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.time.LocalDate

/** A document as the list shows it. Correspondent, type and tags are ids of [PaperLabel]s. */
data class PaperDocument(
    val id: Long,
    val title: String,
    val correspondent: Long?,
    val type: Long?,
    val tags: List<Long>,
    /** The date on the document itself. */
    val created: LocalDate?,
    val added: LocalDate?,
    val pages: Int,
    val fileName: String,
    val archiveNumber: Long?,
    /** False when it belongs to someone else on the server. */
    val canChange: Boolean = true,
)

/** What documents are sorted into. [filter] is the name that a search has for it. */
enum class LabelKind(internal val path: String, internal val filter: String) {
    CORRESPONDENT("correspondents", "correspondent__id"),
    TYPE("document_types", "document_type__id"),
    TAG("tags", "tags__id__all"),
}

data class PaperLabel(
    val id: Long,
    val name: String,
    /** RGB such as 0xA6CEE3, which only tags have. */
    val color: Int? = null,
)

enum class PaperSort(internal val api: String) { CREATED("-created"), ADDED("-added"), TITLE("title") }

data class PaperFilter(
    val text: String = "",
    val inbox: Boolean = false,
    val labels: Map<LabelKind, Long> = emptyMap(),
    val sort: PaperSort = PaperSort.CREATED,
) {
    val isEmpty: Boolean get() = text.isBlank() && !inbox && labels.isEmpty()

    fun with(kind: LabelKind, id: Long?) = copy(labels = if (id == null) labels - kind else labels + (kind to id))
}

/** [next] is the number of the page that follows, or null at the end. */
data class PaperPage(val documents: List<PaperDocument>, val total: Int, val next: Int?)

/** [inbox] is null when no tag marks new documents. */
data class PaperStats(val total: Int, val inbox: Int?)

/** What a document opens as. */
sealed interface PaperFile {
    class Pdf(val bytes: ByteArray) : PaperFile
    data object TooLarge : PaperFile
    /** Text, office files and the like, where Paperless made no PDF. */
    data object OtherFormat : PaperFile
}

/** The first page of a document as a picture that only the server's token can open. */
data class PaperThumbnail(val server: ServerConfig, val documentId: Long)

/** A new document. What is null or empty is left to the rules in Paperless. */
class PaperUpload(
    val fileName: String,
    val mime: String,
    val size: Long,
    val title: String = "",
    val correspondent: Long? = null,
    val type: Long? = null,
    val tags: Set<Long> = emptySet(),
    val open: () -> InputStream,
)

/** What became of an upload. */
sealed interface PaperTask {
    data object Running : PaperTask
    data object Done : PaperTask
    /** Usually because the document is there already; [reason] is in the words of the server. */
    data class Failed(val reason: String) : PaperTask
}

/** What the user on the server may do; null when it does not tell. */
data class PaperRights(val add: Boolean, val change: Boolean)

/** Paperless-ngx. It reads, adds and sorts documents; nothing is ever deleted. */
class PaperlessClient(server: ServerConfig) {
    private val rest = RestClient(
        server,
        mapOf(
            // The page that shows the token is often copied with the word in front of it.
            "Authorization" to "Token ${server.apiKey.trim().removePrefix("Token ").trim()}",
            // The one version that both Paperless 2.20 and 3.x speak.
            "Accept" to "application/json; version=9",
        ),
    )

    fun version(): String = rest.raw("api/statistics/") { r ->
        // Any web page answers something; only Paperless has these numbers.
        JSONObject(r.jsonOrThrow()).getInt("documents_total")
        r.header("X-Version").orEmpty()
    }

    fun stats(): PaperStats {
        val o = JSONObject(get("statistics"))
        return PaperStats(o.optInt("documents_total"), if (o.isNull("documents_inbox")) null else o.optInt("documents_inbox"))
    }

    fun search(filter: PaperFilter, page: Int = 1): PaperPage {
        val text = filter.text.trim()
        val query = buildMap<String, Any?> {
            put("page", page)
            put("page_size", PAGE_SIZE)
            // Without this, every entry comes with the whole text of its document.
            put("fields", FIELDS)
            // A text search puts the best matches first by itself.
            if (text.isEmpty()) put("ordering", filter.sort.api)
            if (filter.inbox) put("is_in_inbox", true)
            filter.labels.forEach { (kind, id) -> put(kind.filter, id) }
        }
        if (text.isEmpty()) return page(query, page).first
        val (found, api) = page(query + ("text" to text), page)
        // Paperless 2.x ignores the field it does not know and returns everything.
        return if (api >= API_WITH_TEXT) found else page(query + ("title_content" to text), page).first
    }

    /** The page, and the newest API version of the server. */
    private fun page(query: Map<String, Any?>, number: Int): Pair<PaperPage, Int> =
        rest.raw("api/documents/", query, timeoutSec = 30) { r ->
            val o = JSONObject(r.jsonOrThrow())
            val documents = o.getJSONArray("results").mapObjects(::document)
            PaperPage(documents, o.optInt("count"), if (o.isNull("next")) null else number + 1) to (r.header("X-Api-Version")?.toIntOrNull() ?: 0)
        }

    /** Empty when the user is not allowed to see them; the documents are still of use then. */
    fun labels(kind: LabelKind): List<PaperLabel> = try {
        JSONObject(get(kind.path, mapOf("page_size" to MAX_LABELS, "ordering" to "name"))).getJSONArray("results").mapObjects { o ->
            PaperLabel(o.optLong("id"), o.text("name"), o.text("color").removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16))
        }
    } catch (_: ApiException.Forbidden) {
        emptyList()
    }

    fun thumbnail(id: Long): ByteArray = rest.raw("api/documents/$id/thumb/") { r ->
        r.checkPermission()
        if (r.isSuccessful) r.body?.bytes() ?: ByteArray(0) else throw ApiException.Http(r.code)
    }

    /** The PDF that Paperless archived, or the original if that is one. */
    fun file(id: Long): PaperFile = rest.raw("api/documents/$id/preview/", timeoutSec = 60) { r ->
        r.checkPermission()
        val body = r.body
        if (!r.isSuccessful || body == null) throw ApiException.Http(r.code)
        when {
            body.contentType()?.run { type == "application" && subtype == "pdf" } != true -> PaperFile.OtherFormat
            // The length may be missing, so what arrives is counted as well.
            body.contentLength() > MAX_FILE || body.source().request(MAX_FILE + 1) -> PaperFile.TooLarge
            else -> PaperFile.Pdf(body.source().readByteArray())
        }
    }

    /** Sends only what differs, so that nothing is undone that someone else changed meanwhile. */
    fun change(old: PaperDocument, new: PaperDocument): PaperDocument {
        val body = JSONObject()
        fun put(name: String, before: Any?, after: Any?) {
            if (before != after) body.put(name, after ?: JSONObject.NULL)
        }
        put("title", old.title, new.title.trim())
        put("correspondent", old.correspondent, new.correspondent)
        put("document_type", old.type, new.type)
        put("created", old.created?.toString(), new.created?.toString())
        put("archive_serial_number", old.archiveNumber, new.archiveNumber)
        if (old.tags.toSet() != new.tags.toSet()) body.put("tags", JSONArray(new.tags))
        if (body.length() == 0) return old
        return rest.raw("api/documents/${old.id}/", body = body.toString().toBody(), method = "PATCH", timeoutSec = 30) { r ->
            // For example an archive number that another document has.
            if (r.code == 400) throw r.body?.string().orEmpty().firstMessage()?.let { ApiException.Server(it) } ?: ApiException.Http(400)
            document(JSONObject(r.jsonOrThrow()))
        }
    }

    fun rights(): PaperRights? = try {
        val o = JSONObject(get("ui_settings"))
        val all = o.optJSONObject("user")?.optBoolean("is_superuser") == true
        val some = o.optJSONArray("permissions").strings()
        PaperRights(all || "add_document" in some, all || "change_document" in some)
    } catch (_: ApiException.Forbidden) {
        null
    }

    /** Sends a file and returns the id of the task that takes it in. */
    fun upload(document: PaperUpload): String {
        val file = object : RequestBody() {
            override fun contentType() = document.mime.toMediaTypeOrNull()
            override fun contentLength() = document.size
            override fun writeTo(sink: BufferedSink) {
                document.open().source().use(sink::writeAll)
            }
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            if (document.title.isNotBlank()) addFormDataPart("title", document.title.trim())
            document.correspondent?.let { addFormDataPart("correspondent", "$it") }
            document.type?.let { addFormDataPart("document_type", "$it") }
            document.tags.forEach { addFormDataPart("tags", "$it") }
            addFormDataPart("document", document.fileName, file)
        }.build()
        return rest.raw("api/documents/post_document/", body = body, timeoutSec = 180) { r ->
            // For example a kind of file that this server can't read.
            if (r.code == 400) throw r.body?.string().orEmpty().firstMessage()?.let { ApiException.Server(it) } ?: ApiException.Http(400)
            r.jsonOrThrow().trim().trim('"')
        }
    }

    /** Null when the user may not see tasks. */
    fun task(id: String): PaperTask? = try {
        val o = JSONArray(get("tasks", mapOf("task_id" to id))).optJSONObject(0)
        when (o?.text("status")) {
            "SUCCESS" -> PaperTask.Done
            "FAILURE", "REVOKED" -> PaperTask.Failed(o.text("result").take(200))
            else -> PaperTask.Running
        }
    } catch (_: ApiException.Forbidden) {
        null
    }

    /** Django explains a refusal as {"field": ["message"]}. */
    private fun String.firstMessage(): String? = runCatching {
        val o = JSONObject(this)
        o.optJSONArray(o.keys().next())?.optString(0)
    }.getOrNull()?.takeIf { it.isNotBlank() }?.take(200)

    private fun document(o: JSONObject) = PaperDocument(
        id = o.getLong("id"),
        title = o.text("title"),
        correspondent = o.id("correspondent"),
        type = o.id("document_type"),
        tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.optLong(it) } }.orEmpty(),
        created = o.text("created").date(),
        added = o.text("added").date(),
        pages = if (o.isNull("page_count")) 0 else o.optInt("page_count"),
        fileName = o.text("original_file_name"),
        archiveNumber = o.id("archive_serial_number"),
        canChange = o.optBoolean("user_can_change", true),
    )

    private fun JSONObject.id(name: String): Long? = if (isNull(name)) null else optLong(name)

    private fun String.date(): LocalDate? = runCatching { LocalDate.parse(take(10)) }.getOrNull()

    private fun get(path: String, query: Map<String, Any?> = emptyMap()): String =
        rest.raw("api/$path/", query, timeoutSec = 30) { it.jsonOrThrow() }

    private fun Response.jsonOrThrow(): String {
        checkPermission()
        return textOrThrow()
    }

    /** Paperless answers 401 to a wrong token, and 403 when the user lacks a permission. */
    private fun Response.checkPermission() {
        if (code == 401) throw ApiException.Unauthorized()
        if (code == 403) throw ApiException.Forbidden()
    }

    companion object {
        private const val PAGE_SIZE = 50
        private const val MAX_LABELS = 5_000
        private const val API_WITH_TEXT = 10
        private const val FIELDS =
            "id,title,correspondent,document_type,tags,created,added,page_count,original_file_name,archive_serial_number,user_can_change"

        /** A document is held in memory while it is open. */
        internal const val MAX_FILE = 32L * 1024 * 1024
    }
}
