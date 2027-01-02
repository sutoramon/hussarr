package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import org.json.JSONArray
import org.json.JSONObject

data class PlayingSession(
    val id: String,
    val user: String,
    val title: String,
    val detail: String,
    val device: String,
    val progress: Float,
    val paused: Boolean,
    /** Whether the player listens to the server. */
    val controllable: Boolean = false,
    /** Plex can only end what is playing. */
    val pausable: Boolean = controllable,
)

/** Emby and Jellyfin, which still share the parts used here. */
class MediaServerClient(server: ServerConfig) : PlayerLibrary {
    private val jellyfin = server.serverType == ServerType.JELLYFIN
    private val prefix = if (jellyfin) "" else "emby/"
    private val rest = RestClient(
        server,
        if (jellyfin) {
            mapOf("Authorization" to "MediaBrowser Token=\"${server.apiKey.trim()}\"")
        } else {
            mapOf("X-Emby-Token" to server.apiKey)
        },
    )

    fun version(): String = JSONObject(rest.get("${prefix}System/Info")).text("Version")

    fun playing(): List<PlayingSession> = JSONArray(rest.get("${prefix}Sessions")).mapObjects { s ->
        val item = s.optJSONObject("NowPlayingItem") ?: return@mapObjects null
        val state = s.optJSONObject("PlayState")
        val length = item.optLong("RunTimeTicks")
        val series = item.text("SeriesName")
        val number = "S%02dE%02d".format(item.optInt("ParentIndexNumber"), item.optInt("IndexNumber"))
        PlayingSession(
            id = s.text("Id"),
            user = s.text("UserName"),
            title = series.ifBlank { item.text("Name") },
            detail = if (series.isBlank()) item.optInt("ProductionYear").takeIf { it > 0 }?.toString().orEmpty() else "$number  ${item.text("Name")}",
            device = s.text("DeviceName"),
            progress = if (length > 0) ((state?.optLong("PositionTicks") ?: 0).toFloat() / length).coerceIn(0f, 1f) else 0f,
            paused = state?.optBoolean("IsPaused") ?: false,
            controllable = s.text("Id").isNotBlank() && (s.optBoolean("SupportsRemoteControl") || s.optBoolean("SupportsMediaControl")),
        )
    }.filterNotNull()

    fun setPaused(session: String, paused: Boolean) = command(session, if (paused) "Pause" else "Unpause")

    fun stop(session: String) = command(session, "Stop")

    override fun look(sought: Sought): InPlayer {
        val item = find(sought) ?: return InPlayer(false)
        if (!sought.tv) return InPlayer(true)
        val episodes = items(mapOf("ParentId" to item.text("Id"), "IncludeItemTypes" to "Episode"))
            // Some list what they only know about.
            .filter { it.text("LocationType") != "Virtual" }
            .flatMap { e -> (e.optInt("IndexNumber")..maxOf(e.optInt("IndexNumber"), e.optInt("IndexNumberEnd"))).map { e.optInt("ParentIndexNumber") to it } }
        return InPlayer(true, episodes.toSet())
    }

    /** By its ids, then by its names, and as the last way among all: the player may have it in another language. */
    private fun find(sought: Sought): JSONObject? {
        val kind = mapOf("IncludeItemTypes" to if (sought.tv) "Series" else "Movie", "Fields" to "ProviderIds,ProductionYear")
        val byId = if (jellyfin) {
            emptyList()
        } else {
            listOf("imdb" to sought.imdb, "tmdb" to sought.tmdb, "tvdb" to sought.tvdb).filter { (_, id) -> "$id" !in setOf("", "0") }.map { (name, id) -> mapOf("AnyProviderIdEquals" to "$name.$id") }
        }
        return (byId + sought.titles.map { mapOf("SearchTerm" to it) } + emptyMap<String, Any?>()).firstNotNullOfOrNull { way ->
            items(kind + way).firstOrNull { o ->
                val ids = o.optJSONObject("ProviderIds")
                sought.isThis(ids?.keys()?.asSequence()?.associate { it.lowercase() to ids.text(it) }.orEmpty(), o.text("Name"), o.optInt("ProductionYear"))
            }
        }
    }

    private fun items(query: Map<String, Any?>): List<JSONObject> =
        JSONObject(rest.get("${prefix}Items", mapOf("Recursive" to true, "EnableImages" to false, "EnableUserData" to false) + query, timeoutSec = 30)).optJSONArray("Items")?.mapObjects { it }.orEmpty()

    override fun scan() = rest.send("POST", "${prefix}Library/Refresh", timeoutSec = 60)

    private fun command(session: String, name: String) = rest.send("POST", "${prefix}Sessions/$session/Playing/$name")
}
