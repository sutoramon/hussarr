package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType

/** A movie or series to look for in a player, by all the names it may have there. */
data class Sought(val tv: Boolean, val title: String, val originalTitle: String, val year: Int, val imdb: String, val tmdb: Long, val tvdb: Long) {
    val titles: List<String> get() = listOf(title, originalTitle).filter { it.isNotBlank() }.distinct()

    /** [ids] by the name of the database in small letters. An id decides; only without one do title and year. */
    fun isThis(ids: Map<String, String>, name: String, year: Int): Boolean {
        val mine = mapOf("imdb" to imdb, "tmdb" to tmdb.text(), "tvdb" to tvdb.text()).filterValues { it.isNotBlank() }
        val common = mine.keys.filter { !ids[it].isNullOrBlank() }
        if (common.isNotEmpty()) return common.any { ids[it].equals(mine[it], ignoreCase = true) }
        return titles.any { it.equals(name, ignoreCase = true) } && (year == 0 || this.year == 0 || year == this.year)
    }

    private fun Long.text() = if (this > 0) toString() else ""
}

/** Whether a player has a title; for a series also which episodes, as season and number. */
data class InPlayer(val found: Boolean, val episodes: Set<Pair<Int, Int>> = emptySet())

/** What the app asks a player about its library. */
interface PlayerLibrary {
    fun look(sought: Sought): InPlayer
    /** Starts looking for new files in all libraries. */
    fun scan()

    companion object {
        val TYPES = setOf(ServerType.EMBY, ServerType.JELLYFIN, ServerType.PLEX)

        fun of(server: ServerConfig): PlayerLibrary = if (server.serverType == ServerType.PLEX) PlexClient(server) else MediaServerClient(server)
    }
}
