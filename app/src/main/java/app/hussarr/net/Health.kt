package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import org.json.JSONArray

/** What a service itself finds wrong with its setup. */
data class HealthIssue(
    /** Name of the check, for example IndexerStatusCheck. */
    val source: String,
    val serious: Boolean,
    /** In the language of the service. */
    val message: String,
    /** A page of its documentation, or empty. */
    val help: String,
)

/** Sonarr, Radarr, Lidarr and Prowlarr check themselves all the time and keep a list. */
class HealthClient(private val server: ServerConfig) {
    private val rest = RestClient(server, mapOf("X-Api-Key" to server.apiKey.trim()))

    fun issues(): List<HealthIssue> {
        val version = if (server.serverType == ServerType.SONARR || server.serverType == ServerType.RADARR) "v3" else "v1"
        return JSONArray(rest.get("api/$version/health")).mapObjects { o ->
            HealthIssue(o.text("source"), o.text("type") == "error", o.text("message"), o.text("wikiUrl").takeIf { it.startsWith("https://") }.orEmpty())
                .takeIf { o.text("type") in setOf("warning", "error") && it.source !in ADVICE_ONLY && it.message.isNotBlank() }
        }.filterNotNull()
    }

    companion object {
        val TYPES = setOf(ServerType.SONARR, ServerType.RADARR, ServerType.LIDARR, ServerType.PROWLARR)

        /** Good advice, but nothing is broken. */
        private val ADVICE_ONLY = setOf("UpdateCheck", "ApiKeyValidationCheck", "AllowedHostsCheck", "ReleaseBranchCheck", "PackageGlobalMessageCheck")
    }
}
