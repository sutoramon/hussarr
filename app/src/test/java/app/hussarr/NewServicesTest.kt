package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.net.AdGuardClient
import app.hussarr.net.AlbumChoice
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.HaEntity
import app.hussarr.net.HomeAssistantClient
import app.hussarr.net.KumaClient
import app.hussarr.net.MonitorState
import app.hussarr.net.MusicClient
import app.hussarr.net.PiholeClient
import app.hussarr.ui.everywhere.matches
import app.hussarr.ui.smarthome.HaGroup
import app.hussarr.ui.smarthome.pick
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lidarr, Home Assistant, Uptime Kuma, AdGuard Home and Pi-hole. */
class NewServicesTest {
    @Test
    fun `artists are read and added`() {
        val artist = """{"id":3,"artistName":"The Band","sortName":"band","monitored":true,"genres":["Rock"],
            "images":[{"coverType":"poster","url":"/x.jpg","remoteUrl":"https://img/x.jpg"}],"statistics":{"albumCount":2,"trackFileCount":10,"trackCount":12,"sizeOnDisk":99}}"""
        val server = FakeServer { c ->
            when {
                c.path.endsWith("/lookup") -> json("""[{"artistName":"New","foreignArtistId":"mb","id":0},$artist]""")
                c.path == "/api/v1/album" -> json("""[{"id":1,"title":"Old","releaseDate":"1999-01-01T00:00:00Z"},{"id":2,"title":"Newer","albumType":"EP","releaseDate":"2020-05-01T00:00:00Z","statistics":{"trackFileCount":1,"totalTrackCount":5}},{"id":3,"title":"Undated"}]""")
                c.method == "GET" -> json("[$artist]")
                else -> json("""{"id":9}""")
            }
        }
        val client = MusicClient(server.config(ServerType.LIDARR))
        val found = client.artists().single()
        assertTrue(found.missing && found.poster == "https://img/x.jpg")
        assertEquals(listOf("Newer", "Old", "Undated"), client.albums(3).map { it.title })
        val (new, known) = client.lookup("x")
        assertNull(new.libraryId)
        assertEquals(3L, known.libraryId)
        assertEquals(9L, client.add(new, 1, 2, "/music", AlbumChoice.LATEST, true))
        val body = JSONObject(server.calls.last().body)
        assertEquals("mb", body.getString("foreignArtistId"))
        assertEquals("latest", body.getJSONObject("addOptions").getString("monitor"))
        client.setAlbumMonitored(2, false)
        assertEquals("PUT" to "/api/v1/album/monitor", server.calls.last().method to server.calls.last().path)
    }

    @Test
    fun `lidarr has its own queue address`() {
        val server = FakeServer { json("""{"records":[{"id":1,"title":"rel","artist":{"artistName":"A"},"album":{"title":"B"},"status":"downloading","size":10,"sizeleft":5}]}""") }
        val entry = ArrClient(server.config(ServerType.LIDARR)).queue().single()
        assertEquals("A B", entry.media)
        assertEquals("/api/v1/queue", server.calls.last().path)
        assertEquals("true", server.calls.last().query["includeAlbum"])
    }

    private val states = """[
        {"entity_id":"light.kitchen","state":"on","attributes":{"friendly_name":"Kitchen lamp","brightness":128,"supported_color_modes":["brightness"]}},
        {"entity_id":"light.hidden","state":"on","attributes":{}},
        {"entity_id":"climate.hall","state":"heat","attributes":{"temperature":21,"current_temperature":19.5}},
        {"entity_id":"lock.door","state":"locked","attributes":{"friendly_name":"Door"}},
        {"entity_id":"sun.sun","state":"below_horizon","attributes":{}},
        {"entity_id":"scene.movie","state":"unknown","attributes":{"friendly_name":"Movie"}}]"""

    private fun home(admin: Boolean) = FakeServer { c ->
        when {
            c.path == "/api/template" -> if (admin) json("""{"areas":[{"name":"Kitchen","entities":["light.kitchen"]}],"hidden":["light.hidden"]}""") else status(401)
            c.path == "/api/states" -> json(states)
            else -> json("[]")
        }
    }

    @Test
    fun `devices know their rooms if the token may`() {
        val all = HomeAssistantClient(home(true).config(ServerType.HOME_ASSISTANT)).entities()
        assertEquals(listOf("light.kitchen", "climate.hall", "lock.door", "scene.movie"), all.map { it.id })
        val lamp = all.first()
        assertEquals(listOf("Kitchen", 50, true), listOf(lamp.area, lamp.brightness, lamp.dimmable))
        assertEquals(listOf("light.kitchen", "light.hidden"), HomeAssistantClient(home(false).config(ServerType.HOME_ASSISTANT)).entities().filter { it.domain == "light" }.map { it.id })

        val groups = pick(all, HaGroup.ALL, "", emptyList())
        assertEquals(listOf("Kitchen", ""), groups.map { it.first })
        assertEquals("light.kitchen", pick(all, HaGroup.SENSORS, "KITCHEN lam", emptyList()).single().second.single().id)
        assertEquals(listOf("lock.door", "light.kitchen"), pick(all, HaGroup.FAVORITES, "", listOf("lock.door", "gone", "light.kitchen")).single().second.map { it.id })
    }

    @Test
    fun `services are called as each device needs`() {
        val server = home(true)
        val client = HomeAssistantClient(server.config(ServerType.HOME_ASSISTANT))
        fun entity(id: String, state: String = "off") = HaEntity(id, id, state)
        client.setOn(entity("light.a"), true)
        client.setOn(entity("cover.a"), false)
        client.setOn(entity("lock.a"), true)
        client.stop(entity("cover.a"))
        client.press(entity("scene.a"))
        client.press(entity("button.a"))
        client.setBrightness(entity("light.a"), 40)
        client.setTarget(entity("climate.a"), 21.5)
        val calls = server.calls
        assertEquals(
            listOf("light/turn_on", "cover/close_cover", "lock/unlock", "cover/stop_cover", "scene/turn_on", "button/press", "light/turn_on", "climate/set_temperature"),
            calls.map { it.path.removePrefix("/api/services/") },
        )
        assertEquals(40, JSONObject(calls[6].body).getInt("brightness_pct"))
        assertEquals("climate.a", JSONObject(calls[7].body).getString("entity_id"))
        assertTrue(entity("lock.a").isEntrance && !entity("light.a").isEntrance)
    }

    @Test
    fun `monitors are read from the metrics`() {
        val text = """
            # HELP monitor_status Monitor Status
            # TYPE monitor_status gauge
            monitor_status{monitor_id="2",monitor_name="My \\"site\\", a}b",monitor_type="http",monitor_url="https://x.org/?a={1}",monitor_hostname="null",monitor_port="null"} 1
            monitor_status{monitor_id="1",monitor_name="Router",monitor_type="ping",monitor_url="https://",monitor_hostname="10.0.0.1",monitor_port="null"} 0
            monitor_response_time{monitor_id="2",monitor_name="x"} 42.4
            monitor_response_time{monitor_id="1",monitor_name="Router"} -1
            monitor_uptime_ratio{monitor_id="2",window="1d"} 0.995
            monitor_uptime_ratio{monitor_id="2",window="30d"} 0.5
            process_cpu_user_seconds_total 3.2
        """.trimIndent().replace("\\\\", "\\")
        val server = FakeServer { json(text) }
        val (router, site) = KumaClient(server.config(ServerType.UPTIME_KUMA)).monitors()
        assertEquals(listOf(MonitorState.DOWN, "10.0.0.1", null), listOf(router.state, router.target, router.responseMillis))
        assertEquals("My \"site\", a}b", site.name)
        assertEquals(listOf(42, 0.995f, "https://x.org/?a={1}"), listOf(site.responseMillis, site.uptime, site.target))
        assertThrows(ApiException.BadResponse::class.java) { KumaClient(FakeServer { json("<html>") }.config(ServerType.UPTIME_KUMA)).monitors() }
    }

    @Test
    fun `adguard is paused for a while`() {
        val server = FakeServer { c ->
            when (c.path) {
                "/control/status" -> json("""{"version":"v0.107.71","protection_enabled":false,"protection_disabled_duration":90000}""")
                "/control/stats" -> json("""{"num_dns_queries":200,"num_blocked_filtering":40,"num_replaced_safebrowsing":10,"top_blocked_domains":[{"ads.example":30}]}""")
                else -> json("OK")
            }
        }
        val client = AdGuardClient(server.config(ServerType.ADGUARD))
        val status = client.status()
        assertEquals(listOf(false, 90L, 0.25f), listOf(status.enabled, status.resumesIn, status.share))
        assertEquals(listOf("ads.example" to 30), status.topBlocked)
        assertEquals("0.107.71", client.version())
        client.setEnabled(false, 300)
        assertEquals(300_000, JSONObject(server.calls.last().body).getInt("duration"))
    }

    @Test
    fun `pi-hole keeps one session and renews it`() {
        var valid = "s1"
        var logins = 0
        val server = FakeServer { c ->
            when {
                c.path == "/api/auth" && "key" !in c.body -> status(401).setBody("""{"session":{"valid":false}}""")
                c.path == "/api/auth" -> json("""{"session":{"valid":true,"sid":"$valid"}}""").also { logins++ }
                c.path == "/api/dns/blocking" -> json("""{"blocking":"disabled","timer":59.4}""")
                c.path == "/api/stats/summary" -> json("""{"queries":{"total":1000,"blocked":123}}""")
                c.path == "/api/stats/top_domains" -> json("""{"domains":[{"domain":"ads.example","count":5}]}""")
                else -> status(404)
            }
        }
        val config = server.config(ServerType.PIHOLE)
        val status = PiholeClient(config).status()
        assertEquals(listOf(false, 59L, 123), listOf(status.enabled, status.resumesIn, status.blocked))
        assertEquals("ads.example" to 5, status.topBlocked.single())
        assertEquals(1, logins)
        PiholeClient(config).setEnabled(true)
        assertTrue(JSONObject(server.calls.last().body).isNull("timer"))
        val refused = FakeServer { if (it.path == "/api/auth") json("""{"session":{"valid":true,"sid":"x"}}""").also { logins++ } else status(401) }
        assertThrows(ApiException.Unauthorized::class.java) { PiholeClient(refused.config(ServerType.PIHOLE)).status() }
        assertThrows(ApiException.Unauthorized::class.java) { PiholeClient(config.copy(apiKey = "wrong")).status() }
    }

    @Test
    fun `words are found without their accents`() {
        assertTrue(matches("Északi fény", listOf("eszaki")))
        assertTrue(matches("The Pier", listOf("pier", "the")))
        assertFalse(matches("The Pier", listOf("pier", "x")))
    }

    /** Android's own regular expressions refuse a closing brace that Java takes, and the app crashes. */
    @Test
    fun `patterns are valid on android`() {
        val sources = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        assertTrue(sources.size > 50)
        val pattern = Regex("""Regex\((\"{3}.*?\"{3}|"(?:[^"\\]|\\.)*")""")
        sources.forEach { file ->
            pattern.findAll(file.readText()).forEach { match ->
                val bare = match.groupValues[1].replace("\\\\", "\\").replace(Regex("""\$\{.*?\}"""), "").replace(Regex("""\\[{}]"""), "").replace(Regex("""\{\d+(,\d*)?\}"""), "").replace(Regex("""\[[^\]]*\]"""), "")
                assertFalse("${file.name}: ${match.value}", '}' in bare)
            }
        }
    }
}
