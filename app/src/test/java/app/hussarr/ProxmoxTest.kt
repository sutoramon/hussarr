package app.hussarr

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.GuestAction
import app.hussarr.net.ProxmoxClient
import app.hussarr.ui.settings.ServerForm
import app.hussarr.ui.settings.normalizeUrl
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxmoxTest {
    private val resources = """{"data":[
        {"type":"node","node":"pve2","status":"offline","id":"node/pve2"},
        {"type":"node","node":"pve1","status":"online","cpu":0.25,"maxcpu":8,"mem":4,"maxmem":8,"disk":1,"maxdisk":2,"uptime":90},
        {"type":"qemu","vmid":101,"name":"web","node":"pve1","status":"running","cpu":0.5,"mem":1,"maxmem":2,"uptime":60,"template":0,"lock":"backup"},
        {"type":"qemu","vmid":900,"name":"debian-template","node":"pve1","status":"stopped","template":1},
        {"type":"lxc","vmid":102,"name":"alpha","node":"pve1","status":"stopped"},
        {"type":"lxc","vmid":103,"node":"pve2","status":"unknown"},
        {"type":"storage","storage":"nfs","node":"pve1","shared":1,"disk":5,"maxdisk":10},
        {"type":"storage","storage":"nfs","node":"pve2","shared":1,"disk":5,"maxdisk":10},
        {"type":"storage","storage":"local","node":"pve1","shared":0,"disk":1,"maxdisk":2},
        {"type":"sdn","sdn":"localnetwork","node":"pve1","status":"ok"}]}"""

    @Test
    fun `cluster from one request`() {
        val server = FakeServer { json(resources) }
        val c = ProxmoxClient(server.config(ServerType.PROXMOX).copy(username = " user@pam!app ", password = " secret ")).cluster()
        val request = server.web.takeRequest()
        assertEquals("PVEAPIToken=user@pam!app=secret", request.getHeader("Authorization"))
        assertEquals("/api2/json/cluster/resources", request.path)
        assertEquals(listOf("pve1" to true, "pve2" to false), c.nodes.map { it.name to it.online })
        assertEquals(listOf("web" to true, "103" to null, "alpha" to false), c.guests.map { it.name to it.running })
        assertEquals("backup", c.guests.first().lock)
        assertEquals(listOf("local" to "pve1", "nfs" to ""), c.storages.map { it.name to it.node })
    }

    @Test
    fun `the secret can be pasted with its id`() {
        listOf("PVEAPIToken=u@pve!t=abc", "u@pve!t=abc").forEach {
            assertEquals("u@pve!t=abc", ProxmoxClient.token(ServerConfig(type = "PROXMOX", name = "", baseUrl = "", username = "other", password = it)))
        }
    }

    @Test
    fun `an order is followed to its outcome`() {
        val task = "UPID:pve1:0001:02:03:qmstart:101:user@pam!app:"
        var outcome = "OK"
        var looks = 0
        val server = FakeServer { call ->
            when {
                call.path.endsWith("resources") -> json(resources)
                call.method == "POST" -> json("""{"data":"$task"}""")
                looks++ == 0 -> json("""{"data":{"status":"running"}}""")
                else -> json("""{"data":{"status":"stopped","exitstatus":"$outcome"}}""")
            }
        }
        val client = ProxmoxClient(server.config(ServerType.PROXMOX))
        val (web, _, alpha) = client.cluster().guests
        client.run(web, GuestAction.SHUTDOWN)
        assertEquals(2, looks)
        assertEquals("/api2/json/nodes/pve1/qemu/101/status/shutdown", server.calls[1].path)
        assertEquals("/api2/json/nodes/pve1/tasks/$task/status", server.calls[2].path)
        outcome = "can't lock file"
        assertEquals("can't lock file", assertThrows(ApiException.Server::class.java) { client.run(alpha, GuestAction.START) }.detail)
        assertTrue(server.calls.any { it.path == "/api2/json/nodes/pve1/lxc/102/status/start" })
    }

    @Test
    fun `refusals`() {
        fun client(status: String) = ProxmoxClient(FakeServer { MockResponse().setStatus("HTTP/1.1 $status").setBody("{\"data\":null}") }.config(ServerType.PROXMOX))
        assertThrows(ApiException.Unauthorized::class.java) { client("401 no such user").version() }
        assertThrows(ApiException.Forbidden::class.java) { client("403 Permission check failed").version() }
        assertEquals("VM 101 not running", assertThrows(ApiException.Server::class.java) { client("500 VM 101 not running").version() }.detail)
        assertThrows(ApiException.Http::class.java) { client("502 Bad Gateway").version() }
    }

    @Test
    fun `address without a scheme`() {
        assertEquals("https://192.168.1.10:8006", normalizeUrl("192.168.1.10:8006", ServerType.PROXMOX))
        assertEquals("http://192.168.1.10:8006", normalizeUrl("http://192.168.1.10:8006", ServerType.PROXMOX))
    }

    @Test
    fun `headers for a gateway go with every request, but never replace those of the service`() {
        val server = FakeServer { json("""{"version":"4"}""") }
        val config = server.config(ServerType.SONARR).withHeaders(listOf("CF-Access-Client-Id" to "a:b=c ", "X-Api-Key" to "wrong", "Host" to "evil", "Bad name" to "x", "X-Ékezet" to "x", "X-Empty" to ""))
        ArrClient(config).version()
        val request = server.web.takeRequest()
        assertEquals("a:b=c", request.getHeader("CF-Access-Client-Id"))
        assertEquals(listOf("key"), request.headers.values("X-Api-Key"))
        assertFalse(request.getHeader("Host") == "evil")
        assertEquals(2, config.extraHeaders.size)
    }

    @Test
    fun `headers while they are being typed`() {
        val draft = ServerConfig(type = "SONARR", name = "", baseUrl = "nas:1")
        fun valid(vararg rows: Pair<String, String>) = ServerForm(draft.withHeaders(rows.toList())).valid
        assertEquals(listOf("" to ""), draft.withHeaders(listOf("" to "")).headerRows)
        assertEquals(listOf("A" to "b: c", "" to "d "), draft.withHeaders(listOf("A" to "b: c", "" to "d ")).headerRows)
        assertTrue(valid("" to "") && valid("X-A" to "b") && valid())
        assertFalse(valid("X-A" to "") || valid("" to "b") || valid("Host" to "b") || valid("X-A" to "é"))
    }
}
