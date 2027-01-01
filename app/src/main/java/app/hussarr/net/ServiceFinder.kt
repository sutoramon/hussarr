package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** A service that answered at an address, ready for signing in. */
data class FoundService(val type: ServerType, val url: String) {
    val host: String get() = Http.parseUrl(url)?.host.orEmpty()
}

/** What a search did, for the user to see why something is missing. */
data class SearchReport(
    /** Devices that answered at all. */
    val devices: Int = 0,
    /** Addresses that took the connection but then said nothing in time. */
    val silent: List<String> = emptyList(),
    /** Addresses where something answered that the app does not know. */
    val unknown: List<String> = emptyList(),
)

/**
 * Looks for the services that the app knows, only when the user asks for it. What answers is asked
 * for its start page and a few public pages; no name, password or key is ever sent along.
 *
 * Connections at home get lost: Wi-Fi sleeps, and beside a VPN some ways lead nowhere. So nothing
 * is given up after one try, and each of the [routes] is tried; null is the way that Android chooses.
 */
class ServiceFinder(private val routes: List<SocketFactory?> = listOf(null), private val ports: List<Int> = PORTS) {
    private val awake = ConcurrentHashMap.newKeySet<String>()
    private val silent = ConcurrentHashMap.newKeySet<String>()
    private val unknown = ConcurrentHashMap.newKeySet<String>()
    /** The way that led to a host before. */
    private val ways = ConcurrentHashMap<String, Int>()

    val report: SearchReport get() = SearchReport(awake.size, (silent - unknown).sorted(), unknown.sorted())

    /**
     * [sure] are hosts that are known to be there: all their ports are tried patiently. Of the
     * [others] it is first found out who is there. Found services are reported as they come.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun search(sure: List<String>, others: List<String> = emptyList(), onProgress: (Float) -> Unit = {}, onFound: (FoundService) -> Unit) = coroutineScope {
        val patient = Dispatchers.IO.limitedParallelism(PATIENT)
        val quick = Dispatchers.IO.limitedParallelism(QUICK)
        val rest = others - sure.toSet()
        // Of the others, few will be there; guessing keeps the bar moving forward.
        val total = AtomicInteger(sure.size * ports.size + rest.size * (GREETING.size + 1))
        val done = AtomicInteger()
        fun step(n: Int = 1) = onProgress((done.addAndGet(n).toFloat() / total.get().coerceAtLeast(1)).coerceAtMost(1f))
        suspend fun thorough(hosts: List<String>) = coroutineScope {
            hosts.forEach { host ->
                ports.forEach { port ->
                    launch(patient) {
                        if (reach(host, port)) identify(host, port)?.let(onFound)
                        ensureActive()
                        step()
                    }
                }
            }
        }
        thorough(sure)
        coroutineScope {
            GREETING.forEach { port -> rest.forEach { host -> launch(quick) { if (host !in awake) greet(host, port); ensureActive(); step() } } }
        }
        // Once more for those who were asleep.
        coroutineScope { rest.forEach { host -> launch(quick) { if (host !in awake) greet(host, GREETING.first()); ensureActive(); step() } } }
        val there = rest.filter { it in awake }
        total.addAndGet(there.size * ports.size)
        thorough(there)
        // Now that everything is quiet, those that were open but too busy to answer.
        silent.toList().forEach { place ->
            launch(patient) { identify(place.substringBeforeLast(':'), place.substringAfterLast(':').toInt())?.let(onFound) }
        }
    }

    private enum class Answer { OPEN, CLOSED, SILENCE }

    private fun knock(host: String, port: Int, route: SocketFactory?, millis: Int): Answer = try {
        (route?.createSocket() ?: Socket()).use { it.connect(InetSocketAddress(host, port), millis) }
        Answer.OPEN
    } catch (e: ConnectException) {
        if (e.message.orEmpty().contains("refused", ignoreCase = true)) Answer.CLOSED else Answer.SILENCE
    } catch (_: IOException) {
        Answer.SILENCE
    }

    /** Whoever refuses a connection is there as well. */
    private fun greet(host: String, port: Int) {
        routes.forEachIndexed { i, route ->
            if (knock(host, port, route, GREET_MS) != Answer.SILENCE) {
                ways.putIfAbsent(host, i)
                awake += host
                return
            }
        }
    }

    /** Whether the port is open; only a clear refusal counts as no at once. */
    private fun reach(host: String, port: Int): Boolean {
        PATIENCE_MS.forEach { millis ->
            waysTo(host).forEach { i ->
                when (knock(host, port, routes[i], millis)) {
                    Answer.OPEN -> {
                        ways[host] = i
                        awake += host
                        return true
                    }
                    Answer.CLOSED -> {
                        ways.putIfAbsent(host, i)
                        awake += host
                        return false
                    }
                    Answer.SILENCE -> Unit
                }
            }
        }
        return false
    }

    private fun waysTo(host: String): List<Int> = routes.indices.sortedByDescending { it == ways[host] }

    private fun identify(host: String, port: Int): FoundService? {
        val name = if (':' in host) "[$host]" else host
        return identify("${if (port in SECURE) "https" else "http"}://$name:$port")
            ?: if (port in SECURE) null else identify("https://$name:$port", quiet = true)
    }

    /** What answers at this address, or null when it is nothing that the app knows or nothing answers. [quiet] leaves it out of the report. */
    fun identify(address: String, quiet: Boolean = false): FoundService? {
        val url = Http.parseUrl(address) ?: return null
        val place = "${url.host}:${url.port}"
        val found = try {
            Visit(if (quiet) 1 else TRIES).recognize(url)
        } catch (_: ProtocolException) {
            // No web server at all.
            return null
        } catch (_: IOException) {
            if (!quiet) silent += place
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        silent -= place
        if (found != null) unknown -= place else if (!quiet) unknown += place
        return found
    }

    private class Page(val url: HttpUrl, val code: Int, val text: String, val location: String, val realm: String) {
        val title = TITLE.find(text)?.groupValues?.get(1)?.trim().orEmpty()
    }

    /** Every single request is repeated when it gets lost, so that one of several does not spoil the rest. */
    private inner class Visit(private val tries: Int) {
        fun recognize(start: HttpUrl): FoundService? {
            var page = open(start)
            var hops = 0
            while (page.code in 300..399 && hops++ < MAX_HOPS) {
                val next = page.url.resolve(page.location) ?: break
                // Unraid sends visitors to a name of its own, which has a proper certificate.
                if (next.host.endsWith(".myunraid.net")) return FoundService(ServerType.UNRAID, next.base(""))
                JACKETT.find(next.encodedPath)?.let { return FoundService(ServerType.JACKETT, next.base(it.groupValues[1])) }
                if (next.host != page.url.host) break
                page = open(next)
            }
            val names = "${page.title} ${page.realm}"
            val base = page.url.base(PAGES.replace(page.url.encodedPath, ""))
            TITLES.entries.firstOrNull { (name, _) -> names.contains(name, ignoreCase = true) }?.let { return FoundService(it.value, base) }
            // Short names could be part of any title, so these have to be all of it.
            EXACT[page.title]?.let { return FoundService(it, base.removeSuffix("/web/index.html").removeSuffix("/web")) }
            if (page.title.endsWith("/Login") && page.text.contains("unraid", ignoreCase = true)) return FoundService(ServerType.UNRAID, base)
            // The sign-in page of AdGuard Home is only called "Login".
            if (page.url.encodedPath.endsWith("/login.html") && ask(page.url, "control/status")?.code in setOf(401, 403)) return FoundService(ServerType.ADGUARD, base)
            return PUBLIC.firstNotNullOfOrNull { (path, type) -> ask(start, path)?.let { type(it.text) } }?.let { FoundService(it, start.base("")) }
        }

        private fun ask(from: HttpUrl, path: String): Page? = try {
            open(from.newBuilder().encodedPath("/$path").query(null).build())
        } catch (_: IOException) {
            null
        }

        private fun open(url: HttpUrl): Page {
            val start = System.nanoTime()
            var lost: IOException? = null
            repeat(tries) {
                waysTo(url.host).forEach { i ->
                    if (lost != null && System.nanoTime() - start > ENOUGH_NS) throw lost!!
                    try {
                        return open(url, routes[i]).also { ways[url.host] = i }
                    } catch (e: ProtocolException) {
                        throw e
                    } catch (e: IOException) {
                        lost = e
                    }
                }
            }
            throw lost ?: IOException()
        }

        private fun open(url: HttpUrl, route: SocketFactory?): Page {
            val request = Request.Builder().url(url).header("Accept", "text/html, application/json").build()
            return client(url, route).newCall(request).execute().use { r ->
                Page(url, r.code, r.peekBody(MAX_BYTES).string(), r.header("Location").orEmpty(), r.header("WWW-Authenticate").orEmpty())
            }
        }

        /** Certificates that are not approved yet are accepted here, because nothing secret is sent; signing in asks the user. */
        private fun client(url: HttpUrl, route: SocketFactory?): OkHttpClient {
            val fingerprint = if (url.isHttps) certificate(url, route) else ""
            return Http.clientFor(fingerprint).newBuilder()
                .connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS)
                .apply { if (route != null) socketFactory(route) }
                .build()
        }
    }

    private val certificates = ConcurrentHashMap<String, String>()

    /** Only what was really seen is remembered; a lost connection is no answer. */
    private fun certificate(url: HttpUrl, route: SocketFactory?): String = certificates["${url.host}:${url.port}"]
        ?: (Http.fetchCertificate(url.toString(), route)?.fingerprint ?: throw IOException("No secure connection")).also { certificates["${url.host}:${url.port}"] = it }

    companion object {
        /** At once to hosts that are there; more would only make them and the Wi-Fi slower. */
        private const val PATIENT = 12
        private const val QUICK = 48
        private const val GREET_MS = 900
        private const val TRIES = 4
        private const val ENOUGH_NS = 14_000_000_000L
        private val PATIENCE_MS = listOf(1_500, 3_000)
        /** Enough to notice a device, even one whose firewall only lets its own service through. */
        private val GREETING = listOf(80, 443, 8123, 32400, 8006)
        private const val MAX_HOPS = 4
        private const val MAX_BYTES = 256L * 1024
        private val SECURE = setOf(443, 8443, 8006)

        /** The usual ports of the services and a few that people like to move them to. */
        val PORTS: List<Int> = (listOf(80, 443, 8080, 8096) + ServerType.entries.map { it.defaultPort } + listOf(8081, 8085, 8090, 8443)).distinct()

        private val TITLE = Regex("<title[^>]*>([^<]*)</title>", RegexOption.IGNORE_CASE)
        private val JACKETT = Regex("^(.*)/UI/(?:Login|Dashboard|TestCookie)$", RegexOption.IGNORE_CASE)

        /** Where a visitor ends up, behind the address that the app needs. */
        private val PAGES = Regex("(?:/accounts)?/(?:login(?:\\.html)?|dashboard|setup|lovelace.*)?/?$")

        private val TITLES = mapOf(
            "Sonarr" to ServerType.SONARR, "Radarr" to ServerType.RADARR, "Lidarr" to ServerType.LIDARR, "Prowlarr" to ServerType.PROWLARR,
            "Jackett" to ServerType.JACKETT, "Bazarr" to ServerType.BAZARR, "SABnzbd" to ServerType.SABNZBD, "qBittorrent" to ServerType.QBITTORRENT,
            "Paperless-ngx" to ServerType.PAPERLESS, "Uptime Kuma" to ServerType.UPTIME_KUMA, "Home Assistant" to ServerType.HOME_ASSISTANT,
            "AdGuard Home" to ServerType.ADGUARD, "Proxmox Virtual Environment" to ServerType.PROXMOX,
        )

        private val EXACT = mapOf("Emby" to ServerType.EMBY, "Jellyfin" to ServerType.JELLYFIN)

        /** Pages that need no sign-in, for services whose start page does not tell. */
        private val PUBLIC: List<Pair<String, (String) -> ServerType?>> = listOf(
            "System/Info/Public" to { t -> ServerType.JELLYFIN.takeIf { "\"ProductName\":\"Jellyfin" in t } ?: ServerType.EMBY.takeIf { "\"ServerName\"" in t && "\"Id\"" in t } },
            "api/server/ping" to { t -> ServerType.IMMICH.takeIf { PONG.containsMatchIn(t) } },
            "identity" to { t -> ServerType.PLEX.takeIf { "MediaContainer" in t && "machineIdentifier" in t } },
            "api/v1/status" to { t -> ServerType.SEERR.takeIf { "\"commitTag\"" in t } },
            "api/auth" to { t -> ServerType.PIHOLE.takeIf { "\"session\"" in t && "\"totp\"" in t } },
        )
        private val PONG = Regex("\"res\"\\s*:\\s*\"pong\"")

        private fun HttpUrl.base(path: String): String = newBuilder().encodedPath(path.ifEmpty { "/" }).query(null).fragment(null).build().toString().trimEnd('/')

        /** All addresses of the network that a phone with this address is in; of a large one only the nearest. */
        fun neighbours(address: String, prefix: Int): List<String> {
            val parts = address.split('.').mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
            if (parts.size != 4 || prefix !in 1..32) return emptyList()
            val own = parts.fold(0L) { sum, n -> sum * 256 + n }
            val size = 1L shl (32 - prefix.coerceIn(24, 32))
            val start = own / size * size
            val all = if (size <= 2) start until start + size else start + 1 until start + size - 1
            return all.filter { it != own }.map { n -> listOf(n shr 24, n shr 16 and 255, n shr 8 and 255, n and 255).joinToString(".") }
        }

        /** Already in the app, under either of its addresses. */
        fun isKnown(found: FoundService, servers: List<ServerConfig>): Boolean {
            val url = Http.parseUrl(found.url) ?: return false
            return servers.any { s ->
                s.serverType == found.type && s.addresses.any { a -> Http.parseUrl(a.url)?.let { it.host == url.host && it.port == url.port && it.encodedPath.trimEnd('/') == url.encodedPath.trimEnd('/') } == true }
            }
        }

        /** What a container is by the name of its image, for when its page can't be reached just now. */
        fun typeOfImage(image: String): ServerType? {
            val name = image.substringBefore('@').substringAfterLast('/').substringBefore(':').lowercase().removePrefix("arch-").removePrefix("docker-").removeSuffix("vpn")
            return IMAGES[name]
        }

        private val IMAGES = mapOf(
            "sonarr" to ServerType.SONARR, "radarr" to ServerType.RADARR, "lidarr" to ServerType.LIDARR, "prowlarr" to ServerType.PROWLARR, "bazarr" to ServerType.BAZARR,
            "jackett" to ServerType.JACKETT, "qbittorrent" to ServerType.QBITTORRENT, "qbittorrent-nox" to ServerType.QBITTORRENT, "sabnzbd" to ServerType.SABNZBD,
            "emby" to ServerType.EMBY, "embyserver" to ServerType.EMBY, "jellyfin" to ServerType.JELLYFIN, "plex" to ServerType.PLEX, "pms-docker" to ServerType.PLEX, "plexpass" to ServerType.PLEX,
            "seerr" to ServerType.SEERR, "overseerr" to ServerType.SEERR, "jellyseerr" to ServerType.SEERR, "immich-server" to ServerType.IMMICH, "immich" to ServerType.IMMICH,
            "paperless-ngx" to ServerType.PAPERLESS, "uptime-kuma" to ServerType.UPTIME_KUMA, "home-assistant" to ServerType.HOME_ASSISTANT, "homeassistant" to ServerType.HOME_ASSISTANT,
            "adguardhome" to ServerType.ADGUARD, "pihole" to ServerType.PIHOLE,
        )

        /** Many servers answer on the plain and on the secure port; one of them is enough. */
        fun withoutTwins(found: List<FoundService>): List<FoundService> = found.distinct().let { list ->
            fun FoundService.main(): Boolean = Http.parseUrl(url)?.port in setOf(80, 443)
            list.filterNot { f -> f.main() && f.url.startsWith("https:") && list.any { it !== f && it.type == f.type && it.host == f.host && it.main() && it.url.startsWith("http:") } }
        }

        /** The page of the service's own web interface that shows or makes the key; null when it has none of its own. */
        fun keyPage(server: ServerConfig): String? {
            val path = when (server.serverType) {
                ServerType.SONARR, ServerType.RADARR, ServerType.LIDARR, ServerType.PROWLARR, ServerType.BAZARR -> "/settings/general"
                ServerType.JACKETT -> "/UI/Dashboard"
                ServerType.SABNZBD -> "/config/general/"
                ServerType.SEERR -> "/settings/main"
                ServerType.JELLYFIN -> "/web/#/dashboard/keys"
                ServerType.IMMICH -> "/user-settings?isOpen=api-keys"
                ServerType.HOME_ASSISTANT -> "/profile/security"
                ServerType.UPTIME_KUMA -> "/settings/api-keys"
                ServerType.UNRAID -> "/Settings/ManagementAccess"
                ServerType.PIHOLE -> "/admin/settings/api"
                ServerType.PAPERLESS, ServerType.PROXMOX, ServerType.EMBY -> "/"
                ServerType.PLEX -> "/web"
                ServerType.ADGUARD, ServerType.QBITTORRENT -> return null
            }
            val base = server.baseUrl.trim().trimEnd('/')
            return if (server.isDemo || Http.parseUrl(base) == null) null else base + path
        }
    }
}
