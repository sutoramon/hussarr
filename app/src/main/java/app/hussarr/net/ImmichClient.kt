package app.hussarr.net

import app.hussarr.data.ServerConfig
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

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

/** Which photos a timeline has: of the library, of an album, or those that were put aside. */
data class PhotoScope(val albumId: String? = null, val archive: Boolean = false, val trash: Boolean = false)

/** A place that can be given to photos. */
data class PhotoPlace(val name: String, val region: String, val latitude: Double, val longitude: Double)

/** What the API key and the settings of the server allow. */
data class PhotoRights(
    /** Favorites, archive, description, date and place. */
    val edit: Boolean = false,
    /** Only when the server keeps deleted photos for a while. */
    val trash: Boolean = false,
    val upload: Boolean = false,
    val createAlbum: Boolean = false,
    val editAlbum: Boolean = false,
    val deleteAlbum: Boolean = false,
    val addToAlbum: Boolean = false,
    val removeFromAlbum: Boolean = false,
    val renamePerson: Boolean = false,
    val mergePeople: Boolean = false,
    val share: Boolean = false,
    val seeLinks: Boolean = false,
    val deleteLinks: Boolean = false,
    /** The key may delete, but the server has no trash, so this app doesn't. */
    val trashIsOff: Boolean = false,
    /** How long the trash keeps photos, or null when unknown. */
    val trashDays: Int? = null,
) {
    val any: Boolean get() = edit || trash || share || upload || addToAlbum || removeFromAlbum
}

/** Lets anyone who has [url] see some photos without signing in. */
data class SharedLink(
    val id: String,
    val url: String,
    /** The album, or null for single photos, of which there are [count]. */
    val album: String?,
    val count: Int,
    val expires: Instant?,
    val download: Boolean,
)

/** A photo or video from the phone. */
class PhotoUpload(val fileName: String, val mime: String, val size: Long, val sha1: String, val takenAt: Instant, val open: () -> InputStream)

/** [duplicate] when the server had the same file already; [id] is that one then. */
data class PhotoUploaded(val id: String, val duplicate: Boolean)

data class PhotoDetails(
    val fileName: String,
    /** Where the camera was, for changes of the date. */
    val zone: ZoneId?,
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

/**
 * Immich. Changes are only made for something that the user does. Deleting moves to the trash;
 * this client has no way to delete photos for good.
 */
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
    fun months(scope: PhotoScope = PhotoScope()): List<PhotoMonth> = JSONArray(get("timeline/buckets", query(scope))).mapObjects { o ->
        PhotoMonth(o.text("timeBucket"), o.optInt("count"))
    }.filter { it.count > 0 }

    fun photos(month: PhotoMonth, scope: PhotoScope = PhotoScope()): List<Photo> {
        // One array per property, all in the same order.
        val o = JSONObject(get("timeline/bucket", query(scope) + ("timeBucket" to month.key)))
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
            server.extraHeaders + ("x-api-key" to server.apiKey.trim()),
            Http.clientFor(address.certFingerprint),
        )
    }

    /** Only the regular timeline: archived and locked photos stay where the user put them. */
    private fun query(scope: PhotoScope): Map<String, Any?> = when {
        scope.trash -> mapOf("isTrashed" to true)
        scope.archive -> mapOf("visibility" to "archive")
        scope.albumId != null -> mapOf("albumId" to scope.albumId)
        else -> mapOf("visibility" to "timeline", "withStacked" to true)
    }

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
            // "Europe/Budapest" or "UTC+2"
            zone = exif?.text("timeZone")?.takeIf { it.isNotBlank() }?.let { runCatching { ZoneId.of(it) }.getOrNull() },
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

    fun rights(): PhotoRights {
        val key = permissions()
        fun may(vararg names: String) = "all" in key || key.containsAll(names.toList())
        val trash = trashIsOn()
        val days = runCatching { JSONObject(get("server/config")).optInt("trashDays") }.getOrNull()?.takeIf { it > 0 }
        return PhotoRights(
            edit = may("asset.update"),
            trash = trash && may("asset.delete"),
            upload = may("asset.upload"),
            createAlbum = may("album.create"),
            editAlbum = may("album.update"),
            deleteAlbum = may("album.delete"),
            addToAlbum = may("albumAsset.create"),
            removeFromAlbum = may("albumAsset.delete"),
            renamePerson = may("person.update"),
            mergePeople = may("person.merge"),
            share = may("sharedLink.create"),
            seeLinks = may("sharedLink.read"),
            deleteLinks = may("sharedLink.delete"),
            trashIsOff = !trash && may("asset.delete"),
            trashDays = days,
        )
    }

    private fun trashIsOn() = JSONObject(get("server/features")).optBoolean("trash")

    fun setFavorite(ids: List<String>, on: Boolean) = change(ids, JSONObject().put("isFavorite", on))

    /** Archived photos stay in their albums, but leave the timeline. */
    fun setArchived(ids: List<String>, on: Boolean) = change(ids, JSONObject().put("visibility", if (on) "archive" else "timeline"))

    fun setPlace(ids: List<String>, place: PhotoPlace) =
        change(ids, JSONObject().put("latitude", place.latitude).put("longitude", place.longitude))

    fun setDescription(id: String, text: String) =
        change(listOf(id), JSONObject().put("description", text.trim().ifEmpty { JSONObject.NULL }))

    /** [at] is the local time where the photo was taken. */
    fun setDate(id: String, at: LocalDateTime, zone: ZoneId) {
        send("PATCH", "assets/$id", JSONObject().put("dateTimeOriginal", at.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)))
    }

    private fun change(ids: List<String>, what: JSONObject) {
        send("PATCH", "assets", what.put("ids", JSONArray(ids)))
    }

    /**
     * Without a trash, Immich removes photos for good on the next night, even if it is only asked
     * to put them there. So the server is asked right before, whatever was known earlier.
     */
    fun moveToTrash(ids: List<String>) {
        if (!trashIsOn()) throw ApiException.Rejected()
        send("DELETE", "assets", JSONObject().put("ids", JSONArray(ids)).put("force", false))
    }

    fun restore(ids: List<String>) {
        send("POST", "trash/restore/assets", JSONObject().put("ids", JSONArray(ids)))
    }

    /** Returns the id of the new album. */
    fun createAlbum(name: String, ids: List<String> = emptyList()): String =
        JSONObject(send("POST", "albums", JSONObject().put("albumName", name.trim()).put("assetIds", JSONArray(ids)))).text("id")

    fun renameAlbum(id: String, name: String) {
        send("PATCH", "albums/$id", JSONObject().put("albumName", name.trim()))
    }

    /** The photos stay in the library. */
    fun deleteAlbum(id: String) {
        send("DELETE", "albums/$id", null)
    }

    /** Returns how many were refused. Those that are in the album already don't count. */
    fun addToAlbum(id: String, ids: List<String>): Int = refused(send("PUT", "albums/$id/assets", JSONObject().put("ids", JSONArray(ids))))

    fun removeFromAlbum(id: String, ids: List<String>): Int = refused(send("DELETE", "albums/$id/assets", JSONObject().put("ids", JSONArray(ids))))

    private fun refused(answer: String): Int =
        JSONArray(answer).mapObjects { !it.optBoolean("success") && it.text("error") != "duplicate" }.count { it }

    fun renamePerson(id: String, name: String) {
        send("PATCH", "people/$id", JSONObject().put("name", name.trim()))
    }

    /** [other] becomes part of [person], which can't be undone. */
    fun mergePeople(person: String, other: String) {
        if (refused(send("POST", "people/merge", JSONObject().put("ids", JSONArray(listOf(person, other))))) > 0) throw ApiException.Rejected()
    }

    /** Newest first. */
    fun links(): List<SharedLink> {
        val base = linkBase()
        return JSONArray(get("shared-links")).mapObjects { o -> link(o, base) to o.text("createdAt") }.sortedByDescending { it.second }.map { it.first }
    }

    /** Without [download], Immich also hides where and with what a photo was taken. */
    fun share(ids: List<String>, album: String?, expires: Instant?, download: Boolean): SharedLink {
        val body = JSONObject().put("showMetadata", download).put("allowDownload", download)
            .put("expiresAt", expires?.toString() ?: JSONObject.NULL)
        if (album != null) body.put("type", "ALBUM").put("albumId", album) else body.put("type", "INDIVIDUAL").put("assetIds", JSONArray(ids))
        return link(JSONObject(send("POST", "shared-links", body)), linkBase())
    }

    /** The photos stay; only the link stops working. */
    fun deleteLink(id: String) {
        send("DELETE", "shared-links/$id", null)
    }

    /** The administrator can set an address for links that works from outside. */
    private fun linkBase(): String =
        runCatching { JSONObject(get("server/config")).text("externalDomain") }.getOrDefault("").ifBlank { server.baseUrl }.trimEnd('/')

    private fun link(o: JSONObject, base: String) = SharedLink(
        id = o.text("id"),
        url = if (o.text("slug").isBlank()) "$base/share/${o.text("key")}" else "$base/s/${o.text("slug")}",
        album = o.optJSONObject("album")?.text("albumName"),
        count = o.optJSONObject("album")?.optInt("assetCount") ?: o.optJSONArray("assets")?.length() ?: 0,
        expires = runCatching { Instant.parse(o.text("expiresAt")) }.getOrNull(),
        download = o.optBoolean("allowDownload"),
    )

    fun places(name: String): List<PhotoPlace> = JSONArray(get("search/places", mapOf("name" to name.trim()))).mapObjects { o ->
        PhotoPlace(o.text("name"), listOf(o.text("admin2name"), o.text("admin1name")).joined(), o.optDouble("latitude"), o.optDouble("longitude"))
    }.filter { it.latitude.isFinite() && it.longitude.isFinite() }

    fun upload(photo: PhotoUpload): PhotoUploaded {
        val file = object : RequestBody() {
            override fun contentType() = photo.mime.toMediaTypeOrNull()
            override fun contentLength() = photo.size
            override fun writeTo(sink: BufferedSink) {
                photo.open().source().use(sink::writeAll)
            }
        }
        // The date in the photo itself wins; this one is for files without any.
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("fileCreatedAt", photo.takenAt.toString())
            .addFormDataPart("fileModifiedAt", photo.takenAt.toString())
            .addFormDataPart("filename", photo.fileName)
            .addFormDataPart("assetData", photo.fileName, file)
            .build()
        return rest.raw("api/assets", extraHeaders = mapOf("x-immich-checksum" to photo.sha1), body = body, timeoutSec = 600) { r ->
            r.checkPermission()
            JSONObject(r.textOrThrow()).let { PhotoUploaded(it.text("id"), it.text("status") == "duplicate") }
        }
    }

    private fun send(method: String, path: String, body: JSONObject?): String =
        rest.raw("api/$path", body = body?.toString()?.toBody(), method = method, timeoutSec = 60) { r ->
            r.checkPermission()
            r.textOrThrow()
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

        /** What is needed to look at everything, apart from what only administrators can see. */
        val PERMISSIONS = listOf(
            "asset.read", "asset.view", "asset.statistics", "album.read", "memory.read", "person.read", "server.storage", "server.versionCheck",
        )

        fun missing(permissions: List<String>): List<String> =
            if ("all" in permissions) emptyList() else PERMISSIONS - permissions.toSet()

        /** For changes, each of which can be left out. */
        val EDIT_PERMISSIONS = listOf(
            "asset.update", "asset.delete", "asset.upload", "album.create", "album.update", "album.delete", "albumAsset.create", "albumAsset.delete",
            "person.update", "person.merge", "sharedLink.create", "sharedLink.read", "sharedLink.delete",
        )
    }
}
