package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import org.json.JSONArray
import org.json.JSONObject

data class SearchResult(
    val title: String,
    val size: Long,
    val indexer: String,
    /** Null for usenet, which has none. */
    val seeders: Int?,
    val published: String,
    /** Magnet link when the indexer offers one, otherwise the address of the .torrent or .nzb. */
    val link: String,
    val usenet: Boolean = false,
    val guid: String = link,
    val indexerId: Long = 0,
)

interface IndexerClient {
    fun search(query: String): List<SearchResult>

    companion object {
        val TYPES = setOf(ServerType.PROWLARR, ServerType.JACKETT)

        fun of(server: ServerConfig): IndexerClient =
            if (server.serverType == ServerType.PROWLARR) ProwlarrClient(server) else JackettClient(server)
    }
}

class JackettClient(private val server: ServerConfig) : IndexerClient {
    private val rest = RestClient(server)

    override fun search(query: String): List<SearchResult> {
        val params = mapOf("apikey" to server.apiKey.trim(), "Query" to query)
        val body = JSONObject(rest.get("api/v2.0/indexers/all/results", params, timeoutSec = 90))
        return (body.optJSONArray("Results") ?: JSONArray()).mapObjects { o ->
            SearchResult(
                title = o.text("Title"),
                size = o.optLong("Size"),
                indexer = o.text("Tracker"),
                seeders = o.optInt("Seeders"),
                published = o.text("PublishDate"),
                link = o.text("MagnetUri").ifBlank { o.text("Link") },
            )
        }.sortedByDescending { it.seeders }
    }

    /** Checks the key through the capabilities call, which does not query any indexer. */
    fun check() {
        val params = mapOf("apikey" to server.apiKey.trim(), "t" to "caps")
        val body = rest.get("api/v2.0/indexers/all/results/torznab/api", params)
        if ("<error" in body) throw ApiException.Unauthorized()
        if ("<caps" !in body) throw ApiException.BadResponse()
    }
}

class ProwlarrClient(server: ServerConfig) : IndexerClient {
    private val rest = RestClient(server, mapOf("X-Api-Key" to server.apiKey))

    fun version(): String = JSONObject(rest.get("api/v1/system/status")).text("version")

    override fun search(query: String): List<SearchResult> =
        JSONArray(rest.get("api/v1/search", mapOf("query" to query, "type" to "search"), timeoutSec = 90)).mapObjects { o ->
            val usenet = o.text("protocol") == "usenet"
            SearchResult(
                title = o.text("title"),
                size = o.optLong("size"),
                indexer = o.text("indexer"),
                seeders = if (usenet) null else o.optInt("seeders"),
                published = o.text("publishDate"),
                link = o.text("magnetUrl").ifBlank { o.text("downloadUrl") },
                usenet = usenet,
                guid = o.text("guid"),
                indexerId = o.optLong("indexerId"),
            )
        }.sortedByDescending { it.seeders ?: 0 }

    /** Hands the result to the download client that is set up in Prowlarr itself. */
    fun grab(result: SearchResult) {
        val body = JSONObject().put("guid", result.guid).put("indexerId", result.indexerId)
        rest.postJson("api/v1/search", body, timeoutSec = 60)
    }
}
