package app.hussarr.net

import app.hussarr.data.ServerConfig
import org.json.JSONObject

/** [FAILED]: Seerr could not hand it over to Sonarr or Radarr. */
enum class RequestState { PENDING, APPROVED, DECLINED, FAILED, COMPLETED }

data class MediaRequest(
    val id: Long, val tv: Boolean, val tmdbId: Long, val user: String, val created: String, val is4k: Boolean,
    val state: RequestState = RequestState.PENDING,
    /** Whether all of it can be watched, as far as Seerr knows. */
    val available: Boolean = false,
    /** By which Sonarr knows a series; 0 if Seerr does not say. */
    val tvdbId: Long = 0,
    /** Its id in the library of Sonarr or Radarr. */
    val libraryId: Long = 0,
)

data class MediaDetails(val title: String, val year: String, val overview: String, val poster: String, val tvdbId: Long = 0)

/** Seerr, and its predecessors Overseerr and Jellyseerr. */
class SeerrClient(server: ServerConfig) {
    private val rest = RestClient(server, mapOf("X-Api-Key" to server.apiKey))

    fun version(): String {
        // The status call is public, so check the key with a protected one first.
        rest.get("api/v1/auth/me")
        return JSONObject(rest.get("api/v1/status")).text("version")
    }

    fun pending(): List<MediaRequest> = requests("pending")

    /** The latest, whatever became of them. */
    fun all(): List<MediaRequest> = requests("all")

    private fun requests(filter: String): List<MediaRequest> {
        val query = mapOf("filter" to filter, "take" to 50, "sort" to "added")
        return JSONObject(rest.get("api/v1/request", query)).optJSONArray("results")?.mapObjects { o ->
            val media = o.optJSONObject("media")
            val is4k = o.optBoolean("is4k")
            MediaRequest(
                id = o.optLong("id"),
                tv = o.text("type") == "tv" || media?.text("mediaType") == "tv",
                tmdbId = media?.optLong("tmdbId") ?: 0,
                user = o.optJSONObject("requestedBy")?.text("displayName").orEmpty(),
                created = o.text("createdAt"),
                is4k = is4k,
                state = RequestState.entries.getOrElse(o.optInt("status") - 1) { RequestState.PENDING },
                available = media?.optInt(if (is4k) "status4k" else "status") == AVAILABLE,
                tvdbId = media?.optLong("tvdbId") ?: 0,
                libraryId = media?.optLong(if (is4k) "externalServiceId4k" else "externalServiceId") ?: 0,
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
            tvdbId = o.optJSONObject("externalIds")?.optLong("tvdbId") ?: 0,
        )
    }

    fun decide(request: MediaRequest, approve: Boolean) =
        rest.send("POST", "api/v1/request/${request.id}/${if (approve) "approve" else "decline"}", timeoutSec = 60)

    /** Only for requests that failed. */
    fun retry(request: MediaRequest) = rest.send("POST", "api/v1/request/${request.id}/retry", timeoutSec = 60)

    private companion object {
        const val AVAILABLE = 5
    }
}
