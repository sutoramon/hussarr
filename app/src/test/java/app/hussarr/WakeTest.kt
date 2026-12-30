package app.hussarr

import app.hussarr.background.StoppedDownloads
import app.hussarr.background.switchDownloads
import app.hussarr.data.ServerType
import app.hussarr.data.WakeDevice
import app.hussarr.net.UnraidClient
import app.hussarr.net.WakeOnLan
import app.hussarr.widget.WidgetRows
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeTest {
    @Test
    fun `addresses are understood in every usual form`() {
        listOf("aa:bb:cc:dd:ee:0f", "AA-BB-CC-DD-EE-0F", "aabb.ccdd.ee0f", " AABBCCDDEE0F ").forEach { assertEquals("AA:BB:CC:DD:EE:0F", WakeDevice.mac(it)) }
        listOf("", "aa:bb:cc:dd:ee", "gg:bb:cc:dd:ee:ff").forEach { assertNull(WakeDevice.mac(it)) }
        val list = listOf(WakeDevice("Tower", "AA:BB:CC:DD:EE:0F", "10.0.0.255"), WakeDevice("", "02:00:00:00:00:01"))
        assertEquals(list, WakeDevice.decode(WakeDevice.encode(list)))
        assertEquals(emptyList<WakeDevice>(), WakeDevice.decode(null))
    }

    @Test
    fun `the packet has the known form`() {
        val packet = WakeOnLan.packet("01:02:03:04:05:FF")
        assertEquals(102, packet.size)
        assertArrayEquals(ByteArray(6) { -1 }, packet.copyOf(6))
        (0 until 16).forEach { assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, -1), packet.copyOfRange(6 + it * 6, 12 + it * 6)) }
    }

    @Test
    fun `unraid tells its hardware address`() {
        val server = FakeServer { json("""{"data":{"info":{"primaryNetwork":null,"networkInterfaces":[{"name":"lo","macAddress":"00:00:00:00:00:00"},{"name":"eth0","macAddress":"aa:bb:cc:dd:ee:01","operstate":"up"}]}}}""") }
        assertEquals("AA:BB:CC:DD:EE:01", UnraidClient(server.config(ServerType.UNRAID)).mac())
    }

    @Test
    fun `only what the tile stopped is started again`() = runBlocking {
        val server = FakeServer { call ->
            if (call.path.endsWith("torrents/info")) {
                json("""[{"hash":"a","progress":0.5,"state":"downloading"},{"hash":"b","progress":0.5,"state":"stoppedDL"},{"hash":"c","progress":0.1,"state":"stalledDL"},{"hash":"d","progress":1,"state":"uploading"}]""")
            } else {
                json("Ok.")
            }
        }
        val servers = listOf(server.config(ServerType.QBITTORRENT))
        val stopped = switchDownloads(servers, StoppedDownloads())
        assertEquals(mapOf(1L to listOf("a", "c")), stopped.jobs)
        assertEquals("/api/v2/torrents/stop" to "hashes=a%7Cc", server.calls.last().path to server.calls.last().body)
        assertEquals(StoppedDownloads(), switchDownloads(servers, StoppedDownloads.fromJson(stopped.toJson())))
        assertEquals("/api/v2/torrents/start" to "hashes=a%7Cc", server.calls.last().path to server.calls.last().body)
    }

    @Test
    fun `widget lines survive being saved`() {
        val rows = WidgetRows(listOf(WidgetRows.Row("A", "1%"), WidgetRows.Row("B", "x", 7, bad = true, progress = 12)), "12:00")
        assertEquals(rows, WidgetRows.fromJson(rows.toJson()))
    }
}
