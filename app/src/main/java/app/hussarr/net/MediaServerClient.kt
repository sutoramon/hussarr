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
class MediaServerClient(server: ServerConfig) {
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

    private fun command(session: String, name: String) = rest.send("POST", "${prefix}Sessions/$session/Playing/$name")
}
