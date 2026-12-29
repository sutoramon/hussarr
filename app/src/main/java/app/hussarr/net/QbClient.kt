package app.hussarr.net

import app.hussarr.data.ServerConfig
import java.util.concurrent.ConcurrentHashMap
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/** Supports qBittorrent 4.x and 5.x. */
class QbClient(private val server: ServerConfig) : DownloadClient {
    private val rest = RestClient(server)

    override fun downloads() = Downloads(torrents(), transfer())

    fun torrents(): List<DownloadJob> = JSONArray(call("torrents/info")).mapObjects { o ->
        val progress = o.optDouble("progress", 0.0).toFloat()
        DownloadJob(
            // "hash" is the id the API expects back; infohash_v1 differs for hybrid torrents.
            id = o.text("hash"),
            name = o.text("name"),
            progress = progress,
            state = parseState(o.text("state")),
            downSpeed = o.optLong("dlspeed"),
            upSpeed = o.optLong("upspeed"),
            size = o.optLong("size"),
            etaSeconds = o.optLong("eta"),
            category = o.text("category"),
        )
    }

    fun transfer(): Speeds {
        val o = JSONObject(call("transfer/info"))
        return Speeds(o.optLong("dl_info_speed"), o.optLong("up_info_speed"))
    }

    /** Finished torrents with the unix time they completed. */
    fun finished(): List<FinishedJob> = JSONArray(call("torrents/info")).mapObjects { o ->
        FinishedJob(o.text("hash"), o.text("name"), o.optLong("completion_on"))
    }.filter { it.completedAt > 0 }

    override fun stop(id: String) = renamed("torrents/stop", "torrents/pause", id)

    override fun start(id: String) = renamed("torrents/start", "torrents/resume", id)

    override fun delete(id: String, deleteFiles: Boolean) {
        call("torrents/delete", RestClient.form("hashes" to id, "deleteFiles" to deleteFiles.toString()))
    }

    override fun add(url: String, category: String) = added(call("torrents/add", RestClient.form(*listOfNotNull("urls" to url, ("category" to category).takeIf { category.isNotEmpty() }).toTypedArray())))

    override fun addFile(name: String, content: ByteArray, category: String) = added(
        call(
            "torrents/add",
            MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("category", category)
                .addFormDataPart("torrents", name, content.toRequestBody("application/x-bittorrent".toMediaType()))
                .build(),
        ),
    )

    private fun added(answer: String) {
        if (answer.trim() == "Fails.") throw ApiException.Rejected()
    }

    override fun pauseAll(): List<String> =
        torrents().filter { !it.stopped && !it.finished }.map { it.id }.also { if (it.isNotEmpty()) stop(it.joinToString("|")) }

    override fun resumeAll(ids: List<String>) = start(ids.joinToString("|"))

    override fun categories(): List<String> = JSONObject(call("torrents/categories")).keys().asSequence().sortedBy { it.lowercase() }.toList()

    override fun setCategory(id: String, category: String) {
        call("torrents/setCategory", RestClient.form("hashes" to id, "category" to category))
    }

    /** Older versions say -1 for no limit. */
    override fun limits(): SpeedLimits {
        fun limit(path: String) = (call(path).trim().toLongOrNull() ?: 0).coerceAtLeast(0)
        return SpeedLimits(limit("transfer/downloadLimit"), limit("transfer/uploadLimit"))
    }

    override fun setLimits(limits: SpeedLimits) {
        call("transfer/setDownloadLimit", RestClient.form("limit" to "${limits.down}"))
        call("transfer/setUploadLimit", RestClient.form("limit" to "${limits.up ?: 0}"))
    }

    /** 5.0 renamed pause/resume to stop/start; older versions answer 404 to the new names. */
    private fun renamed(current: String, legacy: String, hash: String) {
        val form = RestClient.form("hashes" to hash)
        try {
            call(current, form)
        } catch (e: ApiException.Http) {
            if (e.code != 404) throw e
            call(legacy, form)
        }
    }

    /** POST parameters must be in the body: qBittorrent ignores the query string there. */
    private fun call(path: String, body: RequestBody? = null): String {
        val cached = sessions[sessionKey]
        val first = send(path, body, cached ?: login())
        if (first.code != 403 || cached == null) return first.text()
        // The cached session has expired.
        sessions.remove(sessionKey)
        return send(path, body, login()).text()
    }

    private fun send(path: String, body: RequestBody?, cookie: String): Reply =
        rest.raw("api/v2/$path", extraHeaders = mapOf("Cookie" to cookie), body = body) { r ->
            Reply(r.code, runCatching { r.textOrThrow() })
        }

    private fun login(): String {
        val form = RestClient.form("username" to server.username, "password" to server.password)
        val cookie = rest.raw("api/v2/auth/login", body = form) { r -> readLogin(r) }
        sessions[sessionKey] = cookie
        return cookie
    }

    /** Older versions report bad credentials as 200 "Fails."; no cookie means auth is bypassed. */
    private fun readLogin(r: Response): String {
        if (r.textOrThrow().trim().startsWith("Fails")) throw ApiException.Unauthorized()
        return r.headers("Set-Cookie").joinToString("; ") { it.substringBefore(';') }
    }

    private class Reply(val code: Int, private val body: Result<String>) {
        fun text() = body.getOrThrow()
    }

    private val sessionKey = listOf(server.baseUrl, server.username, server.password)

    companion object {
        private val sessions = ConcurrentHashMap<List<String>, String>()

        internal fun parseState(raw: String): JobState = when (raw) {
            "downloading", "forcedDL", "metaDL", "forcedMetaDL" -> JobState.DOWNLOADING
            "uploading", "forcedUP", "stalledUP" -> JobState.SEEDING
            "stalledDL" -> JobState.STALLED
            "queuedDL", "queuedUP" -> JobState.QUEUED
            "stoppedDL", "pausedDL" -> JobState.STOPPED
            "stoppedUP", "pausedUP" -> JobState.COMPLETED
            "checkingDL", "checkingUP", "checkingResumeData", "allocating", "moving" -> JobState.CHECKING
            "error", "missingFiles" -> JobState.ERROR
            else -> JobState.UNKNOWN
        }
    }
}
