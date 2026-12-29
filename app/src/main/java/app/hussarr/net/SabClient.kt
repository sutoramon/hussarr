package app.hussarr.net

import app.hussarr.data.ServerConfig
import org.json.JSONObject

/** SABnzbd. Everything is a GET on one address, chosen by the "mode" parameter. */
class SabClient(private val server: ServerConfig) : DownloadClient {
    private val rest = RestClient(server)

    fun version(): String {
        // "version" answers without a key, so ask for something protected first.
        call("queue", "limit" to 1)
        return call("version").text("version")
    }

    override fun downloads(): Downloads {
        val queue = call("queue").optJSONObject("queue") ?: throw ApiException.BadResponse()
        val speed = (queue.optDouble("kbpersec", 0.0) * 1024).toLong()
        val jobs = queue.optJSONArray("slots")?.mapObjects { o ->
            val total = o.optDouble("mb", 0.0)
            val left = o.optDouble("mbleft", 0.0)
            val state = parseState(o.text("status"))
            DownloadJob(
                id = o.text("nzo_id"),
                name = o.text("filename"),
                progress = if (total > 0) ((total - left) / total).toFloat() else 0f,
                state = if (queue.optBoolean("paused") && state != JobState.CHECKING) JobState.STOPPED else state,
                // SABnzbd downloads one job at a time and reports one speed.
                downSpeed = if (state == JobState.DOWNLOADING) speed else 0,
                upSpeed = 0,
                size = (total * 1024 * 1024).toLong(),
                etaSeconds = parseTimeLeft(o.text("timeleft")),
            )
        }.orEmpty()
        return Downloads(jobs, Speeds(speed, null))
    }

    /** Jobs that ended, newest first, with the unix time of the end. */
    fun finished(limit: Int): List<FinishedJob> {
        val slots = call("history", "limit" to limit).optJSONObject("history")?.optJSONArray("slots")
        return slots?.mapObjects { o ->
            FinishedJob(o.text("nzo_id"), o.text("name"), o.optLong("completed"), failed = o.text("status") == "Failed")
        }.orEmpty().filter { it.completedAt > 0 }
    }

    override fun stop(id: String) = queueAction("pause", id)

    override fun start(id: String) {
        // A paused queue holds back every job, so continuing one has to release it as well.
        if (call("queue", "limit" to 1).optJSONObject("queue")?.optBoolean("paused") == true) call("resume")
        queueAction("resume", id)
    }

    override fun delete(id: String, deleteFiles: Boolean) =
        queueAction("delete", id, "del_files" to if (deleteFiles) 1 else 0)

    override fun add(url: String) {
        call("addurl", "name" to url)
    }

    private fun queueAction(name: String, id: String, vararg more: Pair<String, Any?>) {
        call("queue", "name" to name, "value" to id, *more)
    }

    private fun call(mode: String, vararg params: Pair<String, Any?>): JSONObject {
        val query = mapOf("mode" to mode, "output" to "json", "apikey" to server.apiKey.trim(), *params)
        val reply = JSONObject(rest.get("api", query))
        if (reply.has("status") && !reply.optBoolean("status", true)) {
            val error = reply.text("error")
            throw when {
                "api key" in error.lowercase() -> ApiException.Unauthorized()
                error.isBlank() -> ApiException.Rejected()
                else -> ApiException.Server(error.take(200))
            }
        }
        return reply
    }

    companion object {
        internal fun parseState(raw: String): JobState = when (raw) {
            "Downloading", "Fetching", "Grabbing" -> JobState.DOWNLOADING
            "Queued", "Propagating" -> JobState.QUEUED
            "Paused" -> JobState.STOPPED
            "Checking", "QuickCheck", "Verifying", "Repairing", "Extracting", "Moving", "Running" -> JobState.CHECKING
            "Failed" -> JobState.ERROR
            else -> JobState.UNKNOWN
        }

        /** "0:12:34" or "1:02:03:04" with days. */
        internal fun parseTimeLeft(raw: String): Long =
            raw.split(':').map { it.toLongOrNull() ?: return 0 }.let { parts ->
                val seconds = parts.takeLast(3).fold(0L) { total, part -> total * 60 + part }
                seconds + (if (parts.size > 3) parts[parts.size - 4] * 86_400 else 0)
            }
    }
}

data class FinishedJob(val id: String, val name: String, val completedAt: Long, val failed: Boolean = false)
