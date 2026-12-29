package app.hussarr.demo

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Immich with drawn landscapes over the last six years. */
internal object DemoPhotos {
    private class Shot(val number: Int, val taken: LocalDateTime) {
        val id = "demo-$number"
        val video = number % 11 == 4
        val favorite = number % 9 == 2
        val seed = number * 7
        private val shape = listOf(4032 to 3024, 3024 to 4032, 4032 to 3024, 3000 to 3000, 4032 to 2268)[number % 5]
        val width = shape.first
        val height = shape.second
        val place = places[(taken.year * 12 + taken.monthValue + taken.dayOfMonth / 9) % places.size]
        val camera = if (number % 4 == 0) "Demo Camera X1" else "Demo Phone 9"
        val people = names.indices.filter { (number + it * 3) % 7 == 0 }
        val album = if (number % 3 == 0) number / 3 % ALBUMS else -1
        val file = "IMG_${taken.toLocalDate().toString().replace("-", "")}_$number.${if (video) "mp4" else "jpg"}"
        val instant: Instant = taken.atZone(ZoneId.systemDefault()).toInstant()
    }

    private const val ALBUMS = 5
    private const val PAGE = 60
    private val names = listOf("Anna", "Ben", "Clara", "Daniel", "Emma")
    private val places by lazy {
        listOf(
            "Balatonfüred" to say("Hungary", "Magyarország"), "Budapest" to say("Hungary", "Magyarország"),
            "Hallstatt" to say("Austria", "Ausztria"), "Bled" to say("Slovenia", "Szlovénia"), "" to "",
        )
    }
    private val albums by lazy {
        listOf(say("Lake summer", "Balatoni nyár"), say("Hikes", "Kirándulások"), say("Family", "Család"), say("Our garden", "Kertünk"), say("Winter", "Tél"))
    }

    /** Newest first. */
    private val shots: List<Shot> by lazy {
        val today = LocalDate.now()
        val days = (0 until 72).flatMap { month ->
            val first = today.withDayOfMonth(1).minusMonths(month.toLong())
            (0 until 7 + month * 7 % 12).map { i -> first.plusDays((i / 4 * 6L + month * 2) % 27).atTime(9 + i * 3 % 11, i * 13 % 60) }
        } + (0..5L).map { today.atStartOfDay().minusHours(it * 4 + 5) } + (1..4L).flatMap { year -> (0..3).map { today.minusYears(year).atTime(10 + it, 20) } }
        days.filter { it.toLocalDate() <= today }.sortedDescending().mapIndexed { i, at -> Shot(i, at) }
    }

    fun answer(call: DemoCall, media: DemoPictures?): Any {
        val path = call.path.removePrefix("api/")
        val parts = path.split('/')
        return when {
            path == "api-keys/me" -> obj("permissions" to arr(listOf("asset.read", "asset.view", "asset.statistics", "album.read", "memory.read", "person.read", "server.storage", "server.versionCheck")))
            path == "server/version" -> obj("major" to 4, "minor" to 0, "patch" to 1)
            path == "server/version-check" -> obj("releaseVersion" to "v4.0.1")
            path == "server/storage" -> obj("diskUseRaw" to 1_450_000_000_000, "diskSizeRaw" to 4_000_000_000_000)
            path == "server/statistics" -> obj("usageByUser" to arr(names.take(2).mapIndexed { i, n -> obj("userName" to n, "photos" to 12_400 / (i + 1), "videos" to 810 / (i + 1), "usage" to 820_000_000_000 / (i + 1)) }))
            path == "queues" -> arr(listOf("thumbnailGeneration" to 214, "smartSearch" to 36, "videoConversion" to 0).map { (n, waiting) -> obj("name" to n, "isPaused" to false, "statistics" to obj("active" to if (waiting > 0) 2 else 0, "waiting" to waiting, "failed" to 0)) })
            path == "assets/statistics" -> obj("images" to shots.count { !it.video }, "videos" to shots.count { it.video })
            path == "timeline/buckets" -> arr(scope(call).groupBy { month(it) }.map { (key, list) -> obj("timeBucket" to key, "count" to list.size) })
            path == "timeline/bucket" -> bucket(scope(call).filter { month(it) == call.query("timeBucket") })
            path == "albums" -> arr(albums.mapIndexed { i, name ->
                val list = shots.filter { it.album == i }
                obj("id" to "$i", "albumName" to name, "assetCount" to list.size, "albumThumbnailAssetId" to list.first().id, "shared" to (i == 2), "updatedAt" to list.first().instant.toString())
            })
            path == "people" -> obj("people" to arr(names.mapIndexed { i, n -> obj("id" to "$i", "name" to n) }), "hasNextPage" to false)
            path == "memories" -> memories()
            path == "search/suggestions" -> suggestions(call)
            path == "search/statistics" -> obj("total" to find(call.json()).size)
            parts[0] == "search" -> search(call.json(), smart = parts[1] == "smart")
            path.endsWith("/playback") -> media?.video() ?: Unit
            parts[0] == "people" -> media?.face(parts[1].toIntOrNull() ?: 0) ?: Unit
            parts[0] == "assets" -> shots.firstOrNull { it.id == parts[1] }?.let { shot ->
                if (parts.size == 2) asset(shot) else picture(shot, call.query("size") == "preview", media)
            } ?: Unit
            else -> Unit
        }
    }

    private fun picture(shot: Shot, large: Boolean, media: DemoPictures?): Any {
        val longest = if (large) 1280 else 320
        val scale = longest.toFloat() / maxOf(shot.width, shot.height)
        return media?.landscape(shot.seed, (shot.width * scale).toInt(), (shot.height * scale).toInt()) ?: Unit
    }

    private fun scope(call: DemoCall): List<Shot> = call.query("albumId")?.let { id -> shots.filter { "${it.album}" == id } } ?: shots

    private fun month(shot: Shot) = shot.taken.toLocalDate().withDayOfMonth(1).toString()

    private fun bucket(list: List<Shot>): JSONObject {
        fun column(value: (Shot) -> Any?) = arr(list.map(value))
        return obj(
            "id" to column { it.id }, "isImage" to column { !it.video }, "duration" to column { if (it.video) 6_000 else null }, "isFavorite" to column { it.favorite },
            "fileCreatedAt" to column { it.taken.toInstant(ZoneOffset.UTC).toString() }, "localOffsetHours" to column { 0 },
            "city" to column { it.place.first.ifBlank { null } }, "country" to column { it.place.second.ifBlank { null } }, "ratio" to column { it.width.toDouble() / it.height },
        )
    }

    private fun asset(s: Shot) = obj(
        "id" to s.id, "type" to if (s.video) "VIDEO" else "IMAGE", "duration" to if (s.video) 6_000 else null, "isFavorite" to s.favorite,
        "localDateTime" to s.taken.toInstant(ZoneOffset.UTC).toString(), "width" to s.width, "height" to s.height, "originalFileName" to s.file,
        "people" to arr(s.people.map { obj("name" to names[it]) }),
        "exifInfo" to obj(
            "make" to "Demo", "model" to s.camera, "fNumber" to 1.8, "exposureTime" to "1/250", "iso" to 100, "focalLength" to 6.9, "fileSizeInByte" to 3_400_000 + s.number * 1_000,
            "city" to s.place.first, "country" to s.place.second,
        ),
    )

    private fun memories(): JSONArray {
        val today = LocalDate.now()
        return arr(
            shots.filter { it.taken.year < today.year && it.taken.month == today.month && it.taken.dayOfMonth == today.dayOfMonth }
                .groupBy { it.taken.year }.map { (year, list) -> obj("id" to "$year", "data" to obj("year" to year), "assets" to arr(list.map(::asset))) },
        )
    }

    private fun suggestions(call: DemoCall): JSONArray = when (call.query("type")) {
        "country" -> arr(places.map { it.second }.filter { it.isNotBlank() }.distinct())
        "city" -> arr(places.filter { it.second == call.query("country") }.map { it.first })
        else -> arr(shots.map { it.camera }.distinct())
    }

    private fun search(body: JSONObject, smart: Boolean): JSONObject {
        val found = find(body)
        // There is no picture recognition here, so "similar" means a fixed selection for every text.
        val list = if (smart) found.filter { (it.number + body.optString("query").length) % 4 == 0 } else found
        val from = body.optString("cursor").toIntOrNull() ?: 0
        val next = (from + PAGE).takeIf { it < list.size }
        return obj("assets" to obj("items" to arr(list.drop(from).take(PAGE).map(::asset)), "nextCursor" to next?.toString()))
    }

    private fun find(body: JSONObject): List<Shot> {
        val f = body.optJSONObject("filter") ?: return shots
        fun eq(name: String) = f.optJSONObject(name)?.opt("eq")
        fun like(name: String) = f.optJSONObject(name)?.run { optString("like") + optString("matches") }
        val people = f.optJSONObject("personIds")?.optJSONArray("all")
        val from = f.optJSONObject("takenAt")?.optString("gte")?.takeIf { it.isNotBlank() }?.let(Instant::parse)
        val before = f.optJSONObject("takenAt")?.optString("lt")?.takeIf { it.isNotBlank() }?.let(Instant::parse)
        return shots.filter { s ->
            (eq("type")?.let { (it == "VIDEO") == s.video } ?: true) &&
                (eq("isFavorite")?.let { it == s.favorite } ?: true) &&
                (eq("city")?.let { it == s.place.first } ?: true) &&
                (eq("country")?.let { it == s.place.second } ?: true) &&
                (eq("model")?.let { it == s.camera } ?: true) &&
                (eq("hasAlbums")?.let { it == (s.album >= 0) } ?: true) &&
                (people == null || (0 until people.length()).all { people.optString(it).toIntOrNull() in s.people }) &&
                (from == null || s.instant >= from) && (before == null || s.instant < before) &&
                (like("originalFileName")?.let { s.file.contains(it, ignoreCase = true) } ?: true) &&
                // Nothing in the demo has a description or readable text.
                like("description") == null && like("ocr") == null
        }
    }
}
