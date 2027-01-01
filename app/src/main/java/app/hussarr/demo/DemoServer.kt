package app.hussarr.demo

import app.hussarr.data.Bookmark
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.FoundService
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSink
import okio.blackholeSink
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject

/** Pictures and the one video of the demo, drawn or read by the platform. */
interface DemoPictures {
    fun landscape(seed: Int, width: Int, height: Int): ByteArray
    fun face(seed: Int): ByteArray
    fun video(): ByteArray
    /** One page of paper as a picture. */
    fun paper(page: DemoPage): ByteArray
    fun pdf(pages: List<DemoPage>): ByteArray
}

/** What is printed on a page: a heading, and lines that can have an amount at their end. */
class DemoPage(val sender: String, val heading: String, val lines: List<Pair<String, String>>)

/**
 * Answers for made-up servers inside the app, so everything can be tried without a homelab.
 * It sits in the HTTP client: the rest of the app works as with real servers, and no request leaves
 * the phone. Changes are kept until the app is closed.
 */
object DemoServer : Interceptor {
    @Volatile
    var media: DemoPictures? = null

    /** Rooms and devices, which real servers tell over another connection. */
    internal fun places() = DemoSmartHome.places()

    val bookmarks = listOf(Bookmark("Hussarr", "https://hussarr.app/"), Bookmark("GitHub", "https://github.com/sutoramon/hussarr"))

    fun servers(): List<ServerConfig> = listOf(
        ServerType.SONARR, ServerType.RADARR, ServerType.QBITTORRENT, ServerType.PROWLARR,
        ServerType.IMMICH, ServerType.PAPERLESS, ServerType.UNRAID, ServerType.JELLYFIN, ServerType.SEERR, ServerType.BAZARR,
        ServerType.LIDARR, ServerType.HOME_ASSISTANT, ServerType.UPTIME_KUMA, ServerType.ADGUARD, ServerType.PLEX, ServerType.PROXMOX,
    ).map { ServerConfig(type = it.name, name = if (it == ServerType.UNRAID) "Tower" else "", baseUrl = ServerConfig.DEMO_URL + it.name.lowercase()) }

    /** What a search in the demo finds: what is there already, and one more to sign in to. */
    fun finds(): List<FoundService> = (servers().map { FoundService(it.serverType, it.baseUrl) } + FoundService(ServerType.EMBY, ServerConfig.DEMO_URL + "emby"))
        .sortedBy { it.type.displayName.lowercase() }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.toString().startsWith(ServerConfig.DEMO_URL)) return chain.proceed(request)
        val body = synchronized(this) { answer(DemoCall(request)) }
        val found = body !is Unit
        val bytes = when (body) {
            is ByteArray -> body
            is Unit -> ByteArray(0)
            else -> body.toString().toByteArray()
        }
        val type = when {
            request.url.encodedPath.endsWith("/playback") -> "video/mp4"
            request.url.encodedPath.endsWith("/preview/") -> "application/pdf"
            body is ByteArray -> "image/jpeg"
            else -> "application/json"
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(if (found) 200 else 404).message(if (found) "OK" else "Not Found")
            .header("Content-Length", bytes.size.toString())
            .apply { if (request.url.pathSegments.first() == "paperless") DemoPapers.HEADERS.forEach { (name, value) -> header(name, value) } }
            .body(bytes.toResponseBody(type.toMediaType()))
            .build()
    }

    /** [Unit] stands for "not found". */
    private fun answer(call: DemoCall): Any = when (call.service) {
        "art" -> picture(call)
        "sonarr" -> DemoLibrary.series.answer(call)
        "radarr" -> DemoLibrary.movies.answer(call)
        "qbittorrent" -> DemoDownloads.answer(call)
        "prowlarr" -> DemoDownloads.search(call)
        "immich" -> DemoPhotos.answer(call, media)
        "paperless" -> DemoPapers.answer(call, media)
        "unraid" -> DemoUnraid.answer(call)
        "lidarr" -> DemoMusic.answer(call)
        "home_assistant" -> DemoSmartHome.answer(call)
        "uptime_kuma" -> DemoKuma.answer(call)
        "adguard" -> DemoDns.answer(call)
        "proxmox" -> DemoProxmox.answer(call)
        "plex" -> DemoPlex.answer(call, media)
        "emby", "jellyfin", "seerr", "bazarr" -> DemoOthers.answer(call)
        else -> Unit
    }

    /** /art/poster/3, /art/fanart/3 or /art/face/3 */
    private fun picture(call: DemoCall): Any {
        val media = media ?: return Unit
        val (kind, seed) = call.path.split('/').let { it.first() to (it.last().toIntOrNull() ?: 0) }
        return when (kind) {
            "poster" -> media.landscape(seed, 300, 450)
            "album" -> media.landscape(seed, 400, 400)
            "fanart" -> media.landscape(seed, 960, 540)
            else -> media.face(seed)
        }
    }
}

private const val MAX_TEXT = 1L shl 20

/** A request, with the address of the service taken off its path. */
internal class DemoCall(request: Request) {
    val service: String = request.url.pathSegments.first()
    val path: String = request.url.pathSegments.drop(1).joinToString("/")
    val method: String = request.method
    private val url = request.url
    private val text: String by lazy {
        // An upload can be of any size, and only the fields in front of the file are of use here.
        val kept = Buffer()
        val sink = object : ForwardingSink(blackholeSink()) {
            override fun write(source: Buffer, byteCount: Long) {
                source.copyTo(kept, 0, minOf(byteCount, MAX_TEXT - kept.size))
                source.skip(byteCount)
            }
        }.buffer()
        request.body?.writeTo(sink)
        sink.flush()
        kept.readUtf8()
    }

    fun query(name: String): String? = url.queryParameter(name)
    fun id(): Long = path.substringAfterLast('/').toLongOrNull() ?: 0
    /** Fields of a form that also carries a file. */
    fun parts(name: String): List<String> =
        Regex("name=\"$name\"\r\n(?:[^\r\n]+\r\n)*\r\n([^\r\n]*)").findAll(text).map { it.groupValues[1] }.toList()
    fun part(name: String): String? = parts(name).firstOrNull()
    fun json(): JSONObject = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
    fun form(name: String): String =
        text.split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.let { java.net.URLDecoder.decode(it, "UTF-8") }.orEmpty()
}

internal fun obj(vararg fields: Pair<String, Any?>): JSONObject =
    JSONObject().apply { fields.forEach { (name, value) -> put(name, value ?: JSONObject.NULL) } }

internal fun arr(items: Iterable<Any?>): JSONArray = JSONArray().apply { items.forEach { put(it ?: JSONObject.NULL) } }

/** The demo speaks Hungarian or English, like the app. */
internal fun say(en: String, hu: String): String = if (java.util.Locale.getDefault().language == "hu") hu else en

internal fun art(kind: String, seed: Int) = "${ServerConfig.DEMO_URL}art/$kind/$seed"
