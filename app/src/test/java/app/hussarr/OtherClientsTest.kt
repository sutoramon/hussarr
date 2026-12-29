package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.ContainerAction
import app.hussarr.net.Http
import app.hussarr.net.JackettClient
import app.hussarr.net.UnraidClient
import app.hussarr.net.probe
import app.hussarr.ui.settings.normalizeUrl
import kotlinx.coroutines.runBlocking
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherClientsTest {
    private fun https(certificate: HeldCertificate) = FakeServer { json("""{"version":"4.0"}""") }.apply {
        web.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
    }

    @Test
    fun `self-signed certificates need approval and then only that one is accepted`() = runBlocking {
        val held = HeldCertificate.Builder().commonName("nas.local").build()
        val server = https(held)
        val config = server.config(ServerType.SONARR)

        assertTrue(probe(config).exceptionOrNull() is ApiException.UntrustedCertificate)
        val seen = Http.fetchCertificate(config.baseUrl)
        assertNotNull(seen)
        assertTrue("no request may be sent before approval", server.calls.isEmpty())

        assertTrue(probe(config.copy(certFingerprint = seen!!.fingerprint)).isSuccess)

        val other = https(HeldCertificate.Builder().commonName("nas.local").build()).config(ServerType.SONARR)
        val swapped = probe(other.copy(certFingerprint = seen.fingerprint))
        assertTrue(swapped.exceptionOrNull() is ApiException.UntrustedCertificate)
    }

    @Test
    fun `jackett prefers magnets, sorts by seeders and reports failures`() {
        val server = FakeServer {
            json("""{"Results":[{"Title":"a","Seeders":1,"Link":"http://x/a"},{"Title":"b","Seeders":9,"Link":"http://x/b","MagnetUri":"magnet:?xt=1"}]}""")
        }
        val results = JackettClient(server.config(ServerType.JACKETT)).search("é & b")
        assertEquals(listOf("b", "a"), results.map { it.title })
        assertEquals("magnet:?xt=1", results[0].link)
        assertEquals("é & b", server.calls.single().query["Query"])

        val broken = FakeServer { status(401) }
        assertThrows(ApiException.Unauthorized::class.java) { JackettClient(broken.config(ServerType.JACKETT)).search("a") }
    }

    @Test
    fun `unraid storage and errors`() {
        val ok = FakeServer { json("""{"data":{"array":{"state":"STARTED","capacity":{"kilobytes":{"used":"500","total":"1000"}}}}}""") }
        val storage = UnraidClient(ok.config(ServerType.UNRAID)).storage()
        assertEquals(0.5f, storage.usedFraction)
        val bad = FakeServer { json("""{"errors":[{"message":"Forbidden"}]}""") }
        assertThrows(ApiException.Forbidden::class.java) { UnraidClient(bad.config(ServerType.UNRAID)).storage() }
    }

    @Test
    fun `addresses get a scheme`() {
        assertEquals("http://192.168.1.5:8989", normalizeUrl(" 192.168.1.5:8989/ "))
        assertEquals("https://nas/sonarr", normalizeUrl("https://nas/sonarr"))
    }

    @Test
    fun `unraid drops fields that an older server does not know`() {
        val server = FakeServer { call ->
            val unknown = listOf("temperature", "network", "available").filter { it in call.body }
            if (unknown.isNotEmpty()) {
                val errors = unknown.joinToString(",") { """{"message":"Cannot query field \"$it\" on type \"Metrics\"."}""" }
                status(400).setBody("""{"errors":[$errors]}""")
            } else {
                json("""{"data":{"metrics":{"cpu":{"percentTotal":12.5},"memory":{"total":"1000","percentTotal":40}}}}""")
            }
        }
        val load = UnraidClient(server.config(ServerType.UNRAID)).load()
        assertEquals(12.5f, load.cpuPercent)
        assertEquals(null, load.hottestCelsius)
        assertEquals(null, load.network)
        assertEquals(2, server.calls.size)
        assertEquals("{ a { b  } }", UnraidClient.withoutField("{ a { b c { d { e } } } }", "c"))
        assertEquals("", UnraidClient.withoutField("{ a { b { c } } }", "c").filter { it.isLetter() })
    }

    @Test
    fun `unraid does not take fans and voltages for temperatures`() {
        fun sensor(id: String, name: String, value: Double, type: String = "CUSTOM", unit: String = "CELSIUS") =
            """{"id":"abc:$id","name":"$name","type":"$type","current":{"value":$value,"unit":"$unit"}}"""
        fun load(vararg sensors: String) = UnraidClient(
            FakeServer { json("""{"data":{"metrics":{"temperature":{"sensors":[${sensors.joinToString(",")}]}}}}""") }.config(ServerType.UNRAID),
        ).load().run { hottestName to hottestCelsius }

        val fan = sensor("nct6776-isa-0290:Array Fan:fan2_input", "nct6776-isa-0290 Array Fan", 824.0)
        val slowFan = sensor("nct6776-isa-0290:Fan:fan1_input", "nct6776-isa-0290 Fan", 90.0)
        val volts = sensor("nct6776-isa-0290:Vcore:in0_input", "nct6776-isa-0290 Vcore", 1.1, "CPU_CORE")
        val open = sensor("nct6776-isa-0290:AUXTIN:temp3_input", "nct6776-isa-0290 AUXTIN", 127.0)
        val disk = sensor("disk:x", "WDC", 41.0, "DISK")
        val core = sensor("coretemp-isa-0000:Core 0:temp2_input", "coretemp-isa-0000 Core 0", 39.0, "CPU_CORE")
        val cpu = sensor("coretemp-isa-0000:Package id 0:temp1_input", "Package id 0", 38.0, "CPU_PACKAGE")
        assertEquals("Package id 0" to 38f, load(fan, slowFan, volts, open, disk, core, cpu))
        assertEquals("coretemp-isa-0000 Core 0" to 39f, load(fan, disk, core))
        assertEquals("WDC" to 41f, load(fan, slowFan, volts, open, disk))
        assertEquals("" to null, load(fan, volts))
        assertEquals(40f, load(sensor("ipmi:cpu", "CPU Temp", 104.0, unit = "FAHRENHEIT")).second!!, 0.01f)
    }

    @Test
    fun `unraid restarts containers on servers without a restart command`() {
        val server = FakeServer { call ->
            if ("restart(" in call.body) {
                status(400).setBody("""{"errors":[{"message":"Cannot query field \"restart\" on type \"DockerMutations\"."}]}""")
            } else {
                json("""{"data":{"docker":{"stop":{"id":"x"}}}}""")
            }
        }
        UnraidClient(server.config(ServerType.UNRAID)).run(ContainerAction.RESTART, "x")
        assertEquals(listOf("restart(", "stop(", "start("), server.calls.map { c -> listOf("restart(", "stop(", "start(").first { it in c.body } })
    }

    @Test
    fun `unraid array, partial answers and missing permission`() {
        val server = FakeServer {
            json(
                """{"errors":[{"message":"boot failed"}],"data":{"array":{"state":"STARTED","capacity":{"kilobytes":{"used":"1","total":"4"}},
                "parities":[{"name":"parity","type":"PARITY","status":"DISK_OK","temp":null,"isSpinning":false,"size":"8","numErrors":0}],
                "disks":[{"name":"disk1","type":"DATA","status":"DISK_OK","temp":41,"size":"8","fsSize":"8","fsUsed":"6","numErrors":"2"},{"name":"disk2","type":"DATA","status":"DISK_NP"}],
                "parityCheckStatus":{"status":"RUNNING","progress":37,"speed":"150"}}}}""",
            )
        }
        val array = UnraidClient(server.config(ServerType.UNRAID)).array()
        assertEquals(listOf("parity", "disk1"), array.disks.map { it.name })
        assertEquals(null, array.disks[0].celsius)
        assertEquals(0.75f, array.disks[1].usedFraction)
        assertEquals(false, array.disks[1].healthy)
        assertEquals("150 MB/s", array.parity?.speed)

        val denied = FakeServer { json("""{"errors":[{"message":"Forbidden resource"}],"data":null}""") }
        assertThrows(ApiException.Forbidden::class.java) { UnraidClient(denied.config(ServerType.UNRAID)).containers() }
    }
}
