package app.hussarr.net

import app.hussarr.data.ServerConfig
import org.json.JSONObject

data class MediaRequest(val id: Long, val tv: Boolean, val tmdbId: Long, val user: String, val created: String, val is4k: Boolean)

data class MediaDetails(val title: String, val year: String, val overview: String, val poster: String)

/** Seerr, and its predecessors Overseerr and Jellyseerr. */
class SeerrClient(server: ServerConfig) {
    private val rest = RestClient(server, mapOf("X-Api-Key" to server.apiKey))

    fun version(): String {
        // The status call is public, so check the key with a protected one first.
        rest.get("api/v1/auth/me")
        return JSONObject(rest.get("api/v1/status")).text("version")
    }

    fun pending(): List<MediaRequest> {
        val query = mapOf("filter" to "pending", "take" to 50, "sort" to "added")
        return JSONObject(rest.get("api/v1/request", query)).optJSONArray("results")?.mapObjects { o ->
            MediaRequest(
                id = o.optLong("id"),
                tv = o.text("type") == "tv" || o.optJSONObject("media")?.text("mediaType") == "tv",
                tmdbId = o.optJSONObject("media")?.optLong("tmdbId") ?: 0,
                user = o.optJSONObject("requestedBy")?.text("displayName").orEmpty(),
                created = o.text("createdAt"),
                is4k = o.optBoolean("is4k"),
            )
        }.orEmpty()
    }

    /** Requests only carry an id; titles and artwork come from here. */
    fun details(request: MediaRequest): MediaDetails {
        val o = JSONObject(rest.get("api/v1/${if (request.tv) "tv" else "movie"}/${request.tmdbId}"))
        return MediaDetails(
            title = o.text(if (request.tv) "name" else "title"),
            year = o.text(if (request.tv) "firstAirDate" else "releaseDate").take(4),
            overview = o.text("overview"),
            poster = o.text("posterPath").let { if (it.isBlank()) "" else "https://image.tmdb.org/t/p/w342$it" },
        )
    }

    fun decide(request: MediaRequest, approve: Boolean) =
        rest.send("POST", "api/v1/request/${request.id}/${if (approve) "approve" else "decline"}", timeoutSec = 60)
}
