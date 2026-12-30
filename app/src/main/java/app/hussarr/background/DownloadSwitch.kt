package app.hussarr.background

import android.content.Context
import app.hussarr.data.ServerConfig
import app.hussarr.net.DownloadClient
import app.hussarr.net.apiCall
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/** What the tile stopped, by server, so that it later starts only that and nothing the user had stopped. */
data class StoppedDownloads(val jobs: Map<Long, List<String>> = emptyMap()) {
    fun toJson(): String = JSONObject(jobs.map { (id, list) -> "$id" to JSONArray(list) }.toMap()).toString()

    companion object {
        fun fromJson(text: String?): StoppedDownloads = runCatching {
            val o = JSONObject(text!!)
            StoppedDownloads(o.keys().asSequence().associate { id -> id.toLong() to o.getJSONArray(id).let { a -> (0 until a.length()).map(a::getString) } })
        }.getOrDefault(StoppedDownloads())
    }
}

/** Remembers it for the tile and the widget, which are two buttons for the same thing. */
class StoppedStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tile", Context.MODE_PRIVATE)
    var value: StoppedDownloads
        get() = StoppedDownloads.fromJson(prefs.getString("stopped", null))
        set(value) = prefs.edit().putString("stopped", value.toJson()).apply()
}

/** Stops everything that is downloading, or starts it again. Throws when no client could be reached. */
suspend fun switchDownloads(servers: List<ServerConfig>, stopped: StoppedDownloads): StoppedDownloads = coroutineScope {
    val stopping = stopped.jobs.isEmpty()
    val results = servers.filter { if (stopping) it.serverType in DownloadClient.TYPES else it.id in stopped.jobs }.map { s ->
        async {
            s.id to apiCall {
                val client = DownloadClient.of(s)
                if (stopping) client.pauseAll() else emptyList<String>().also { client.resumeAll(stopped.jobs.getValue(s.id)) }
            }
        }
    }.awaitAll().toMap()
    if (results.isNotEmpty() && results.values.all { it.isFailure }) throw results.values.first().exceptionOrNull()!!
    // A client that could not be reached still has to be started later.
    StoppedDownloads(results.mapValues { (id, r) -> r.getOrElse { stopped.jobs[id].orEmpty() } }.filterValues { it.isNotEmpty() })
}
