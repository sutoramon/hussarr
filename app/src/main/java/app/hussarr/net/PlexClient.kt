package app.hussarr.net

import app.hussarr.data.ServerConfig
import org.json.JSONObject
import java.util.Collections

data class PlexItem(
    val id: String,
    /** "movie", "show", "artist", "album" and so on. */
    val type: String,
    val title: String,
    /** The artist of an album. */
    val parent: String = "",
    val year: Int = 0,
    val poster: String = "",
    val summary: String = "",
    val rating: Double = 0.0,
    val minutes: Int = 0,
    /** Episodes of a series. */
    val episodes: Int = 0,
    val studio: String = "",
)

data class PlexLibrary(val id: String, val title: String, val type: String, val total: Int, val newest: List<PlexItem>)

/** [playing] is null for a token that is not the owner's: only that one may see who watches. */
data class PlexHome(val name: String, val playing: List<PlayingSession>?, val libraries: List<PlexLibrary>)

/** A poster that only the server's token can open. */
data class PlexPoster(val server: ServerConfig, val path: String)

/** Plex Media Server, with the token of its owner. */
class PlexClient(private val server: ServerConfig) : PlayerLibrary {
    private val rest = RestClient(
        server,
        mapOf("Accept" to "application/json", "X-Plex-Token" to server.apiKey, "X-Plex-Client-Identifier" to "hussarr", "X-Plex-Product" to "Hussarr"),
    )

    private fun ask(path: String, query: Map<String, Any?> = emptyMap(), headers: Map<String, String> = emptyMap()): JSONObject =
        JSONObject(rest.raw(path, query, headers) { it.textOrThrow() }).optJSONObject("MediaContainer") ?: JSONObject()

    fun version(): String = ask("").text("version").substringBefore('-')

    fun home(): PlexHome = PlexHome(ask("").text("friendlyName"), playing(), libraries())

    fun libraries(): List<PlexLibrary> = ask("library/sections").optJSONArray("Directory")?.mapObjects { d ->
        val id = d.text("key")
        val page = ask("library/sections/$id/all", mapOf("sort" to "addedAt:desc"), mapOf("X-Plex-Container-Start" to "0", "X-Plex-Container-Size" to "$NEWEST"))
        val newest = page.optJSONArray("Metadata")?.mapObjects(::item).orEmpty()
        PlexLibrary(id, d.text("title"), d.text("type"), page.optInt("totalSize", page.optInt("size", newest.size)), newest.take(NEWEST))
    }.orEmpty()

    fun playing(): List<PlayingSession>? {
        val list = try {
            ask("status/sessions").optJSONArray("Metadata")
        } catch (_: ApiException.Unauthorized) {
            return null
        } catch (_: ApiException.Forbidden) {
            return null
        }
        return list?.mapObjects { o ->
            val player = o.optJSONObject("Player")
            val length = o.optLong("duration")
            val above = o.text("grandparentTitle")
            val session = o.optJSONObject("Session")?.text("id").orEmpty()
            PlayingSession(
                id = session,
                user = o.optJSONObject("User")?.text("title").orEmpty(),
                title = if (o.text("type") == "track") o.text("title") else above.ifBlank { o.text("title") },
                detail = when {
                    o.text("type") == "track" -> above
                    above.isNotBlank() -> "S%02dE%02d  %s".format(o.optInt("parentIndex"), o.optInt("index"), o.text("title"))
                    else -> o.optInt("year").takeIf { it > 0 }?.toString().orEmpty()
                },
                device = player?.text("title").orEmpty().ifBlank { player?.text("product").orEmpty() },
                progress = if (length > 0) (o.optLong("viewOffset").toFloat() / length).coerceIn(0f, 1f) else 0f,
                paused = player?.text("state") == "paused",
                controllable = session.isNotBlank() && server.id to server.baseUrl !in without,
                // The server has no request for it.
                pausable = false,
            )
        }.orEmpty()
    }

    /** Not every Plex server may do this; one that refused is not asked again. */
    fun stop(session: String, reason: String) {
        try {
            rest.send("POST", "status/sessions/terminate", mapOf("sessionId" to session, "reason" to reason))
        } catch (e: ApiException) {
            if (e !is ApiException.Unauthorized && e !is ApiException.Forbidden) throw e
            without += server.id to server.baseUrl
            throw ApiException.NotOffered()
        }
    }

    fun search(text: String): List<PlexItem> = ask("hubs/search", mapOf("query" to text, "limit" to 12)).optJSONArray("Hub")?.mapObjects { hub ->
        listOf("Metadata", "Directory").flatMap { hub.optJSONArray(it)?.mapObjects(::item).orEmpty() }
    }.orEmpty().flatten().filter { it.type in FOUND && it.id.isNotBlank() }.distinctBy { it.id }

    override fun look(sought: Sought): InPlayer {
        val type = if (sought.tv) "show" else "movie"
        val sections = ask("library/sections").optJSONArray("Directory")?.mapObjects { it }.orEmpty().filter { it.text("type") == type }
        // Titles can be in another language here; only the ids of the databases are sure.
        val item = sections.firstNotNullOfOrNull { s ->
            ask("library/sections/${s.text("key")}/all", mapOf("includeGuids" to 1)).optJSONArray("Metadata")?.mapObjects { it }.orEmpty().firstOrNull { o ->
                val ids = o.optJSONArray("Guid")?.mapObjects { it.text("id") }.orEmpty().filter { "://" in it }.associate { it.substringBefore("://") to it.substringAfter("://") }
                sought.isThis(ids, o.text("title"), o.optInt("year"))
            }
        } ?: return InPlayer(false)
        if (!sought.tv) return InPlayer(true)
        val episodes = ask("library/metadata/${item.text("ratingKey")}/allLeaves").optJSONArray("Metadata")?.mapObjects { it.optInt("parentIndex") to it.optInt("index") }.orEmpty()
        return InPlayer(true, episodes.toSet())
    }

    override fun scan() = ask("library/sections").optJSONArray("Directory")?.mapObjects { it }.orEmpty().filter { it.text("type") in setOf("movie", "show") }
        .forEach { rest.send("GET", "library/sections/${it.text("key")}/refresh") }

    /** Made small by the server; if it can't, the original. */
    fun poster(path: String): ByteArray {
        val small = runCatching { bytes("photo/:/transcode", mapOf("width" to 300, "height" to 450, "minSize" to 1, "upscale" to 0, "url" to path)) }
        return small.getOrNull() ?: bytes(path.trimStart('/'), emptyMap())
    }

    private fun bytes(path: String, query: Map<String, Any?>): ByteArray =
        rest.raw(path, query, mapOf("Accept" to "image/*")) { r -> if (r.isSuccessful) r.body?.bytes() ?: ByteArray(0) else throw ApiException.Http(r.code) }

    private fun item(o: JSONObject) = PlexItem(
        id = o.text("ratingKey"), type = o.text("type"), title = o.text("title"), parent = o.text("parentTitle"), year = o.optInt("year"),
        poster = o.text("thumb"), summary = o.text("summary"), rating = o.optDouble("rating", 0.0).takeIf { it.isFinite() && it > 0 } ?: o.optDouble("audienceRating", 0.0).takeIf { it.isFinite() } ?: 0.0,
        minutes = (o.optLong("duration") / 60_000).toInt(), episodes = if (o.text("type") == "show") o.optInt("leafCount") else 0, studio = o.text("studio"),
    )

    private companion object {
        const val NEWEST = 15
        val FOUND = setOf("movie", "show", "artist", "album")
        val without: MutableSet<Pair<Long, String>> = Collections.synchronizedSet(mutableSetOf())
    }
}
