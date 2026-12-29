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
