package app.hussarr.net

import app.hussarr.data.ServerConfig
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** A month of the timeline. [count] is known before its photos are loaded. */
data class PhotoMonth(val key: String, val count: Int) {
    val date: LocalDate get() = runCatching { LocalDate.parse(key.take(10)) }.getOrDefault(LocalDate.ofEpochDay(0))
}

data class Photo(
    val id: String,
    val isVideo: Boolean,
    val durationSeconds: Int,
    val favorite: Boolean,
    /** In the time zone where it was taken. */
    val takenAt: LocalDateTime?,
    val place: String,
    /** Width divided by height. */
    val ratio: Float = 1f,
)

/** What the text of a search is compared with. */
enum class TextMatch { CONTENT, FILE_NAME, DESCRIPTION, TEXT_IN_PHOTO }

/** Everything a search can ask for; what is left empty does not matter. */
data class PhotoFilter(
    val text: String = "",
    val match: TextMatch = TextMatch.CONTENT,
    /** True for videos, false for photos, null for both. */
    val videos: Boolean? = null,
    val favorites: Boolean = false,
    val person: PhotoPerson? = null,
    val country: String? = null,
    val city: String? = null,
    val camera: String? = null,
    val from: LocalDate? = null,
    /** Inclusive. */
    val to: LocalDate? = null,
    val notInAlbum: Boolean = false,
) {
    val isEmpty: Boolean get() = copy(match = TextMatch.CONTENT, text = text.trim()) == PhotoFilter()

    /** Results come by similarity and not by date. */
    val byRelevance: Boolean get() = text.isNotBlank() && match == TextMatch.CONTENT
}

/** [next] is where the search goes on, or null at the end. */
data class PhotoPage(val photos: List<Photo>, val next: String?)

data class PhotoPerson(val id: String, val name: String)

/** Photos taken on this day in an earlier [year]. */
data class PhotoMemory(val id: String, val year: Int, val photos: List<Photo>)

enum class PhotoSuggestion(internal val api: String) { COUNTRY("country"), CITY("city"), CAMERA("camera-model") }

/** Where a player finds a video, and what it has to send along. */
class VideoSource(val url: String, val headers: Map<String, String>, val client: OkHttpClient)

data class PhotoDetails(
    val fileName: String,
    val description: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val camera: String,
    val lens: String,
    /** "f/1.8", "1/120 s", "ISO 80", "24 mm": whatever is known. */
    val exposure: List<String>,
    val place: String,
    val people: List<String>,
)

data class PhotoAlbum(val id: String, val name: String, val count: Int, val coverId: String, val shared: Boolean, val updated: String)

data class PhotoCounts(val images: Int, val videos: Int)

data class ImmichStorage(val usedBytes: Long, val totalBytes: Long) {
    val usedFraction: Float
        get() = if (totalBytes > 0) (usedBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f) else 0f
}

data class ImmichUser(val name: String, val photos: Int, val videos: Int, val bytes: Long)

data class ImmichQueue(val name: String, val paused: Boolean, val active: Int, val waiting: Int, val failed: Int)

enum class PhotoSize(internal val api: String) { THUMBNAIL("thumbnail"), PREVIEW("preview"), FACE("") }

/** An image that only the server's API key can open; loaded by the app's image loader. [assetId] is a person's id for [PhotoSize.FACE]. */
data class ImmichImage(val server: ServerConfig, val assetId: String, val size: PhotoSize)

/** Immich. This client only ever reads, so an API key with read permissions is enough. */
class ImmichClient(private val server: ServerConfig) {
    private val rest = RestClient(server, mapOf("x-api-key" to server.apiKey))

    fun version(): String {
        // The version is public, so check the key first; this call needs no permission.
        permissions()
        val v = JSONObject(get("server/version"))
        return "${v.optInt("major")}.${v.optInt("minor")}.${v.optInt("patch")}"
    }

    /** What the key may do; "all" stands for everything. */
    fun permissions(): List<String> = JSONObject(get("api-keys/me")).optJSONArray("permissions").strings()

    /** The newest released version, or empty when the server does not look for updates. */
    fun latestVersion(): String = JSONObject(get("server/version-check")).text("releaseVersion").trimStart('v')

    fun counts(): PhotoCounts {
        val o = JSONObject(get("assets/statistics", mapOf("visibility" to "timeline")))
        return PhotoCounts(o.optInt("images"), o.optInt("videos"))
    }

    fun storage(): ImmichStorage {
        val o = JSONObject(get("server/storage"))
        return ImmichStorage(o.optLong("diskUseRaw"), o.optLong("diskSizeRaw"))
    }

    /** Months that have photos, newest first. */
    fun months(albumId: String?): List<PhotoMonth> = JSONArray(get("timeline/buckets", scope(albumId))).mapObjects { o ->
        PhotoMonth(o.text("timeBucket"), o.optInt("count"))
    }.filter { it.count > 0 }

    fun photos(month: PhotoMonth, albumId: String?): List<Photo> {
        // One array per property, all in the same order.
        val o = JSONObject(get("timeline/bucket", scope(albumId) + ("timeBucket" to month.key)))
        val ids = o.optJSONArray("id") ?: return emptyList()
        val image = o.optJSONArray("isImage")
        val duration = o.optJSONArray("duration")
        val favorite = o.optJSONArray("isFavorite")
        val taken = o.optJSONArray("fileCreatedAt")
        val offset = o.optJSONArray("localOffsetHours")
        val city = o.optJSONArray("city")
        val country = o.optJSONArray("country")
        val ratio = o.optJSONArray("ratio")
        return (0 until ids.length()).map { i ->
            val isVideo = !(image?.optBoolean(i, true) ?: true)
            Photo(
                id = ids.optString(i),
                isVideo = isVideo,
                durationSeconds = if (isVideo) seconds(duration, i) else 0,
                favorite = favorite?.optBoolean(i) ?: false,
                takenAt = localTime(taken?.optString(i).orEmpty(), offset?.optDouble(i, 0.0) ?: 0.0),
                place = listOf(city, country).map { if (it == null || it.isNull(i)) "" else it.optString(i) }.joined(),
                ratio = ratio?.optDouble(i, 1.0)?.toFloat()?.takeIf { it > 0 } ?: 1f,
            )
        }
    }

    /** One page of results. Needs Immich 4 for searches by content, and 3.2 for the others. */
    fun search(filter: PhotoFilter, cursor: String? = null, size: Int = 200): PhotoPage {
        val body = JSONObject().put("size", size).put("withExif", true).put("filter", conditions(filter))
        if (cursor != null) body.put("cursor", cursor)
        if (filter.byRelevance) body.put("query", filter.text.trim())
        val o = JSONObject(post(if (filter.byRelevance) "search/smart" else "search/metadata", body)).optJSONObject("assets")
            ?: throw ApiException.BadResponse()
        return PhotoPage(o.optJSONArray("items")?.mapObjects(::parsePhoto).orEmpty(), o.text("nextCursor").ifBlank { null })
    }

    /** How many results there are. A search by content ranks everything, so it has no such number. */
    fun count(filter: PhotoFilter): Int? =
        if (filter.byRelevance) null else JSONObject(post("search/statistics", JSONObject().put("filter", conditions(filter)))).optInt("total")

    private fun conditions(f: PhotoFilter): JSONObject {
        val o = JSONObject().put("visibility", equal("timeline"))
        val text = f.text.trim()
        if (text.isNotEmpty()) {
            when (f.match) {
                TextMatch.CONTENT -> Unit
                TextMatch.FILE_NAME -> o.put("originalFileName", JSONObject().put("like", text))
                TextMatch.DESCRIPTION -> o.put("description", JSONObject().put("like", text))
                TextMatch.TEXT_IN_PHOTO -> o.put("ocr", JSONObject().put("matches", text))
            }
        }
        f.videos?.let { o.put("type", equal(if (it) "VIDEO" else "IMAGE")) }
        if (f.favorites) o.put("isFavorite", equal(true))
        f.person?.let { o.put("personIds", JSONObject().put("all", JSONArray().put(it.id))) }
        f.country?.let { o.put("country", equal(it)) }
        f.city?.let { o.put("city", equal(it)) }
        f.camera?.let { o.put("model", equal(it)) }
        if (f.from != null || f.to != null) {
            val range = JSONObject()
            f.from?.let { range.put("gte", instant(it)) }
            f.to?.let { range.put("lt", instant(it.plusDays(1))) }
            o.put("takenAt", range)
        }
        if (f.notInAlbum) o.put("hasAlbums", equal(false))
        return o
    }

    private fun equal(value: Any) = JSONObject().put("eq", value)

    private fun instant(day: LocalDate) = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toString()

    /** Values that occur in the library, for the filters. */
    fun suggestions(kind: PhotoSuggestion, country: String? = null): List<String> =
        JSONArray(get("search/suggestions", mapOf("type" to kind.api, "country" to country))).let { a ->
            (0 until a.length()).filter { !a.isNull(it) }.map { a.optString(it) }.filter { it.isNotBlank() }.distinct()
        }

    /** Recognized people, those with a name first. */
    fun people(): List<PhotoPerson> {
        val all = mutableListOf<PhotoPerson>()
        for (page in 1..MAX_PEOPLE_PAGES) {
            val o = JSONObject(get("people", mapOf("page" to page, "size" to 500, "withHidden" to false)))
            all += o.optJSONArray("people")?.mapObjects { PhotoPerson(it.text("id"), it.text("name")) }.orEmpty()
            if (!o.optBoolean("hasNextPage")) break
        }
        return all.distinctBy { it.id }.sortedBy { it.name.isBlank() }
    }

    fun memories(day: LocalDate): List<PhotoMemory> =
        JSONArray(get("memories", mapOf("for" to day, "type" to "on_this_day"))).mapObjects { o ->
            PhotoMemory(
                id = o.text("id"),
                year = o.optJSONObject("data")?.optInt("year") ?: 0,
                photos = o.optJSONArray("assets")?.mapObjects(::parsePhoto).orEmpty(),
            )
        }.filter { it.photos.isNotEmpty() && it.year in 1 until day.year }.distinctBy { it.year }.sortedByDescending { it.year }

    private fun parsePhoto(o: JSONObject): Photo {
        val exif = o.optJSONObject("exifInfo")
        val isVideo = o.text("type") == "VIDEO"
        val width = o.optDouble("width", 0.0)
        val height = o.optDouble("height", 0.0)
        return Photo(
            id = o.text("id"),
            isVideo = isVideo,
            durationSeconds = if (isVideo) seconds(o.text("duration")) else 0,
            favorite = o.optBoolean("isFavorite"),
            // Local time, although it is written as if it were UTC.
            takenAt = localTime(o.text("localDateTime"), 0.0),
            place = listOf("city", "country").map { exif?.text(it).orEmpty() }.joined(),
            ratio = if (width > 0 && height > 0) (width / height).toFloat() else 1f,
        )
    }

    fun video(id: String): VideoSource {
        val address = Routes.inOrder(server.addresses).first()
        val base = Http.parseUrl(address.url) ?: throw ApiException.InvalidUrl()
        return VideoSource(
            base.newBuilder().addPathSegments("api/assets/$id/video/playback").build().toString(),
            mapOf("x-api-key" to server.apiKey.trim()),
            Http.clientFor(address.certFingerprint),
        )
    }

    /** Only the regular timeline: archived and locked photos stay where the user put them. */
    private fun scope(albumId: String?): Map<String, Any?> =
        if (albumId == null) mapOf("visibility" to "timeline", "withStacked" to true) else mapOf("albumId" to albumId)

    /** Milliseconds since Immich 3; "0:00:12.345" before. */
    private fun seconds(durations: JSONArray?, i: Int): Int =
        if (durations == null || durations.isNull(i)) 0 else seconds(durations.optString(i))

    private fun seconds(raw: String): Int {
        raw.toLongOrNull()?.let { return (it / 1000).toInt() }
        return raw.substringBefore('.').split(':').fold(0) { total, part -> total * 60 + (part.toIntOrNull() ?: 0) }
    }

    private fun localTime(utc: String, offsetHours: Double): LocalDateTime? = runCatching {
        val instant = if (utc.endsWith("Z") || '+' in utc) OffsetDateTime.parse(utc).toInstant() else LocalDateTime.parse(utc).toInstant(ZoneOffset.UTC)
        LocalDateTime.ofInstant(instant, ZoneOffset.ofTotalSeconds((offsetHours * 3600).toInt()))
    }.getOrNull()

    fun details(id: String): PhotoDetails {
        val o = JSONObject(get("assets/$id"))
        val exif = o.optJSONObject("exifInfo")
        val make = exif?.text("make").orEmpty()
        val model = exif?.text("model").orEmpty()
        return PhotoDetails(
            fileName = o.text("originalFileName"),
            description = exif?.text("description").orEmpty(),
            sizeBytes = exif?.optLong("fileSizeInByte") ?: 0,
            width = o.optInt("width").takeIf { it > 0 } ?: exif?.optInt("exifImageWidth") ?: 0,
            height = o.optInt("height").takeIf { it > 0 } ?: exif?.optInt("exifImageHeight") ?: 0,
            // Many cameras repeat their maker in the model name.
            camera = if (model.startsWith(make, ignoreCase = true)) model else "$make $model".trim(),
            lens = exif?.text("lensModel").orEmpty(),
            exposure = listOfNotNull(
                exif?.number("fNumber")?.let { "f/$it" },
                exif?.text("exposureTime")?.takeIf { it.isNotBlank() }?.let { "$it s" },
                exif?.number("iso")?.let { "ISO $it" },
                exif?.number("focalLength")?.let { "$it mm" },
            ),
            place = listOf("city", "state", "country").map { exif?.text(it).orEmpty() }.joined(),
            people = o.optJSONArray("people")?.mapObjects { it.text("name") }.orEmpty().filter { it.isNotBlank() },
        )
    }

    private fun JSONObject.number(name: String): String? =
        optDouble(name).takeIf { it > 0 }?.let { if (it % 1.0 == 0.0) it.toInt().toString() else "%.1f".format(java.util.Locale.ROOT, it) }

    fun albums(): List<PhotoAlbum> = JSONArray(get("albums")).mapObjects { o ->
        PhotoAlbum(
            id = o.text("id"),
            name = o.text("albumName"),
            count = o.optInt("assetCount"),
            coverId = o.text("albumThumbnailAssetId"),
            shared = o.optBoolean("shared"),
            updated = o.text("lastModifiedAssetTimestamp").ifBlank { o.text("updatedAt") },
        )
    }.sortedByDescending { it.updated }

    /** Storage by user. For administrators only. */
    fun users(): List<ImmichUser> = JSONObject(get("server/statistics")).optJSONArray("usageByUser")?.mapObjects { o ->
        ImmichUser(o.text("userName"), o.optInt("photos"), o.optInt("videos"), o.optLong("usage"))
    }.orEmpty().sortedByDescending { it.bytes }

    /** Background jobs. For administrators only. */
    fun queues(): List<ImmichQueue> = JSONArray(get("queues")).mapObjects { o ->
        val s = o.optJSONObject("statistics")
        ImmichQueue(
            name = o.text("name"),
            paused = o.optBoolean("isPaused"),
            active = s?.optInt("active") ?: 0,
            waiting = (s?.optInt("waiting") ?: 0) + (s?.optInt("delayed") ?: 0) + (s?.optInt("paused") ?: 0),
            failed = s?.optInt("failed") ?: 0,
        )
    }

    fun image(id: String, size: PhotoSize): ByteArray =
        rest.raw(
            if (size == PhotoSize.FACE) "api/people/$id/thumbnail" else "api/assets/$id/thumbnail",
            if (size == PhotoSize.FACE) emptyMap() else mapOf("size" to size.api),
        ) { r ->
            r.checkPermission()
            if (r.isSuccessful) r.body?.bytes() ?: ByteArray(0) else throw ApiException.Http(r.code)
        }

    private fun get(path: String, query: Map<String, Any?> = emptyMap()): String =
        rest.raw("api/$path", query, timeoutSec = 30) { r ->
            r.checkPermission()
            r.textOrThrow()
        }

    /** Searches are sent as POST; they change nothing. */
    private fun post(path: String, body: JSONObject): String =
        rest.raw("api/$path", body = body.toString().toBody(), timeoutSec = 60) { r ->
            r.checkPermission()
            r.textOrThrow()
        }

    /** Immich answers 401 to a wrong key, and 403 when the key lacks a permission. */
    private fun okhttp3.Response.checkPermission() {
        if (code == 403) throw ApiException.Forbidden()
    }

    private fun List<String>.joined() = filter { it.isNotBlank() }.joinToString(", ")

    companion object {
        private const val MAX_PEOPLE_PAGES = 6

        /** Everything this app asks for, apart from what only administrators can see. */
        val PERMISSIONS = listOf(
            "asset.read", "asset.view", "asset.statistics", "album.read", "memory.read", "person.read", "server.storage", "server.versionCheck",
        )

        fun missing(permissions: List<String>): List<String> =
            if ("all" in permissions) emptyList() else PERMISSIONS - permissions.toSet()

        /** Whether a key can change anything; this app never needs that. */
        fun canWrite(permissions: List<String>): Boolean =
            permissions.any { p -> p == "all" || p.substringAfterLast('.') in setOf("create", "update", "delete", "upload", "merge", "reassign", "rotate") }
    }
}
