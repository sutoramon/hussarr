package app.hussarr.demo

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** Sonarr and Radarr with invented titles. */
internal class DemoLibrary private constructor(private val sonarr: Boolean) {
    private val media = if (sonarr) "series" else "movie"
    private val items = LinkedHashMap<Long, JSONObject>()
    private val episodes = LinkedHashMap<Long, JSONObject>()
    private val removedFromQueue = mutableSetOf<Long>()

    init {
        titles.forEachIndexed { i, _ -> item(i).let { items[it.getLong("id")] = it } }
        if (sonarr) items.values.forEach { s -> (1..SEASONS).forEach { season -> (1..EPISODES).forEach { addEpisode(s, season, it) } } }
    }

    fun answer(call: DemoCall): Any {
        val path = call.path.removePrefix("api/v3/")
        return when {
            path == "system/status" -> obj("version" to if (sonarr) "4.0.15" else "5.28.0")
            path == "$media/lookup" -> arr(lookup(call.query("term").orEmpty()))
            path == media && call.method == "GET" -> (call.query("tvdbId") ?: call.query("tmdbId")).let { id -> arr(items.values.filter { id == null || it.opt(if (sonarr) "tvdbId" else "tmdbId")?.toString() == id }) }
            path == media -> add(call.json())
            path.startsWith("$media/") -> change(call)
            path == "episode" -> arr(episodes.values.filter { it.getLong("seriesId") == call.query("seriesId")?.toLong() && (call.query("seasonNumber") ?: it.get("seasonNumber")).toString() == it.get("seasonNumber").toString() })
            path == "episode/monitor" -> monitorEpisodes(call.json())
            path == "calendar" -> calendar()
            path.startsWith("queue/") -> obj().also { removedFromQueue += call.id() }
            path == "queue" -> obj("records" to arr(queue()))
            path == "history" -> obj("records" to arr(history().take(call.query("pageSize")?.toIntOrNull() ?: 50)))
            path.startsWith("history/") -> arr(history())
            path == "release" && call.method == "GET" -> arr(releases())
            path == "qualityprofile" -> arr(listOf(obj("id" to 1, "name" to "HD"), obj("id" to 2, "name" to "Ultra HD")))
            path == "rootfolder" -> arr(listOf(obj("path" to "/media/$media", "freeSpace" to 5_000_000_000_000)))
            path == "health" -> arr(
                if (sonarr) listOf(obj("source" to "IndexerStatusCheck", "type" to "warning", "message" to "Indexers unavailable due to failures: Demo Tracker", "wikiUrl" to "https://wiki.servarr.com/sonarr/system")) else emptyList(),
            )
            path == "credit" -> arr(cast())
            // Commands, and files that are deleted.
            call.method != "GET" -> obj("id" to 1)
            else -> Unit
        }
    }

    private fun change(call: DemoCall): Any {
        val current = items[call.id()] ?: return Unit
        when (call.method) {
            "PUT" -> items[call.id()] = call.json()
            "DELETE" -> items.remove(call.id())
        }
        return items[call.id()] ?: current
    }

    private fun add(source: JSONObject): JSONObject {
        val id = (items.keys.maxOrNull() ?: 0) + 1
        source.put("id", id).put("added", Instant.now().toString())
        items[id] = source
        return source
    }

    /** Season and number of the episodes that have a file. */
    fun loaded(series: Long): List<Pair<Int, Int>> =
        episodes.values.filter { it.getLong("seriesId") == series && it.getBoolean("hasFile") }.map { it.getInt("seasonNumber") to it.getInt("episodeNumber") }

    /** By their number in the online databases. */
    fun withFiles(): List<Int> = items.values.filter { if (sonarr) loaded(it.getLong("id")).isNotEmpty() else it.optBoolean("hasFile") }.map { it.optInt(if (sonarr) "tvdbId" else "tmdbId") }

    /** What a request at Seerr leads to: the title without any file. */
    fun want(i: Int) {
        if (i !in NEW until NEW + news.size || items.values.any { it.opt(if (sonarr) "tvdbId" else "tmdbId") == i }) return
        val o = add(item(i, news[i - NEW]))
        o.put("monitored", true)
        if (sonarr) {
            o.put("statistics", obj("episodeFileCount" to 0, "episodeCount" to EPISODES)).put("seasons", arr(listOf(obj("seasonNumber" to 1, "monitored" to true, "statistics" to obj("episodeFileCount" to 0, "episodeCount" to EPISODES)))))
            (1..EPISODES).forEach { addEpisode(o, 1, it, wanted = true) }
        } else {
            o.put("hasFile", false).remove("movieFile")
        }
    }

    private fun lookup(term: String): List<JSONObject> {
        val known = items.values.filter { it.getString("title").contains(term, ignoreCase = true) }
        val new = news.mapIndexed { i, title ->
            item(NEW + i, title).apply { put("id", 0) }
        }
        return known.map { JSONObject(it.toString()) } + new
    }

    private fun item(i: Int, title: String = titles[i]): JSONObject {
        val year = 2011 + i * 5 % 15
        val missing = i % 5 == 3
        val o = obj(
            "id" to i + 1, "title" to title, "sortTitle" to title.lowercase(), "year" to year, "monitored" to (i % 6 != 4), "overview" to overview,
            "runtime" to if (sonarr) 48 else 96 + i * 3, "added" to Instant.now().minus(i * 31L + 2, ChronoUnit.HOURS).toString(),
            "genres" to arr(genres.indices.filter { (i + it) % 3 != 0 }.map { genres[it] }.take(3)), "certification" to "12",
            "images" to arr(listOf("poster", "fanart").map { obj("coverType" to it, "remoteUrl" to art(it, i + if (sonarr) 0 else 40)) }),
            "path" to "/media/$media/$title ($year)", "qualityProfileId" to 1,
            // Its place in the list stands for its number in the online databases.
            (if (sonarr) "tvdbId" else "tmdbId") to i,
        )
        if (sonarr) {
            val files = if (missing) EPISODES - 4 else EPISODES
            o.put("network", "Channel One").put("status", if (i % 2 == 0) "continuing" else "ended")
                .put("ratings", obj("value" to 6.6 + i % 5 * 0.6))
                .put("firstAired", "$year-09-12T20:00:00Z")
                .put("statistics", obj("sizeOnDisk" to (files + EPISODES) * 2_300_000_000L, "episodeFileCount" to files + EPISODES * (SEASONS - 1), "episodeCount" to EPISODES * SEASONS))
                .put(
                    "seasons",
                    arr((1..SEASONS).map { s ->
                        obj("seasonNumber" to s, "monitored" to true, "statistics" to obj("episodeFileCount" to if (s == SEASONS) files else EPISODES, "episodeCount" to EPISODES))
                    }),
                )
        } else {
            o.put("studio", "Demo Pictures").put("status", "released").put("hasFile", !missing).put("sizeOnDisk", if (missing) 0 else 8_900_000_000)
                .put(
                    "ratings",
                    obj("imdb" to obj("value" to 6.8 + i % 5 * 0.5), "rottenTomatoes" to obj("value" to 71 + i * 2), "metacritic" to obj("value" to 66 + i)),
                )
                .put("inCinemas", "$year-03-04T00:00:00Z").put("digitalRelease", "$year-06-10T00:00:00Z")
                .put("originalLanguage", obj("name" to "English"))
            if (!missing) o.put("movieFile", file(1000L + i, "$title ($year) 1080p.mkv", 8_900_000_000))
        }
        return o
    }

    private fun file(id: Long, name: String, size: Long) = obj(
        "id" to id, "relativePath" to name, "size" to size, "dateAdded" to Instant.now().minus(9, ChronoUnit.DAYS).toString(),
        "quality" to quality("Bluray-1080p"), "releaseGroup" to "DEMO",
        "mediaInfo" to obj(
            "resolution" to "1920x1080", "videoCodec" to "x265", "videoDynamicRangeType" to "HDR10", "audioCodec" to "AAC", "audioChannels" to 5.1,
            "audioLanguages" to "eng/hun", "subtitles" to "eng/hun",
        ),
    )

    private fun quality(name: String) = obj("quality" to obj("name" to name))

    private fun addEpisode(series: JSONObject, season: Int, number: Int, wanted: Boolean = false) {
        val id = series.getLong("id") * 1000 + season * 100 + number
        // The last season is still running: one episode a week, some of them in the future.
        val date = if (season == SEASONS) LocalDate.now().plusDays((number - 5) * 7L + series.getLong("id") % 7) else LocalDate.of(series.getInt("year") + season, 9, 12).plusWeeks(number.toLong())
        // The one that is stuck in the queue.
        val aired = date < LocalDate.now() && id != STUCK && !wanted
        val title = episodeTitles[(number + season + series.getInt("id")) % episodeTitles.size]
        episodes[id] = obj(
            "id" to id, "seriesId" to series.getLong("id"), "seasonNumber" to season, "episodeNumber" to number, "title" to title,
            "airDate" to date.toString(), "airDateUtc" to date.atTime(LocalTime.of(19, 0)).toInstant(ZoneOffset.UTC).toString(),
            "hasFile" to aired, "monitored" to true, "runtime" to 48, "overview" to overview,
            "episodeFile" to if (aired) file(id, "${series.getString("title")} S%02dE%02d 1080p.mkv".format(season, number), 2_300_000_000) else null,
            "series" to obj("title" to series.getString("title"), "images" to series.optJSONArray("images")),
        )
    }

    private fun calendar(): JSONArray {
        val week = LocalDate.now()..LocalDate.now().plusDays(6)
        return arr(episodes.values.filter { LocalDate.parse(it.getString("airDate")) in week }.sortedBy { it.getString("airDate") }.take(6))
    }

    private fun monitorEpisodes(body: JSONObject): JSONObject {
        val ids = body.optJSONArray("episodeIds") ?: JSONArray()
        (0 until ids.length()).forEach { episodes[ids.getLong(it)]?.put("monitored", body.optBoolean("monitored")) }
        return obj()
    }

    private fun queue(): List<JSONObject> {
        val first = items.values.first()
        val list = if (sonarr) {
            listOf(
                obj(
                    "id" to 1, "title" to "${titles[2]} S03E05", "status" to "downloading", "trackedDownloadStatus" to "ok", "trackedDownloadState" to "downloading",
                    "size" to 2_300_000_000, "sizeleft" to 830_000_000, "downloadClient" to "qBittorrent", "series" to obj("title" to titles[2]), "seriesId" to 3, "episodeId" to 3305,
                    "episode" to obj("seasonNumber" to 3, "episodeNumber" to 5),
                ),
                obj(
                    "id" to 2, "title" to "${titles[5]} S03E04", "status" to "completed", "trackedDownloadStatus" to "warning", "trackedDownloadState" to "importBlocked",
                    "size" to 2_300_000_000, "sizeleft" to 0, "downloadClient" to "qBittorrent", "series" to obj("title" to titles[5]), "seriesId" to 6, "episodeId" to STUCK,
                    "episode" to obj("seasonNumber" to 3, "episodeNumber" to 4),
                    "statusMessages" to arr(listOf(obj("title" to "", "messages" to arr(listOf("No files found are eligible for import in /downloads"))))),
                ),
            )
        } else {
            listOf(
                obj(
                    "id" to 3, "title" to first.getString("title"), "status" to "completed", "trackedDownloadStatus" to "ok", "trackedDownloadState" to "importing",
                    "size" to 8_900_000_000, "sizeleft" to 0, "downloadClient" to "qBittorrent", "movie" to obj("title" to first.getString("title")), "movieId" to 1,
                ),
            )
        }
        return list.filter { it.getLong("id") !in removedFromQueue }
    }

    private fun history(): List<JSONObject> = titles.take(4).flatMapIndexed { i, title ->
        listOf(if (sonarr) "downloadFolderImported" else "movieFolderImported", "grabbed").mapIndexed { j, event ->
            obj(
                "date" to Instant.now().minus(i * 7L + j + 1, ChronoUnit.HOURS).toString(), "sourceTitle" to if (sonarr) "$title S03E04" else title,
                "quality" to quality("WEBDL-1080p"), "eventType" to event, "downloadId" to "demo$i", (if (sonarr) "seriesId" else "movieId") to i + 1, "episodeId" to if (sonarr) (i + 1) * 1000L + 304 else 0,
            )
        }
    }

    private fun releases(): List<JSONObject> = listOf("WEBDL-1080p" to 41, "Bluray-1080p" to 17, "HDTV-720p" to 0).mapIndexed { i, (name, seeders) ->
        obj(
            "guid" to "demo$i", "indexerId" to 1, "title" to say("Demo release", "Demó kiadás") + " $name", "size" to 2_300_000_000L * (3 - i), "indexer" to "Demo Indexer",
            "quality" to quality(name), "age" to 2 + i * 9, "seeders" to seeders,
            "rejections" to arr(if (seeders == 0) listOf("Quality not wanted in profile") else emptyList()),
        )
    }

    private fun cast(): List<JSONObject> = listOf("Anna Kovacs" to "Vera", "Ben Nagy" to "Tom", "Clara Szabo" to "Judith", "Daniel Toth" to "Martin").mapIndexed { i, (name, role) ->
        obj("type" to "cast", "order" to i, "personName" to name, "character" to role, "images" to arr(listOf(obj("remoteUrl" to art("face", i)))))
    }

    companion object {
        private const val SEASONS = 3
        private const val EPISODES = 8
        /** An episode that was loaded, but can't be imported. */
        private const val STUCK = 6304L
        /** From here on, titles that are not in the library yet. */
        const val NEW = 20

        val series by lazy { DemoLibrary(true) }
        val movies by lazy { DemoLibrary(false) }

        val titles by lazy {
            listOf(
                say("Northern Light", "Északi fény"), say("Moonstones", "Holdkövek"), say("Platform Seven", "A hetedik peron"), say("Slow River", "Lassú folyó"),
                say("Glass Mountain", "Üveghegy"), say("Paper Town", "Papírváros"), say("Yellow House", "Sárga ház"), say("Deep Water", "Mélyvíz"),
                say("Between Shores", "Két part között"), say("Noise Floor", "Zajszint"), say("Echo Street", "Visszhang utca"), say("Bedrock", "Kőszikla"),
            )
        }
        val news by lazy { listOf(say("The Long Tide", "A hosszú dagály"), say("Paper Lanterns", "Papírlámpások"), say("Northbound", "Észak felé")) }

        /** The title with this number in the online databases. */
        fun title(i: Int): String = titles.getOrNull(i) ?: news.getOrElse(i - NEW) { titles[0] }

        private val genres by lazy { listOf(say("Drama", "Dráma"), say("Mystery", "Rejtély"), say("Adventure", "Kaland"), say("Comedy", "Vígjáték")) }
        private val episodeTitles by lazy {
            listOf(
                say("The Pier", "A móló"), say("High Tide", "Dagály"), say("Foghorn", "Ködkürt"), say("The Lighthouse", "A világítótorony"),
                say("Letters", "Levelek"), say("The Visitor", "A látogató"), say("Low Pressure", "Alacsony nyomás"),
            )
        }
        private val overview by lazy {
            say(
                "An invented story for the demo: in a remote harbour town, strange signals arrive from the sea, and the keeper of the lighthouse starts to answer them.",
                "Kitalált történet a demóhoz: egy távoli kikötővárosban furcsa jelek érkeznek a tenger felől, és a világítótorony őre válaszolni kezd rájuk.",
            )
        }
    }
}
