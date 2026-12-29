package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.Snapshot
import app.hussarr.net.apiCall
import app.hussarr.net.diagnose
import app.hussarr.ui.dashboard.isPassing
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory

class ConnectionTest {
    @get:Rule
    val temp = TemporaryFolder()

    @After
    fun clean() {
        Snapshot.folder = null
        PhoneNetwork.update { PhoneNetwork.State() }
    }

    @Test
    fun `answers are kept for one server and shown again without it`() = runBlocking {
        Snapshot.folder = temp.root
        var up = true
        val server = FakeServer { if (up) json("""{"version":"4.0"}""") else status(500) }
        val client = ArrClient(server.config(ServerType.SONARR))
        client.version()
        assertNull("nothing is kept unless it is asked for", Snapshot.time(1))
        Snapshot.record(1) { client.version() }
        up = false
        assertEquals("4.0", Snapshot.replay(1) { client.version() })
        assertEquals("a replay asks nobody", 2, server.calls.size)
        assertTrue(apiCall { Snapshot.replay(2) { client.version() } }.exceptionOrNull() is ApiException.Unreachable)
        assertTrue("later calls are real again", apiCall { client.version() }.isFailure)
        apiCall { Snapshot.record(1) { client.version() } }
        assertEquals("an error replaces nothing", "4.0", Snapshot.replay(1) { client.version() })
        assertNotNull(Snapshot.time(1))
        Snapshot.forgetAllBut(setOf(2))
        assertNull(Snapshot.time(1))
    }

    @Test
    fun `home addresses are told from others`() {
        listOf("192.168.1.10", "10.0.0.2", "172.16.0.1", "172.31.9.9").forEach { assertTrue(it, PhoneNetwork.isHomeAddress(it)) }
        listOf("8.8.8.8", "172.32.0.1", "100.100.1.1", "nas.local", "192.168.1", "192.168.1.300").forEach { assertFalse(it, PhoneNetwork.isHomeAddress(it)) }
    }

    /** Leads every connection to one local port, like the way over Wi-Fi leads to the server at home. */
    private class Detour(private val toHost: String, private val toPort: Int) : SocketFactory() {
        var used = 0
        override fun createSocket(): Socket = object : Socket() {
            override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) {
                used++
                super.connect(java.net.InetSocketAddress(toHost, toPort), timeout)
            }
        }
        override fun createSocket(host: String?, port: Int) = createSocket()
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int) = createSocket()
        override fun createSocket(host: InetAddress?, port: Int) = createSocket()
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int) = createSocket()
    }

    @Test
    fun `a home address is also tried over wifi`() = runBlocking {
        val server = FakeServer { json("""{"version":"4.0"}""") }
        val way = Detour(server.web.hostName, server.web.port)
        // An address for examples, which leads nowhere; 10.255.255.1 is a home address nobody has.
        val config = server.config(ServerType.SONARR).copy(baseUrl = "http://10.255.255.1:9")
        PhoneNetwork.update { it.copy(wifi = PhoneNetwork.Wifi(way, default = true)) }
        assertTrue(apiCall { ArrClient(config).version() }.exceptionOrNull().isPassing)
        assertEquals(0, way.used)
        PhoneNetwork.update { it.copy(wifi = PhoneNetwork.Wifi(way, default = false)) }
        assertEquals("4.0", ArrClient(config).version())
        assertTrue(way.used > 0)
    }

    @Test
    fun `a diagnosis tells how far it gets`() = runBlocking {
        val good = FakeServer { json("""{"version":"4.0"}""") }.config(ServerType.SONARR)
        val locked = FakeServer { status(401) }.config(ServerType.SONARR)
        val (first, second) = diagnose(good.copy(altUrl = locked.baseUrl))
        assertTrue(first.connect != null && first.result.isSuccess && !first.detour)
        assertTrue(second.connect != null && second.result.exceptionOrNull() is ApiException.Unauthorized)
        val nowhere = diagnose(good.copy(baseUrl = "http://nowhere.invalid")).single()
        assertNull(nowhere.ip)
        assertTrue(nowhere.result.isFailure)
    }
}
