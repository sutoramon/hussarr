package app.hussarr.demo

import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

/** qBittorrent, and the search of Prowlarr. Only things that anyone may share. */
internal object DemoDownloads {
    private val started = System.currentTimeMillis()
    private val limits = longArrayOf(20L * 1024 * 1024, 0)
    private val torrents = linkedMapOf<String, JSONObject>()

    init {
        add("linux-distribution-26.10-desktop-amd64.iso", 6_100_000_000, 0.42, "downloading", 8_600_000, 210_000, "linux")
        add("open-movie-project-4k-master.mkv", 14_800_000_000, 0.11, "stalledDL", 0, 0)
        add("public-domain-audiobooks", 3_200_000_000, 1.0, "uploading", 0, 1_400_000)
        add("open-map-data-europe.tar", 28_000_000_000, 0.37, "stoppedDL", 0, 0)
    }

    private fun add(name: String, size: Long, progress: Double, state: String, down: Long, up: Long, category: String = "") {
        val id = "demo${torrents.size + 1}"
        torrents[id] = obj("hash" to id, "name" to name, "size" to size, "progress" to progress, "state" to state, "dlspeed" to down, "upspeed" to up, "eta" to 8_640_000, "completion_on" to 0, "category" to category)
    }

    fun answer(call: DemoCall): Any {
        val ids = call.form("hashes").split('|')
        when (call.path.removePrefix("api/v2/")) {
            "auth/login" -> return "Ok."
            "torrents/info" -> return arr(torrents.values.onEach(::advance))
            "transfer/info" -> return obj("dl_info_speed" to torrents.values.sumOf { it.getLong("dlspeed") }, "up_info_speed" to torrents.values.sumOf { it.getLong("upspeed") })
            "torrents/stop" -> ids.forEach { torrents[it]?.run { put("state", if (getDouble("progress") < 1) "stoppedDL" else "stoppedUP"); put("dlspeed", 0); put("upspeed", 0) } }
            "torrents/start" -> ids.forEach { torrents[it]?.run { if (getDouble("progress") < 1) { put("state", "downloading"); put("dlspeed", 5_200_000) } else { put("state", "uploading"); put("upspeed", 900_000) } } }
            "torrents/categories" -> return obj("linux" to obj(), "media" to obj())
            "torrents/setCategory" -> ids.forEach { torrents[it]?.put("category", call.form("category")) }
            "transfer/downloadLimit" -> return "${limits[0]}"
            "transfer/uploadLimit" -> return "${limits[1]}"
            "transfer/setDownloadLimit" -> limits[0] = call.form("limit").toLong()
            "transfer/setUploadLimit" -> limits[1] = call.form("limit").toLong()
            "torrents/delete" -> ids.forEach(torrents::remove)
            "torrents/add" -> add(say("added-in-the-demo.iso", "a-demoban-hozzaadva.iso"), 2_400_000_000, 0.0, "downloading", 6_300_000, 0, call.form("category"))
            else -> return Unit
        }
        return "Ok."
    }

    /** Running downloads move on, about one percent in ten seconds. */
    private fun advance(t: JSONObject) {
        if (t.getString("state") != "downloading") return
        val start = t.optDouble("start", -1.0).takeIf { it >= 0 } ?: t.getDouble("progress").also { t.put("start", it).put("since", System.currentTimeMillis()) }
        val progress = start + (System.currentTimeMillis() - t.optLong("since", started)) / 1_000_000.0
        if (progress >= 1) {
            t.put("progress", 1.0).put("state", "uploading").put("dlspeed", 0)
        } else {
            t.put("progress", progress).put("eta", ((1 - progress) * 1000).toLong())
        }
    }

    fun search(call: DemoCall): Any = when (call.path) {
        "api/v1/system/status" -> obj("version" to "2.0.5")
        "api/v1/health" -> arr(emptyList())
        "api/v1/search" -> if (call.method != "GET") obj() else arr(
            listOf("ISO" to 214, "Live" to 96, "Server" to 31, "Netinstall" to 12).mapIndexed { i, (kind, seeders) ->
                obj(
                    "title" to "${call.query("query")} $kind (Demo)", "size" to 2_400_000_000L + i * 900_000_000L, "indexer" to "Demo Indexer", "seeders" to seeders,
                    "publishDate" to Instant.now().minus(i * 40L + 5, ChronoUnit.HOURS).toString(), "magnetUrl" to "magnet:?xt=demo$i", "guid" to "demo$i",
                    "indexerId" to 1, "protocol" to "torrent",
                )
            },
        )
        else -> Unit
    }
}

/** Jellyfin, Seerr and Bazarr. */
internal object DemoOthers {
    /** By request: 2 for approved, 3 for declined. */
    private val decided = mutableMapOf<Long, Int>()
    private var scanned = false
    private val found = mutableSetOf<Long>()
    private var paused = false
    private var stopped = false

    fun answer(call: DemoCall): Any {
        // Emby puts its own name in front of its paths.
        val path = call.path.removePrefix("emby/")
        return when {
            path == "System/Info" -> obj("Version" to "10.11.2")
            path.startsWith("Sessions/demo/Playing/") -> obj().also {
                paused = path.endsWith("/Pause")
                stopped = path.endsWith("/Stop")
            }
            path == "Sessions" -> if (stopped || call.service == "emby") arr(emptyList<Any>()) else arr(
                listOf(
                    obj(
                        "Id" to "demo", "SupportsRemoteControl" to true, "UserName" to "Anna", "DeviceName" to say("Living room TV", "Nappali TV"),
                        "NowPlayingItem" to obj("SeriesName" to DemoLibrary.titles[0], "Name" to say("The Pier", "A móló"), "ParentIndexNumber" to 3, "IndexNumber" to 4, "RunTimeTicks" to 1000),
                        "PlayState" to obj("PositionTicks" to 420, "IsPaused" to paused),
                    ),
                ),
            )
            path == "api/v1/auth/me" -> obj("id" to 1)
            path == "api/v1/status" -> obj("version" to "2.7.3")
            path == "api/v1/request" -> obj("results" to arr(requests().filter { call.query("filter") != "pending" || it.getInt("status") == 1 }))
            path.startsWith("api/v1/request/") -> obj().also {
                val id = path.split('/')[3].toLongOrNull() ?: 0
                decided[id] = if (path.endsWith("/approve")) 2 else 3
                val request = requests().firstOrNull { it.getLong("id") == id }
                if (request != null && path.endsWith("/approve")) (if (request.getString("type") == "tv") DemoLibrary.series else DemoLibrary.movies).want(request.getJSONObject("media").getInt("tmdbId"))
            }
            path == "Library/Refresh" -> obj().also { scanned = true }
            path == "Items" -> obj("Items" to arr(playable(call)))
            path.startsWith("api/v1/tv/") -> obj("name" to DemoLibrary.title(call.id().toInt()), "firstAirDate" to "2021-01-01")
            path.startsWith("api/v1/movie/") -> obj("title" to DemoLibrary.title(call.id().toInt()), "releaseDate" to "2019-01-01")
            path == "api/system/status" -> obj("data" to obj("bazarr_version" to "1.5.3"))
            path == "api/movies" -> call.query("radarrid[]").let { id -> obj("data" to arr(listOf(obj("radarrId" to id, "missing_subtitles" to if (id == "2" && 2L !in found) languages("Hungarian" to "hu") else arr(emptyList()))))) }
            path == "api/episodes" -> obj("data" to arr(emptyList()))
            path == "api/movies/subtitles" && call.method == "PATCH" -> obj().also { found += call.query("radarrid")?.toLongOrNull() ?: 0 }
            path == "api/movies/wanted" -> obj("data" to arr(listOf(obj("radarrId" to 2, "title" to DemoLibrary.titles[1], "missing_subtitles" to languages("Hungarian" to "hu", "English" to "en")))))
            path == "api/episodes/wanted" -> obj(
                "data" to arr(
                    listOf(
                        obj(
                            "sonarrEpisodeId" to 1, "sonarrSeriesId" to 1, "seriesTitle" to DemoLibrary.titles[0], "episode_number" to "3x04",
                            "episodeTitle" to say("The Lighthouse", "A világítótorony"), "missing_subtitles" to languages("Hungarian" to "hu"),
                        ),
                    ),
                ),
            )
            call.method != "GET" -> obj()
            else -> Unit
        }
    }

    private class Asked(val tv: Boolean, val number: Int, val user: String, val status: Int)

    private fun requests() = listOf(
        Asked(true, DemoLibrary.NEW, "Anna", 1), Asked(false, DemoLibrary.NEW + 1, "Ben", 1), Asked(true, 5, "Clara", 2),
        Asked(false, 3, "Ben", 2), Asked(true, 2, "Anna", 2), Asked(false, 1, "Clara", 5), Asked(false, 9, "Anna", 2),
    ).mapIndexed { i, r ->
        val type = if (r.tv) "tv" else "movie"
        val id = i + 1L
        obj(
            "id" to id, "type" to type, "status" to (decided[id] ?: r.status), "requestedBy" to obj("displayName" to r.user),
            "media" to obj("tmdbId" to r.number, "tvdbId" to if (r.tv) r.number else null, "mediaType" to type, "status" to if (r.status == 5) 5 else 3),
            "createdAt" to Instant.now().minus(i * 20L + 3, ChronoUnit.HOURS).toString(), "is4k" to (i == 1),
        )
    }

    /** The library of the player: what has a file, except for one movie until somebody scans. */
    private fun playable(call: DemoCall): List<JSONObject> {
        call.query("ParentId")?.let { id -> return DemoLibrary.series.loaded(id.removePrefix("demo").toLong() + 1).map { (s, e) -> obj("ParentIndexNumber" to s, "IndexNumber" to e, "Name" to id) } }
        val tv = call.query("IncludeItemTypes") == "Series"
        return (if (tv) DemoLibrary.series else DemoLibrary.movies).withFiles().filter { tv || scanned || it != 9 }
            .map { i -> obj("Id" to "demo$i", "Name" to DemoLibrary.title(i), "ProviderIds" to obj((if (tv) "Tvdb" else "Tmdb") to i.toString())) }
            .filter { it.getString("Name").contains(call.query("SearchTerm").orEmpty(), ignoreCase = true) }
    }

    private fun languages(vararg list: Pair<String, String>) = arr(list.map { (name, code) -> obj("name" to name, "code2" to code, "forced" to false, "hi" to false) })
}

/** Unraid. Every query gets all there is; the client takes what it asked for. */
internal object DemoUnraid {
    private val containers = linkedMapOf<String, JSONObject>()
    private val vms = linkedMapOf<String, JSONObject>()
    private val notices = linkedMapOf<String, JSONObject>()
    private var arrayState = "STARTED"
    private var parity = "RUNNING"

    init {
        listOf("bazarr", "immich", "jellyfin", "prowlarr", "qbittorrent", "radarr", "seerr", "sonarr").forEachIndexed { i, name ->
            containers[name] = obj(
                "id" to name, "names" to arr(listOf("/$name")), "image" to "demo/$name", "state" to if (i == 0) "EXITED" else "RUNNING",
                "status" to if (i == 0) "Exited (0) 2 days ago" else "Up ${i + 2} days (healthy)", "autoStart" to true, "iconUrl" to "", "webUiUrl" to "", "isUpdateAvailable" to (i == 3),
            )
        }
        containers["backup"] = obj(
            "id" to "backup", "names" to arr(listOf("/backup")), "image" to "demo/backup", "state" to "EXITED", "status" to "Exited (1) 5 hours ago",
            "autoStart" to true, "iconUrl" to "", "webUiUrl" to "", "isUpdateAvailable" to false,
        )
        vms["1"] = obj("id" to "1", "name" to "Home Assistant", "state" to "RUNNING")
        vms["2"] = obj("id" to "2", "name" to "Linux", "state" to "SHUTOFF")
        notices["1"] = obj(
            "id" to "1", "title" to "", "subject" to say("disk3 is running warm", "disk3 hőmérséklete magas"), "description" to "disk3: 46 °C", "importance" to "WARNING",
            "timestamp" to Instant.now().minus(3, ChronoUnit.HOURS).toString(),
        )
    }

    fun answer(call: DemoCall): Any {
        val body = call.json()
        val query = body.optString("query")
        if (query.startsWith("mutation")) mutate(query, body.optJSONObject("variables")?.optString("id").orEmpty())
        return obj("data" to data())
    }

    private fun mutate(query: String, id: String) {
        fun has(name: String) = Regex("\\b$name\\b").containsMatchIn(query)
        when {
            has("archiveAll") -> notices.clear()
            has("archiveNotification") -> notices.remove(id)
            has("setState") -> arrayState = if (has("START")) "STARTED" else "STOPPED"
            has("parityCheck") -> parity = when {
                has("pause") -> "PAUSED"
                has("cancel") -> "CANCELLED"
                else -> "RUNNING"
            }
            has("updateAllContainers") -> containers.values.forEach { it.put("isUpdateAvailable", false) }
            has("updateContainer") -> containers[id]?.put("isUpdateAvailable", false)
            has("vm") -> vms[id]?.put("state", if (has("pause")) "PAUSED" else if (has("stop") || has("forceStop")) "SHUTOFF" else "RUNNING")
            has("docker") -> containers[id]?.run {
                val state = if (has("pause")) "PAUSED" else if (has("stop")) "EXITED" else "RUNNING"
                put("state", state).put("status", if (state == "EXITED") "Exited (0)" else "Up 1 second")
            }
        }
    }

    private fun data(): JSONObject {
        val seconds = System.currentTimeMillis() / 1000.0
        fun wave(period: Double) = (1 + kotlin.math.sin(seconds / period)) / 2
        val total = 32L shl 30
        return obj(
            "array" to obj(
                "state" to arrayState,
                "capacity" to obj("kilobytes" to obj("used" to 9_400_000_000, "total" to 15_600_000_000)),
                "parities" to arr(listOf(disk("parity", "PARITY", 36, null))),
                "disks" to arr(listOf(disk("disk1", "DATA", 37, 6_900_000_000), disk("disk2", "DATA", null, 1_800_000_000), disk("disk3", "DATA", 46, 700_000_000))),
                "caches" to arr(listOf(disk("cache", "CACHE", 41, 400_000_000))),
                "parityCheckStatus" to obj("status" to parity, "progress" to 37, "speed" to "152", "errors" to 0, "duration" to 21_000),
            ),
            "info" to obj(
                "primaryNetwork" to obj("macAddress" to "02:00:00:12:34:56"),
                "os" to obj("hostname" to "Tower", "uptime" to Instant.now().minus(15, ChronoUnit.DAYS).toString()),
                "cpu" to obj("manufacturer" to "Demo", "brand" to "CPU", "cores" to 6, "threads" to 12), "baseboard" to obj("manufacturer" to "Demo", "model" to "Board"),
                "versions" to obj("core" to obj("unraid" to "7.2.1", "api" to "4.27.0", "kernel" to "6.12.54")),
            ),
            "metrics" to obj(
                "cpu" to obj("percentTotal" to 12 + 30 * wave(9.0)),
                "memory" to obj("total" to total, "available" to (total * (0.52 - 0.05 * wave(31.0))).toLong(), "percentTotal" to 48 + 5 * wave(31.0)),
                "temperature" to obj("sensors" to arr(listOf(obj("id" to "demo:temp1_input", "name" to "CPU", "type" to "CPU_PACKAGE", "current" to obj("value" to 48 + 7 * wave(17.0), "unit" to "CELSIUS"))))),
                "network" to arr(listOf(obj("name" to "eth0", "operstate" to "up", "rxSec" to 8_000_000 * wave(7.0), "txSec" to 1_500_000 * wave(11.0)))),
            ),
            "upsDevices" to arr(listOf(obj("name" to "ups", "model" to "Demo UPS 950", "status" to "ONLINE", "battery" to obj("chargeLevel" to 100, "estimatedRuntime" to 2400), "power" to obj("loadPercentage" to 18)))),
            "shares" to arr(
                listOf(
                    obj("name" to "appdata", "comment" to say("Container data", "Konténerek adatai"), "used" to 210_000_000, "free" to 1_400_000_000),
                    obj("name" to "media", "comment" to say("Movies and TV", "Filmek és sorozatok"), "used" to 7_300_000_000, "free" to 6_200_000_000),
                    obj("name" to "photos", "comment" to "Immich", "used" to 1_450_000_000, "free" to 6_200_000_000),
                ),
            ),
            "docker" to obj(
                "containers" to arr(containers.values),
                "logs" to obj("lines" to arr((1..40).map { obj("message" to "[Info] Demo log line $it") })),
            ),
            "vms" to obj("domains" to arr(vms.values)),
            "notifications" to obj("list" to arr(notices.values)),
        )
    }

    private fun disk(name: String, type: String, celsius: Int?, used: Long?) = obj(
        "name" to name, "device" to "sd${name.last()}", "type" to type, "status" to "DISK_OK", "temp" to celsius, "isSpinning" to (celsius != null),
        "size" to 7_800_000_000, "fsSize" to if (used == null) 0 else 7_800_000_000, "fsUsed" to (used ?: 0), "fsType" to if (used == null) "" else "xfs", "numErrors" to 0,
    )
}
