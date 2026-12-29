package app.hussarr.net

import app.hussarr.data.ServerConfig
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class Artist(
    val id: Long,
    val name: String,
    val sortName: String,
    val overview: String,
    val genres: List<String>,
    val monitored: Boolean,
    val poster: String,
    val fanart: String,
    val albums: Int,
    val tracks: Int,
    /** Tracks of the albums that are monitored. */
    val tracksExpected: Int,
    val sizeOnDisk: Long,
    val added: String,
) {
    val missing: Boolean get() = tracks < tracksExpected
}

data class Album(
    val id: Long,
    val title: String,
    /** As the server puts it: Album, Single, EP… */
    val type: String,
    val released: LocalDate?,
    val monitored: Boolean,
    val cover: String,
    val tracks: Int,
    val tracksExpected: Int,
)

/** Found online. [libraryId] is set when the server already has it. */
data class ArtistCandidate(val artist: Artist, val libraryId: Long?, internal val source: JSONObject)

data class MusicOptions(val quality: List<ArrOption>, val metadata: List<ArrOption>, val folders: List<ArrFolder>)

/** Which albums to look for when an artist is added; the names are the API's own. */
enum class AlbumChoice(val api: String) { ALL("all"), FUTURE("future"), LATEST("latest"), FIRST("first"), NONE("none") }

/** Lidarr. Its queue and history have the shape of Sonarr's, see [ArrClient]. */
class MusicClient(server: ServerConfig) {
    private val rest = RestClient(server, mapOf("X-Api-Key" to server.apiKey))

    fun version(): String = JSONObject(rest.get("api/v1/system/status")).text("version")

    fun artists(): List<Artist> = JSONArray(rest.get("api/v1/artist", timeoutSec = 30)).mapObjects(::artist)

    fun albums(artist: Long): List<Album> = JSONArray(rest.get("api/v1/album", mapOf("artistId" to artist), timeoutSec = 30)).mapObjects { o ->
        val stats = o.optJSONObject("statistics")
        Album(
            id = o.optLong("id"),
            title = o.text("title"),
            type = o.text("albumType"),
            released = runCatching { LocalDate.parse(o.text("releaseDate").take(10)) }.getOrNull(),
            monitored = o.optBoolean("monitored"),
            cover = o.image("cover"),
            tracks = stats?.optInt("trackFileCount") ?: 0,
            tracksExpected = stats?.optInt("totalTrackCount") ?: 0,
        )
    }.sortedByDescending { it.released ?: LocalDate.MIN }

    fun lookup(term: String): List<ArtistCandidate> = JSONArray(rest.get("api/v1/artist/lookup", mapOf("term" to term), timeoutSec = 60)).mapObjects { o ->
        ArtistCandidate(artist(o), o.optLong("id").takeIf { it > 0 }, o)
    }

    fun options(): MusicOptions {
        fun list(path: String) = JSONArray(rest.get("api/v1/$path")).mapObjects { ArrOption(it.optInt("id"), it.text("name")) }
        // The profile without anything is Lidarr's own, for artists that shall have no albums.
        return MusicOptions(
            list("qualityprofile"), list("metadataprofile").sortedBy { it.name == "None" },
            JSONArray(rest.get("api/v1/rootfolder")).mapObjects { ArrFolder(it.text("path"), it.optLong("freeSpace")) },
        )
    }

    /** Returns the id in the library. */
    fun add(candidate: ArtistCandidate, quality: Int, metadata: Int, folder: String, albums: AlbumChoice, search: Boolean): Long {
        // The API expects the looked-up object back with the choices filled in.
        val body = JSONObject(candidate.source.toString())
            .put("qualityProfileId", quality).put("metadataProfileId", metadata).put("rootFolderPath", folder)
            .put("monitored", albums != AlbumChoice.NONE)
            .put("addOptions", JSONObject().put("monitor", albums.api).put("searchForMissingAlbums", search))
        return JSONObject(rest.postJson("api/v1/artist", body, timeoutSec = 60)).optLong("id")
    }

    fun setMonitored(artist: Long, on: Boolean) {
        // Updates replace the whole object, so start from the current one.
        rest.putJson("api/v1/artist/$artist", JSONObject(rest.get("api/v1/artist/$artist")).put("monitored", on))
    }

    fun setAlbumMonitored(album: Long, on: Boolean) {
        rest.putJson("api/v1/album/monitor", JSONObject().put("albumIds", JSONArray().put(album)).put("monitored", on))
    }

    /** The server searches all indexers and takes the best match by itself. */
    fun search(artist: Long) = command(JSONObject().put("name", "ArtistSearch").put("artistId", artist))

    fun searchAlbum(album: Long) = command(JSONObject().put("name", "AlbumSearch").put("albumIds", JSONArray().put(album)))

    fun delete(artist: Long, files: Boolean) = rest.send("DELETE", "api/v1/artist/$artist", mapOf("deleteFiles" to files), timeoutSec = 60)

    private fun command(body: JSONObject) {
        rest.postJson("api/v1/command", body)
    }

    private fun artist(o: JSONObject): Artist {
        val stats = o.optJSONObject("statistics")
        val name = o.text("artistName")
        return Artist(
            id = o.optLong("id"),
            name = name,
            sortName = o.text("sortName").ifBlank { name.lowercase() },
            overview = o.text("overview"),
            genres = o.optJSONArray("genres").strings(),
            monitored = o.optBoolean("monitored"),
            poster = o.image("poster").ifBlank { o.text("remotePoster") },
            fanart = o.image("fanart"),
            albums = stats?.optInt("albumCount") ?: 0,
            tracks = stats?.optInt("trackFileCount") ?: 0,
            tracksExpected = stats?.optInt("trackCount") ?: 0,
            sizeOnDisk = stats?.optLong("sizeOnDisk") ?: 0,
            added = o.text("added"),
        )
    }

    private fun JSONObject.image(type: String): String =
        optJSONArray("images")?.mapObjects { it }?.firstOrNull { it.text("coverType") == type }?.text("remoteUrl").orEmpty()
}
