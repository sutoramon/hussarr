package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ContainerPlace
import app.hussarr.net.FoundService
import app.hussarr.net.SearchReport
import app.hussarr.net.ServiceFinder
import app.hussarr.net.UnraidClient
import app.hussarr.ui.discovery.hostOf
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceFinderTest {
    private fun page(title: String, more: String = "") = MockResponse().setBody("<!doctype html><html><head><title>$title</title></head><body>$more</body></html>")
    private fun to(place: String) = MockResponse().setResponseCode(302).setHeader("Location", place)

    /** Everything else is "not found". */
    private fun server(vararg answers: Pair<String, MockResponse>) = FakeServer { call -> answers.toMap()[call.path] ?: status(404) }

    private fun FakeServer.address() = web.url("/").toString().trimEnd('/')
    private fun found(vararg answers: Pair<String, MockResponse>): Pair<ServerType, String>? {
        val s = server(*answers)
        return ServiceFinder().identify(s.address())?.let { it.type to it.url.removePrefix(s.address()) }
    }

    @Test
    fun `services are known by their start page`() {
        assertEquals(ServerType.SONARR to "", found("/" to to("/login?returnUrl=%2F"), "/login" to page("Login - Sonarr")))
        assertEquals(ServerType.RADARR to "/radarr", found("/" to to("/radarr/"), "/radarr/" to to("/radarr/login?returnUrl=/radarr/"), "/radarr/login" to page("Login - Radarr")))
        assertEquals(ServerType.PROWLARR to "", found("/" to status(401).setHeader("WWW-Authenticate", "Basic realm=\"Prowlarr\"")))
        assertEquals(ServerType.BAZARR to "", found("/" to page("Bazarr")))
        assertEquals(ServerType.SABNZBD to "/sabnzbd", found("/" to to("/sabnzbd/"), "/sabnzbd/" to to("/sabnzbd/login/"), "/sabnzbd/login/" to page("SABnzbd - Login")))
        assertEquals(ServerType.QBITTORRENT to "", found("/" to page("qBittorrent WebUI")))
        assertEquals(ServerType.PAPERLESS to "", found("/" to to("/accounts/login/?next=/"), "/accounts/login/" to page("\n  Paperless-ngx sign in\n")))
        assertEquals(ServerType.UPTIME_KUMA to "", found("/" to to("/dashboard"), "/dashboard" to page("Uptime Kuma")))
        assertEquals(ServerType.PROXMOX to "", found("/" to page("pve - Proxmox Virtual Environment")))
        assertEquals(ServerType.JACKETT to "/jackett", found("/" to to("/jackett/UI/Dashboard")))
        assertEquals(ServerType.UNRAID to "", found("/" to to("/login"), "/login" to page("Tower/Login", "<a href='https://unraid.net'>")))
        assertEquals(ServerType.ADGUARD to "", found("/" to to("login.html"), "/login.html" to page("Login"), "/control/status" to status(401)))
    }

    @Test
    fun `others are known by a public page`() {
        assertEquals(ServerType.JELLYFIN to "", found("/" to to("web/index.html"), "/System/Info/Public" to json("""{"ServerName":"nas","Version":"10.11","ProductName":"Jellyfin Server","Id":"1"}""")))
        assertEquals(ServerType.EMBY to "", found("/System/Info/Public" to json("""{"ServerName":"nas","Version":"4.9","Id":"1"}""")))
        assertEquals(ServerType.IMMICH to "", found("/" to page(""), "/api/server/ping" to json("""{"res":"pong"}""")))
        assertEquals(ServerType.PLEX to "", found("/" to status(401), "/identity" to MockResponse().setBody("""<MediaContainer size="0" machineIdentifier="a" version="1"/>""")))
        assertEquals(ServerType.SEERR to "", found("/" to page("Movies for all"), "/api/v1/status" to json("""{"version":"3.1.0","commitTag":"local"}""")))
        assertEquals(ServerType.PIHOLE to "", found("/" to status(403), "/api/auth" to status(401).setBody("""{"session":{"valid":false,"totp":false,"sid":null}}""")))
    }

    @Test
    fun `what the app does not know is left alone`() {
        assertNull(found("/" to page("Router"), "/login" to page("x")))
        assertNull(found("/" to page("Login", "nothing")))
        // A page that answers everything with itself.
        assertNull(ServiceFinder().identify(FakeServer { page("Grafana") }.address()))
        // Never to another host, and not in circles.
        assertNull(found("/" to to("http://example.invalid/Sonarr")))
        assertNull(found("/" to to("/")))
        assertEquals("https://192-168-1-5.abc.myunraid.net", ServiceFinder().identify(server("/" to to("https://192-168-1-5.abc.myunraid.net/Main")).address())?.url)
        assertNull(ServiceFinder().identify("nonsense"))
    }

    @Test
    fun `searching sends nothing secret and reports each service`() = runBlocking {
        val sonarr = server("/" to page("Sonarr"))
        val other = server("/" to page("Something"))
        val closed = FakeServer { status(200) }.run { web.port.also { web.shutdown() } }
        val found = CopyOnWriteArrayList<FoundService>()
        val progress = CopyOnWriteArrayList<Float>()
        val finder = ServiceFinder(ports = listOf(closed, other.web.port, sonarr.web.port))
        finder.search(listOf("127.0.0.1"), onProgress = progress::add) { found += it }
        assertEquals(SearchReport(1, emptyList(), listOf("127.0.0.1:${other.web.port}")), finder.report)
        assertEquals(listOf(FoundService(ServerType.SONARR, "http://127.0.0.1:${sonarr.web.port}")), found.toList())
        assertEquals(1f, progress.max())
        (sonarr.calls + other.calls).forEach { assertEquals("GET", it.method); assertNull(it.cookie) }
        repeat(other.calls.size) { assertNull(other.web.takeRequest().getHeader("Authorization")) }
    }

    /** Loses connections the way a sleeping Wi-Fi does. */
    private class Lossy(private val lost: (Int) -> Boolean) : SocketFactory() {
        val count = AtomicInteger()
        override fun createSocket() = object : Socket() {
            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                if (lost(count.incrementAndGet())) throw SocketTimeoutException("lost")
                super.connect(endpoint, timeout)
            }
        }
        override fun createSocket(host: String?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: String?, port: Int, a: InetAddress?, b: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress?, port: Int, a: InetAddress?, b: Int) = throw UnsupportedOperationException()
    }

    private fun search(routes: List<SocketFactory?>, vararg servers: FakeServer): Set<ServerType> = runBlocking {
        val found = CopyOnWriteArrayList<FoundService>()
        ServiceFinder(routes, servers.map { it.web.port }).search(listOf("127.0.0.1")) { found += it }
        found.map { it.type }.toSet()
    }

    @Test
    fun `lost connections and dead ways do not hide a service`() {
        val servers = arrayOf(server("/" to page("Sonarr")), server("/" to page("Radarr")), server("/" to to("/UI/Login")), server("/System/Info/Public" to json("""{"ServerName":"nas","Id":"1"}""")))
        val all = setOf(ServerType.SONARR, ServerType.RADARR, ServerType.JACKETT, ServerType.EMBY)
        // A VPN that forbids the way over Wi-Fi, or one that does not lead home.
        val dead = Lossy { true }
        assertEquals(all, search(listOf(null, dead), *servers))
        assertEquals(all, search(listOf(dead, null), *servers))
        repeat(5) { assertEquals(all, search(listOf(Lossy { it % 2 == 1 }, null), *servers)) }
        // Only one way, and every third connection lost on it.
        repeat(5) { assertEquals(setOf(ServerType.SONARR), search(listOf(Lossy { it % 3 == 1 }), servers[0])) }
        assertEquals(emptySet<ServerType>(), search(listOf(dead), *servers))
    }

    @Test
    fun `a request that gets lost on the way is sent again`() {
        // Each address answers only every third time, also those behind the first page.
        val asked = ConcurrentHashMap<String, Int>()
        val pages = mapOf("/" to to("web/index.html"), "/web/index.html" to page(""), "/System/Info/Public" to json("""{"ServerName":"nas","Id":"1"}"""))
        val emby = FakeServer { call ->
            if (asked.merge(call.path, 1, Int::plus)!! % 3 != 0) MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) else pages[call.path] ?: status(404)
        }
        assertEquals(FoundService(ServerType.EMBY, emby.address()), ServiceFinder().identify(emby.address()))
        assertEquals(ServerType.EMBY to "", found("/" to to("web/index.html"), "/web/index.html" to page("Emby")))
        assertEquals(ServerType.JELLYFIN to "/media", found("/" to to("/media/web/"), "/media/web/" to page("Jellyfin")))
    }

    @Test
    fun `who was too busy gets a second visit`() {
        val asked = AtomicInteger()
        // More than one visit puts up with.
        val sonarr = FakeServer { if (asked.incrementAndGet() <= 5) MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) else page("Sonarr") }
        assertEquals(setOf(ServerType.SONARR), search(listOf(null), sonarr))
    }

    @Test
    fun `unknown hosts are greeted first`() = runBlocking {
        val sonarr = server("/" to page("Sonarr"))
        val found = CopyOnWriteArrayList<FoundService>()
        // Nothing listens on the ports of the greeting, but the refusal shows that somebody is there.
        ServiceFinder(ports = listOf(sonarr.web.port)).search(emptyList(), listOf("127.0.0.1")) { found += it }
        assertEquals(listOf(ServerType.SONARR), found.map { it.type })
    }

    @Test
    fun `images of containers`() {
        mapOf(
            "lscr.io/linuxserver/radarr:latest" to ServerType.RADARR, "binhex/arch-qbittorrentvpn" to ServerType.QBITTORRENT, "emby/embyserver:beta" to ServerType.EMBY,
            "ghcr.io/immich-app/immich-server:v4" to ServerType.IMMICH, "plexinc/pms-docker" to ServerType.PLEX, "localhost:5000/sonarr@sha256:ab" to ServerType.SONARR,
            "ghcr.io/onedr0p/exportarr" to null, "ghcr.io/immich-app/immich-machine-learning" to null, "postgres:16" to null, "" to null,
        ).forEach { (image, type) -> assertEquals(image, type, ServiceFinder.typeOfImage(image)) }
    }

    @Test
    fun `addresses around the phone`() {
        val near = ServiceFinder.neighbours("192.168.1.20", 24)
        assertEquals(253, near.size)
        assertTrue("192.168.1.1" in near && "192.168.1.254" in near)
        assertFalse("192.168.1.20" in near || "192.168.1.0" in near || "192.168.1.255" in near)
        assertEquals(253, ServiceFinder.neighbours("10.0.3.7", 8).size)
        assertTrue("10.0.3.9" in ServiceFinder.neighbours("10.0.3.7", 8))
        assertEquals(listOf("192.168.1.129"), ServiceFinder.neighbours("192.168.1.130", 30))
        assertEquals(emptyList<String>(), ServiceFinder.neighbours("fe80::1", 64))
    }

    @Test
    fun `known ones and twins`() {
        val config = FakeServer { status(200) }.config(ServerType.SONARR).copy(baseUrl = "http://nas:8989/", altUrl = "http://100.1.1.1:8989")
        assertTrue(ServiceFinder.isKnown(FoundService(ServerType.SONARR, "http://nas:8989"), listOf(config)))
        assertTrue(ServiceFinder.isKnown(FoundService(ServerType.SONARR, "http://100.1.1.1:8989"), listOf(config)))
        assertFalse(ServiceFinder.isKnown(FoundService(ServerType.SONARR, "http://nas:8990"), listOf(config)))
        assertFalse(ServiceFinder.isKnown(FoundService(ServerType.RADARR, "http://nas:8989"), listOf(config)))
        val plain = FoundService(ServerType.UNRAID, "http://nas")
        assertEquals(listOf(plain), ServiceFinder.withoutTwins(listOf(FoundService(ServerType.UNRAID, "https://nas"), plain, plain)))
        val two = listOf(FoundService(ServerType.SONARR, "http://nas:8989"), FoundService(ServerType.SONARR, "http://nas:8990"))
        assertEquals(two, ServiceFinder.withoutTwins(two))
    }

    @Test
    fun `typed address`() {
        assertEquals("192.168.1.10" to null, hostOf(" 192.168.1.10 "))
        assertEquals("nas" to "http://nas:8990", hostOf("nas:8990"))
        assertEquals("nas.example.org" to "https://nas.example.org", hostOf("https://nas.example.org/"))
        assertNull(hostOf(""))
        assertNull(hostOf("not an address"))
    }

    @Test
    fun `containers of Unraid tell their addresses`() {
        val server = FakeServer { call ->
            // An earlier version of its interface does not know one of the fields.
            if ("lanIpPorts" in call.body) status(400).setBody("""{"errors":[{"message":"Cannot query field \"lanIpPorts\" on type \"DockerContainer\"."}]}""")
            else json("""{"data":{"docker":{"containers":[
                {"id":"1","image":"linuxserver/sonarr","state":"RUNNING","webUiUrl":"http://nas:8990"},{"id":"2","state":"EXITED","webUiUrl":"http://nas:1"},{"id":"3","state":"RUNNING","webUiUrl":null}]}}}""")
        }
        assertEquals(listOf(ContainerPlace("linuxserver/sonarr", listOf("http://nas:8990"))), UnraidClient(server.config(ServerType.UNRAID)).containerAddresses())
        val new = FakeServer { json("""{"data":{"docker":{"containers":[{"id":"1","state":"RUNNING","webUiUrl":null,"lanIpPorts":["192.168.1.5:7878"]}]}}}""") }
        assertEquals(listOf("http://192.168.1.5:7878"), UnraidClient(new.config(ServerType.UNRAID)).containerAddresses().single().addresses)
    }

    @Test
    fun `every service tells where its key is, and only on its own pages`() {
        ServerType.entries.forEach { type ->
            val page = ServiceFinder.keyPage(FakeServer { status(200) }.config(type).copy(baseUrl = "http://nas:1/base/"))
            assertEquals(type == ServerType.QBITTORRENT || type == ServerType.ADGUARD, page == null)
            if (page != null) assertTrue(page, page.startsWith("http://nas:1/base/"))
        }
    }
}
