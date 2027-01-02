package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ArrSeason(val number: Int, val monitored: Boolean, val episodeFiles: Int, val episodes: Int)

data class ArrItem(
    val id: Long,
    val title: String,
    val sortTitle: String,
    val year: Int,
    val overview: String,
    val monitored: Boolean,
    val rating: Double,
    val poster: String,
    val fanart: String,
    /** Network for series, studio for movies. */
    val studio: String,
    val runtimeMinutes: Int,
    val added: String,
    val sizeOnDisk: Long,
    /** Files present / files expected; a movie counts as one file. */
    val files: Int,
    val filesExpected: Int,
    val seasons: List<ArrSeason> = emptyList(),
    val about: ArrAbout = ArrAbout(),
    /** The file of a movie; series have theirs with the episodes. */
    val file: MediaFile? = null,
    /** Whether a movie is out, as the server sees it. */
    val released: Boolean = true,
) {
    val missing: Boolean get() = files < filesExpected
}

/** Facts that only the detail page shows. */
data class ArrAbout(
    val originalTitle: String = "",
    val originalLanguage: String = "",
    val genres: List<String> = emptyList(),
    val certification: String = "",
    /** As the server puts it: continuing, ended, upcoming, released, inCinemas… */
    val status: String = "",
    val ratings: List<Rating> = emptyList(),
    val collection: String = "",
    val inCinemas: LocalDate? = null,
    val digitalRelease: LocalDate? = null,
    val physicalRelease: LocalDate? = null,
    val firstAired: LocalDate? = null,
    val nextAiring: LocalDate? = null,
    val path: String = "",
    val profileId: Int = 0,
    val imdbId: String = "",
    val tmdbId: Long = 0,
    val tvdbId: Long = 0,
    val youTubeId: String = "",
)

/** [percent] tells scores out of 100 from those out of 10. */
data class Rating(val source: String, val value: Double, val percent: Boolean)

data class MediaFile(
    val id: Long,
    val name: String,
    val size: Long,
    val added: String,
    val quality: String,
    val resolution: String,
    val videoCodec: String,
    val dynamicRange: String,
    val audioCodec: String,
    val audioChannels: String,
    val audioLanguages: List<String>,
    val subtitles: List<String>,
    val releaseGroup: String,
)

data class CastMember(val name: String, val role: String, val photo: String)

data class ArrRelease(
    val guid: String,
    val indexerId: Long,
    val title: String,
    val size: Long,
    val indexer: String,
    val quality: String,
    val ageDays: Int,
    val seeders: Int?,
    val rejections: List<String>,
)

data class ArrHistoryEntry(
    val instant: String,
    val title: String,
    val quality: String,
    val event: String,
    /** Id of the job in the download client. */
    val downloadId: String = "",
    /** The series or movie. */
    val mediaId: Long = 0,
    val episodeId: Long = 0,
    /** Why something failed, in the words of the server. */
    val reason: String = "",
)

data class ArrOption(val id: Int, val name: String)

data class ArrFolder(val path: String, val freeBytes: Long)

/** A title found online. [libraryId] is set when the server already has it. */
data class ArrCandidate(val item: ArrItem, val libraryId: Long?, internal val source: JSONObject)

/** What to do with a series' episodes when it is added; the names are the API's own. */
enum class MonitorChoice(val api: String) {
    ALL("all"), FUTURE("future"), FIRST_SEASON("firstSeason"), LATEST_SEASON("lastSeason"), NONE("none")
}

data class SeasonEpisode(
    val id: Long,
    val number: Int,
    val title: String,
    val airDate: LocalDate?,
    val hasFile: Boolean,
    val monitored: Boolean,
    val overview: String = "",
    val runtimeMinutes: Int = 0,
    val file: MediaFile? = null,
    val season: Int = 0,
)

enum class QueueState { DOWNLOADING, WAITING, IMPORTING, PROBLEM }

data class QueueEntry(
    val id: Long,
    val title: String,
    /** The series or movie the server matched, or empty. */
    val media: String,
    val state: QueueState,
    val progress: Float,
    val size: Long,
    val client: String,
    /** The server's own explanations of what is wrong. */
    val messages: List<String>,
    /** Id of the job in the download client. */
    val downloadId: String = "",
    /** The series or movie, and the episode; 0 if the server could not tell. */
    val mediaId: Long = 0,
    val episodeId: Long = 0,
) {
    /** What the user calls it; the name of the release if the server could not tell. */
    val name: String get() = media.ifBlank { title }
}

data class ArrEpisode(
    val seriesTitle: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val airDate: LocalDate,
    val hasFile: Boolean,
    val poster: String = "",
)

/** Sonarr and Radarr share the same v3 API shape, and Lidarr has the same queue and history. */
class ArrClient(private val server: ServerConfig) {
    companion object {
        /** Those with a queue of downloads. */
        val TYPES = setOf(ServerType.SONARR, ServerType.RADARR, ServerType.LIDARR)
    }

    private val type = server.serverType
    private val isSonarr = type == ServerType.SONARR
    private val api = if (type == ServerType.LIDARR) "api/v1" else "api/v3"
    private val media = if (isSonarr) "api/v3/series" else "api/v3/movie"
    private val rest = RestClient(server, mapOf("X-Api-Key" to server.apiKey))

    fun version(): String = JSONObject(rest.get("api/v3/system/status")).text("version")

    fun list(): List<ArrItem> =
        JSONArray(rest.get(media, timeoutSec = 30)).mapObjects(::parseItem)

    fun item(id: Long): ArrItem = parseItem(JSONObject(rest.get("$media/$id")))

    /** The title with this id at TheTVDB (series) or TMDB (movies), if it is in the library. */
    fun byDatabaseId(id: Long): ArrItem? =
        JSONArray(rest.get(media, mapOf((if (isSonarr) "tvdbId" else "tmdbId") to id))).mapObjects(::parseItem)
            .firstOrNull { (if (isSonarr) it.about.tvdbId else it.about.tmdbId) == id }

    /** Asks the server to search all indexers and grab the best match by itself. */
    fun automaticSearch(id: Long) = command(
        if (isSonarr) {
            JSONObject().put("name", "SeriesSearch").put("seriesId", id)
        } else {
            JSONObject().put("name", "MoviesSearch").put("movieIds", JSONArray().put(id))
        },
    )

    fun searchEpisode(episodeId: Long) =
        command(JSONObject().put("name", "EpisodeSearch").put("episodeIds", JSONArray().put(episodeId)))

    private fun command(body: JSONObject) {
        rest.postJson("api/v3/command", body)
    }

    fun movieReleases(id: Long) = releases(mapOf("movieId" to id))
    fun seasonReleases(id: Long, season: Int) = releases(mapOf("seriesId" to id, "seasonNumber" to season))
    fun episodeReleases(episodeId: Long) = releases(mapOf("episodeId" to episodeId))

    /**
     * Interactive search. Without these ids the endpoint returns the RSS feed instead.
     * The server queries every indexer live, hence the long timeout.
     */
    private fun releases(query: Map<String, Any>): List<ArrRelease> =
        JSONArray(rest.get("api/v3/release", query, timeoutSec = 120)).mapObjects { o ->
            ArrRelease(
                guid = o.text("guid"),
                indexerId = o.optLong("indexerId"),
                title = o.text("title"),
                size = o.optLong("size"),
                indexer = o.text("indexer"),
                quality = o.qualityName(),
                ageDays = o.optInt("age"),
                seeders = if (o.isNull("seeders")) null else o.optInt("seeders"),
                rejections = o.optJSONArray("rejections").strings(),
            )
        }

    fun grab(release: ArrRelease) {
        val body = JSONObject().put("guid", release.guid).put("indexerId", release.indexerId)
        rest.postJson("api/v3/release", body, timeoutSec = 60)
    }

    fun lookup(term: String): List<ArrCandidate> =
        JSONArray(rest.get("$media/lookup", mapOf("term" to term), timeoutSec = 30)).mapObjects { o ->
            ArrCandidate(parseItem(o), o.optLong("id").takeIf { it > 0 }, o)
        }

    fun qualityProfiles(): List<ArrOption> =
        JSONArray(rest.get("api/v3/qualityprofile")).mapObjects { ArrOption(it.optInt("id"), it.text("name")) }

    fun rootFolders(): List<ArrFolder> =
        JSONArray(rest.get("api/v3/rootfolder")).mapObjects { ArrFolder(it.text("path"), it.optLong("freeSpace")) }

    /** Adds a title and returns its id in the library. [monitor] applies to series only. */
    fun add(candidate: ArrCandidate, profileId: Int, folder: String, monitor: MonitorChoice, search: Boolean): Long {
        // The API expects the looked-up object back with the choices filled in.
        val body = JSONObject(candidate.source.toString())
            .put("qualityProfileId", profileId)
            .put("rootFolderPath", folder)
            .put("monitored", monitor != MonitorChoice.NONE)
        if (isSonarr) {
            body.put("seasonFolder", true)
            body.put("addOptions", JSONObject().put("monitor", monitor.api).put("searchForMissingEpisodes", search))
        } else {
            body.put("minimumAvailability", "released")
            body.put("addOptions", JSONObject().put("searchForMovie", search))
        }
        return JSONObject(rest.postJson(media, body, timeoutSec = 60)).optLong("id")
    }

    fun setMonitored(id: Long, monitored: Boolean) = edit(id) { it.put("monitored", monitored) }

    fun setSeasonMonitored(id: Long, season: Int, monitored: Boolean) = edit(id) { series ->
        series.optJSONArray("seasons")?.mapObjects { it }
            ?.firstOrNull { it.optInt("seasonNumber") == season }
            ?.put("monitored", monitored)
    }

    /** Updates replace the whole object, so start from the current one. */
    private fun edit(id: Long, change: (JSONObject) -> Unit) {
        val current = JSONObject(rest.get("$media/$id"))
        change(current)
        rest.putJson("$media/$id", current)
    }

    fun episodes(seriesId: Long, season: Int): List<SeasonEpisode> =
        JSONArray(rest.get("api/v3/episode", mapOf("seriesId" to seriesId, "seasonNumber" to season, "includeEpisodeFile" to true))).mapObjects(::parseEpisode)
            .sortedBy { it.number }

    /** Every episode of a series, without the details of their files. */
    fun allEpisodes(seriesId: Long): List<SeasonEpisode> =
        JSONArray(rest.get("api/v3/episode", mapOf("seriesId" to seriesId), timeoutSec = 30)).mapObjects(::parseEpisode)

    private fun parseEpisode(o: JSONObject) = SeasonEpisode(
        id = o.optLong("id"),
        number = o.optInt("episodeNumber"),
        title = o.text("title"),
        airDate = runCatching { LocalDate.parse(o.text("airDate")) }.getOrNull(),
        hasFile = o.optBoolean("hasFile"),
        monitored = o.optBoolean("monitored"),
        overview = o.text("overview"),
        runtimeMinutes = o.optInt("runtime"),
        file = o.optJSONObject("episodeFile")?.let(::parseFile),
        season = o.optInt("seasonNumber"),
    )

    /** The main cast. Only Radarr knows it. */
    fun cast(id: Long): List<CastMember> {
        if (isSonarr) return emptyList()
        return JSONArray(rest.get("api/v3/credit", mapOf("movieId" to id))).mapObjects { it }
            .filter { it.text("type") == "cast" }
            .sortedBy { it.optInt("order") }
            .take(15)
            .map { CastMember(it.text("personName"), it.text("character"), it.optJSONArray("images")?.optJSONObject(0)?.text("remoteUrl").orEmpty()) }
    }

    /** Reads the metadata again and looks at the files on disk. */
    fun rescan(id: Long) = command(
        if (isSonarr) {
            JSONObject().put("name", "RefreshSeries").put("seriesId", id)
        } else {
            JSONObject().put("name", "RefreshMovie").put("movieIds", JSONArray().put(id))
        },
    )

    fun setProfile(id: Long, profileId: Int) = edit(id) { it.put("qualityProfileId", profileId) }

    fun deleteTitle(id: Long, deleteFiles: Boolean) =
        rest.send("DELETE", "$media/$id", mapOf("deleteFiles" to deleteFiles), timeoutSec = 60)

    fun deleteFile(fileId: Long) =
        rest.send("DELETE", if (isSonarr) "api/v3/episodefile/$fileId" else "api/v3/moviefile/$fileId", timeoutSec = 60)

    fun setEpisodeMonitored(episodeId: Long, monitored: Boolean) {
        val body = JSONObject().put("episodeIds", JSONArray().put(episodeId)).put("monitored", monitored)
        rest.putJson("api/v3/episode/monitor", body)
    }

    fun queue(): List<QueueEntry> {
        val names = when (type) {
            ServerType.SONARR -> listOf("includeUnknownSeriesItems", "includeSeries", "includeEpisode")
            ServerType.LIDARR -> listOf("includeUnknownArtistItems", "includeArtist", "includeAlbum")
            else -> listOf("includeUnknownMovieItems", "includeMovie")
        }
        val query = mapOf("page" to 1, "pageSize" to 200) + names.associateWith { true }
        val records = JSONObject(rest.get("$api/queue", query)).optJSONArray("records") ?: return emptyList()
        return records.mapObjects(::parseQueueEntry)
    }

    /** [blocklist] also makes the server look for another release. */
    fun removeFromQueue(id: Long, blocklist: Boolean) =
        rest.send("DELETE", "$api/queue/$id", mapOf("removeFromClient" to true, "blocklist" to blocklist))

    private fun parseQueueEntry(o: JSONObject): QueueEntry {
        val size = o.optDouble("size", 0.0)
        val messages = o.optJSONArray("statusMessages")?.mapObjects { m ->
            m.optJSONArray("messages").strings().ifEmpty { listOf(m.text("title")) }
        }.orEmpty().flatten() + o.text("errorMessage")
        val episode = o.optJSONObject("episode")
        val status = o.text("status")
        val tracked = o.text("trackedDownloadState")
        return QueueEntry(
            id = o.optLong("id"),
            title = o.text("title"),
            media = listOf(
                (o.optJSONObject("series") ?: o.optJSONObject("movie"))?.text("title").orEmpty(),
                o.optJSONObject("artist")?.text("artistName").orEmpty(),
                o.optJSONObject("album")?.text("title").orEmpty(),
                episode?.let { "S%02dE%02d".format(it.optInt("seasonNumber"), it.optInt("episodeNumber")) }.orEmpty(),
            ).filter { it.isNotBlank() }.joinToString(" "),
            state = when {
                o.text("trackedDownloadStatus") in setOf("warning", "error") ||
                    status in setOf("failed", "warning", "downloadClientUnavailable") ||
                    tracked in setOf("importBlocked", "failedPending", "failed") -> QueueState.PROBLEM
                tracked in setOf("importPending", "importing") || status == "completed" -> QueueState.IMPORTING
                status == "downloading" -> QueueState.DOWNLOADING
                else -> QueueState.WAITING
            },
            progress = if (size > 0) (1 - o.optDouble("sizeleft", 0.0) / size).toFloat().coerceIn(0f, 1f) else 0f,
            size = size.toLong(),
            client = o.text("downloadClient"),
            messages = messages.filter { it.isNotBlank() }.distinct(),
            downloadId = o.text("downloadId"),
            mediaId = o.optLong("seriesId").takeIf { it > 0 } ?: o.optLong("movieId"),
            episodeId = o.optLong("episodeId"),
        )
    }

    fun history(limit: Int = 50): List<ArrHistoryEntry> {
        val query = mapOf("page" to 1, "pageSize" to limit, "sortKey" to "date", "sortDirection" to "descending")
        return JSONObject(rest.get("$api/history", query)).optJSONArray("records")?.mapObjects(::parseHistory).orEmpty()
    }

    /** What happened to one title, newest first. */
    fun historyOf(id: Long): List<ArrHistoryEntry> {
        val (path, name) = if (isSonarr) "api/v3/history/series" to "seriesId" else "api/v3/history/movie" to "movieId"
        return JSONArray(rest.get(path, mapOf(name to id))).mapObjects(::parseHistory).sortedByDescending { it.instant }
    }

    private fun parseHistory(o: JSONObject) =
        ArrHistoryEntry(
            o.text("date"), o.text("sourceTitle"), o.qualityName(), o.text("eventType"), o.text("downloadId"),
            o.optLong("seriesId").takeIf { it > 0 } ?: o.optLong("movieId"), o.optLong("episodeId"), o.optJSONObject("data")?.run { text("message").ifBlank { text("reason") } }.orEmpty(),
        )

    /** Upcoming episodes, by the air date in the phone's time zone. Sonarr only. */
    fun calendar(start: LocalDate, end: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<ArrEpisode> {
        val query = mapOf(
            "start" to start.atStartOfDay(zone).toInstant(),
            "end" to end.atStartOfDay(zone).toInstant(),
            "includeSeries" to true,
        )
        return JSONArray(rest.get("api/v3/calendar", query)).mapObjects { o ->
            val date = runCatching { Instant.parse(o.text("airDateUtc")).atZone(zone).toLocalDate() }
                .recoverCatching { LocalDate.parse(o.text("airDate")) }
                .getOrDefault(start)
            ArrEpisode(
                seriesTitle = o.optJSONObject("series")?.text("title").orEmpty(),
                season = o.optInt("seasonNumber"),
                episode = o.optInt("episodeNumber"),
                title = o.text("title"),
                airDate = date,
                hasFile = o.optBoolean("hasFile"),
                poster = o.optJSONObject("series")?.image("poster").orEmpty(),
            )
        }
    }

    private fun parseItem(o: JSONObject): ArrItem {
        val stats = o.optJSONObject("statistics")
        return ArrItem(
            id = o.optLong("id"),
            title = o.text("title"),
            sortTitle = o.text("sortTitle").ifBlank { o.text("title").lowercase() },
            year = o.optInt("year"),
            overview = o.text("overview"),
            monitored = o.optBoolean("monitored", true),
            rating = o.optJSONObject("ratings")?.let(::parseRating) ?: 0.0,
            poster = o.image("poster"),
            fanart = o.image("fanart"),
            studio = o.text(if (isSonarr) "network" else "studio"),
            runtimeMinutes = o.optInt("runtime"),
            added = o.text("added"),
            sizeOnDisk = stats?.optLong("sizeOnDisk") ?: o.optLong("sizeOnDisk"),
            files = if (isSonarr) stats?.optInt("episodeFileCount") ?: 0 else if (o.optBoolean("hasFile")) 1 else 0,
            filesExpected = if (isSonarr) stats?.optInt("episodeCount") ?: 0 else 1,
            seasons = o.optJSONArray("seasons")?.mapObjects { s ->
                val st = s.optJSONObject("statistics")
                ArrSeason(
                    number = s.optInt("seasonNumber"),
                    monitored = s.optBoolean("monitored"),
                    episodeFiles = st?.optInt("episodeFileCount") ?: 0,
                    episodes = st?.optInt("episodeCount") ?: 0,
                )
            }.orEmpty().sortedByDescending { it.number },
            about = parseAbout(o),
            file = o.optJSONObject("movieFile")?.let(::parseFile),
            released = o.optBoolean("isAvailable", true),
        )
    }

    private fun parseAbout(o: JSONObject) = ArrAbout(
        originalTitle = o.text("originalTitle"),
        originalLanguage = o.optJSONObject("originalLanguage")?.text("name").orEmpty(),
        genres = o.optJSONArray("genres").strings(),
        certification = o.text("certification"),
        status = o.text("status"),
        ratings = o.optJSONObject("ratings")?.let(::parseRatings).orEmpty(),
        collection = o.optJSONObject("collection")?.text("title").orEmpty(),
        inCinemas = o.date("inCinemas"),
        digitalRelease = o.date("digitalRelease"),
        physicalRelease = o.date("physicalRelease"),
        firstAired = o.date("firstAired"),
        nextAiring = o.date("nextAiring"),
        path = o.text("path"),
        profileId = o.optInt("qualityProfileId"),
        imdbId = o.text("imdbId"),
        tmdbId = o.optLong("tmdbId"),
        tvdbId = o.optLong("tvdbId"),
        youTubeId = o.text("youTubeTrailerId"),
    )

    private fun parseRatings(r: JSONObject): List<Rating> {
        r.optDouble("value").takeIf { it > 0 }?.let { return listOf(Rating("TVDB", it, false)) }
        val sources = listOf("imdb" to "IMDb", "rottenTomatoes" to "Rotten Tomatoes", "metacritic" to "Metacritic", "tmdb" to "TMDB", "trakt" to "Trakt")
        return sources.mapNotNull { (key, name) ->
            val value = r.optJSONObject(key)?.optDouble("value")?.takeIf { it > 0 } ?: return@mapNotNull null
            Rating(name, value, percent = key == "rottenTomatoes" || key == "metacritic")
        }
    }

    private fun parseFile(o: JSONObject): MediaFile {
        val info = o.optJSONObject("mediaInfo")
        fun languages(name: String) = info?.text(name).orEmpty().split('/').map { it.trim() }.filter { it.isNotBlank() }.distinct()
        return MediaFile(
            id = o.optLong("id"),
            name = o.text("relativePath").ifBlank { o.text("path") }.substringAfterLast('/'),
            size = o.optLong("size"),
            added = o.text("dateAdded"),
            quality = o.qualityName(),
            resolution = info?.text("resolution").orEmpty(),
            videoCodec = info?.text("videoCodec").orEmpty(),
            dynamicRange = info?.text("videoDynamicRangeType").orEmpty().ifBlank { info?.text("videoDynamicRange").orEmpty() },
            audioCodec = info?.text("audioCodec").orEmpty(),
            audioChannels = info?.optDouble("audioChannels")?.takeIf { it > 0 }?.toString().orEmpty(),
            audioLanguages = languages("audioLanguages"),
            subtitles = languages("subtitles"),
            releaseGroup = o.text("releaseGroup"),
        )
    }

    private fun JSONObject.date(name: String): LocalDate? =
        runCatching { Instant.parse(text(name)).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()

    /** Sonarr has one rating; Radarr nests one per source. */
    private fun parseRating(r: JSONObject): Double =
        r.optDouble("value").takeIf { it > 0 }
            ?: listOf("imdb", "tmdb", "trakt").firstNotNullOfOrNull { source ->
                r.optJSONObject(source)?.optDouble("value")?.takeIf { it > 0 }
            }
            ?: 0.0

    private fun JSONObject.image(coverType: String): String =
        optJSONArray("images")?.mapObjects { it }
            ?.firstOrNull { it.text("coverType") == coverType }
            ?.text("remoteUrl").orEmpty()

    private fun JSONObject.qualityName(): String =
        optJSONObject("quality")?.optJSONObject("quality")?.text("name").orEmpty()
}
