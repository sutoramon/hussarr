package app.hussarr

import app.hussarr.data.Backup
import app.hussarr.data.CardColor
import app.hussarr.data.CardIcon
import app.hussarr.data.CardKind
import app.hussarr.data.CardPage
import app.hussarr.data.CardPages
import app.hussarr.data.CardSize
import app.hussarr.data.HomeCard
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.demo.DemoServer
import app.hussarr.net.ApiException
import app.hussarr.net.HaEntity
import app.hussarr.net.HaPoint
import app.hussarr.net.HaSocket
import app.hussarr.net.HomeAssistantClient
import app.hussarr.ui.smarthome.CardData
import app.hussarr.ui.smarthome.bestThermometer
import app.hussarr.ui.smarthome.deviceCount
import app.hussarr.ui.smarthome.roomTemperature
import app.hussarr.ui.smarthome.HaGroup
import app.hussarr.ui.smarthome.devices
import app.hussarr.ui.smarthome.fitted
import app.hussarr.ui.smarthome.parse
import app.hussarr.ui.smarthome.pick
import app.hussarr.ui.smarthome.rows
import app.hussarr.ui.smarthome.shortened
import app.hussarr.ui.smarthome.suggest
import app.hussarr.ui.smarthome.withKind
import app.hussarr.widget.WidgetTile
import app.hussarr.widget.WidgetTile.Tap
import app.hussarr.widget.fitting
import app.hussarr.widget.tile
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cards, devices and the live connection of the smart home. */
class SmartHomeTest {
    private val a = HomeCard("a", CardKind.GAUGE, listOf("sensor.x"), title = "Víz", icon = CardIcon.WATER, color = CardColor.BLUE, size = CardSize.WIDE, min = -5.0, max = 50.5, low = 1.5, onHome = true)
    private val b = HomeCard("b", CardKind.ROOM, room = "Konyha")
    private val c = HomeCard("c", CardKind.CHART, listOf("sensor.y"), hours = 168)
    private val pages = CardPages(listOf(CardPage("One", listOf(a, b, c)), CardPage("Two")))

    @Test
    fun `cards survive being written down`() {
        assertEquals(pages, CardPages.decode(pages.encode()))
        assertEquals(CardPages(), CardPages.decode(null))
        assertEquals(CardPages(), CardPages.decode("nonsense"))
        // What only a later version knows costs one card, or its look, but not the page.
        val later = pages.encode().replace("\"ROOM\"", "\"HOLOGRAM\"").replace("\"WATER\"", "\"UNICORN\"")
        assertEquals(listOf(a.copy(icon = CardIcon.AUTO), c), CardPages.decode(later).pages[0].cards)
    }

    @Test
    fun `cards are moved around`() {
        fun CardPages.ids() = pages.map { p -> p.cards.joinToString("") { it.id } }
        assertEquals(listOf("bac", ""), pages.move("a", 1).ids())
        assertEquals(listOf("abc", ""), pages.move("a", -1).ids())
        assertEquals(listOf("ac", "b"), pages.send("b", 1).ids())
        assertEquals(listOf("ab", ""), pages.remove("c").ids())
        assertEquals(listOf("", "abc"), pages.movePage(0, 1).ids())
        assertEquals("New", pages.put(0, b.copy(title = "New")).pages[0].cards[1].title)
        assertEquals(listOf("abc", "d"), pages.put(1, a.copy(id = "d")).ids())
    }

    @Test
    fun `cards fill rows`() {
        val small = b
        assertEquals(listOf(1, 1, 2, 1), rows(listOf(small, a, small, small, c.copy(size = CardSize.LARGE)), 2).map { it.size })
        assertEquals(listOf(2, 2, 1), rows(listOf(small, small, a, small, small), 3).map { it.size })
    }

    @Test
    fun `cards are part of the backup`() {
        val server = ServerConfig(7, "HOME_ASSISTANT", "", "http://ha:8123", "t")
        val file = Backup.write(listOf(server), "long enough", mapOf(7L to pages))
        assertFalse(file.contains("Konyha"))
        assertEquals(pages, Backup.read(file, "long enough").single().cards)
    }

    @Test
    fun `another kind keeps what fits`() {
        val battery = HaEntity("sensor.b", "Battery", "80", "%", "battery")
        val power = HaEntity("sensor.p", "Power", "430", "W", "power")
        val lamp = HaEntity("light.l", "Lamp", "on")
        val data = CardData(listOf(battery, power, lamp))
        val value = HomeCard(kind = CardKind.VALUE, entities = listOf("sensor.b"))
        assertEquals(listOf(0.0, 100.0, 20.0), value.withKind(CardKind.GAUGE, data).run { listOf(min, max, low) })
        assertEquals(1000.0, HomeCard(kind = CardKind.GAUGE, entities = listOf("sensor.p")).fitted(data).max, 0.0)
        assertEquals(CardSize.WIDE, value.withKind(CardKind.CHART, data).size)
        assertTrue(value.withKind(CardKind.BUTTON, data).entities.isEmpty())
        assertFalse(value.withKind(CardKind.ROOM, data).complete)
        assertEquals(21.5, parse(" 21,5 ")!!, 0.0)
        assertNull(parse("warm"))
        assertTrue(a.isOff(1.0) && !a.isOff(30.0))
    }

    @Test
    fun `a widget never opens the house`() {
        fun tile(card: HomeCard, vararg e: HaEntity) = card.tile(e.associateBy { it.id }, emptyList()) { text, values -> "$text ${values.joinToString()}" }
        fun button(e: HaEntity) = tile(HomeCard(entities = listOf(e.id)), e)
        assertEquals(Tap.OPEN, button(HaEntity("lock.a", "Door", "locked")).tap)
        assertEquals(Tap.OPEN, button(HaEntity("lock.a", "Door", "unknown")).tap)
        assertEquals(Tap.OFF, button(HaEntity("lock.a", "Door", "unlocked")).tap)
        assertEquals(Tap.OPEN, button(HaEntity("cover.g", "Gate", "closed", deviceClass = "gate")).tap)
        assertEquals(Tap.ON, button(HaEntity("cover.s", "Shutter", "closed", deviceClass = "shutter")).tap)
        assertEquals(Tap.ON, button(HaEntity("light.a", "Lamp", "off")).tap)
        assertEquals(Tap.PRESS, button(HaEntity("scene.a", "Evening", "unknown")).tap)
        assertEquals(Tap.OPEN, button(HaEntity("light.a", "Lamp", "unavailable")).tap)
        assertEquals(Tap.OPEN, tile(HomeCard(entities = listOf("light.gone"))).tap)
        // Only those that are on are turned off, and a gate that got into a group is left alone.
        val group = tile(
            HomeCard(kind = CardKind.GROUP, entities = listOf("light.a", "light.b", "cover.g")),
            HaEntity("light.a", "", "on"), HaEntity("light.b", "", "off"), HaEntity("cover.g", "", "open", deviceClass = "gate"),
        )
        assertEquals(Tap.OFF to listOf("light.a"), group.tap to group.entities)
        assertEquals(group, WidgetTile.fromJson(JSONObject(group.toJson().toString())))
    }

    @Test
    fun `a widget shows what has room`() {
        assertEquals(2 to 3, fitting(0, 0))
        assertEquals(2 to 2, fitting(320, 190))
        assertEquals(1 to 1, fitting(100, 60))
    }

    @Test
    fun `the inside of a device is not the temperature of a room`() {
        fun t(id: String, value: String, device: String = "", ofRoom: Boolean = false) = HaEntity("sensor.$id", id, value, "°C", "temperature", area = "R", device = device, ofRoom = ofRoom)
        fun sibling(kind: String, device: String) = HaEntity("sensor.$device$kind", kind, "50", "%", kind, area = "R", device = device)
        val hot = listOf(t("plug", "44", "p"), sibling("power", "p"))
        val real = listOf(t("room", "23.4", "s"), sibling("humidity", "s"))
        assertEquals(23.4, roomTemperature(hot + real)!!, 0.0)
        // Also when nothing else tells that a device is hot.
        assertEquals(23.4, roomTemperature(listOf(t("chip", "44", "c")) + real)!!, 0.0)
        assertEquals(22.0, roomTemperature(hot + real + t("own", "22", "o", ofRoom = true))!!, 0.0)
        assertEquals(44.0, roomTemperature(hot + real, "sensor.plug")!!, 0.0)
        // A sensor that is gone or silent leaves the choice to the app.
        assertEquals(23.4, roomTemperature(hot + real, "sensor.gone")!!, 0.0)
        assertNull(roomTemperature(hot))
        assertEquals(21.0, roomTemperature(hot + HaEntity("climate.a", "", "heat", current = 21.0))!!, 0.0)
        assertEquals(20.0, roomTemperature(listOf(t("a", "19"), t("b", "21")))!!, 0.0)
        assertEquals("sensor.room", bestThermometer(hot + real)?.id)
        assertNull(bestThermometer(hot))
        assertEquals(2, deviceCount(hot + real))
        assertEquals(CardKind.ROOM, HomeCard(kind = CardKind.VALUE, entities = listOf("sensor.plug")).withKind(CardKind.ROOM, CardData(hot)).also { assertTrue(it.entities.isEmpty()) }.kind)
    }

    @Test
    fun `the past is thinned out`() {
        val points = listOf(HaPoint(0, 1.0), HaPoint(10, 3.0), HaPoint(50, null), HaPoint(80, 7.0))
        val thin = HomeAssistantClient.thin(points, 0, 100, parts = 10)
        assertEquals(listOf(1.0, 3.0, 3.0, 3.0, 3.0, null, null, null, 7.0, 7.0), thin.map { it.value })
        assertTrue(HomeAssistantClient.thin(emptyList(), 0, 100).isEmpty())
        // Nothing is made up for the time before the first value.
        assertEquals(5, HomeAssistantClient.thin(listOf(HaPoint(50, 2.0)), 0, 100, parts = 10).size)
    }

    @Test
    fun `history is asked for one entity`() {
        val server = FakeServer { json("""[[{"entity_id":"sensor.t","state":"20.5","last_changed":"${java.time.Instant.now().minusSeconds(7200)}"},{"state":"unavailable","last_changed":"${java.time.Instant.now().minusSeconds(60)}"}]]""") }
        val points = HomeAssistantClient(server.config(ServerType.HOME_ASSISTANT)).history("sensor.t", 24)
        assertEquals(20.5, points.first().value!!, 0.0)
        val call = server.calls.single()
        assertTrue(call.path.startsWith("/api/history/period/2"))
        assertEquals("sensor.t", call.query["filter_entity_id"])
        assertTrue("no_attributes" in call.query && "end_time" in call.query)
    }

    /** A Home Assistant that knows one device with three entities. */
    private fun socket(token: String = "key", success: Boolean = true) = FakeServer { call ->
        when (call.path) {
            "/api/states" -> json(
                """[{"entity_id":"sensor.t","state":"23.7","attributes":{"friendly_name":"Hall sensor Temperature","unit_of_measurement":"°C","device_class":"temperature"}},
                {"entity_id":"light.h","state":"off","attributes":{"friendly_name":"Hall sensor"}},
                {"entity_id":"sensor.info","state":"x","attributes":{"friendly_name":"Hall sensor Info"}},
                {"entity_id":"sensor.gone","state":"1","attributes":{}},{"entity_id":"switch.led","state":"on","attributes":{}}]""",
            )
            "/api/template" -> status(401)
            "/api/websocket" -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = run { webSocket.send("""{"type":"auth_required"}"""); Unit }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val o = JSONObject(text)
                    val id = o.optInt("id")
                    fun answer(result: String) = webSocket.send("""{"id":$id,"type":"result","success":$success,"result":$result}""")
                    when (o.getString("type")) {
                        "auth" -> webSocket.send(if (o.getString("access_token") == token) """{"type":"auth_ok"}""" else """{"type":"auth_invalid"}""")
                        "config/entity_registry/list_for_display" -> answer(
                            """{"entity_categories":{"0":"config"},"entities":[{"ei":"sensor.t","di":"d1","en":"Temperature"},{"ei":"light.h","di":"d1"},
                            {"ei":"sensor.info","di":"d1","en":"Info"},{"ei":"sensor.gone","di":"d1","hb":true},{"ei":"switch.led","di":"d1","ec":0,"en":"LED","ai":"attic"}]}""",
                        )
                        "config/device_registry/list" -> answer("""[{"id":"d1","area_id":"hall","name":"XY-1","name_by_user":"Hall sensor"}]""")
                        "config/area_registry/list" -> answer("""[{"area_id":"hall","name":"Hall","temperature_entity_id":"sensor.t","humidity_entity_id":null},{"area_id":"attic","name":"Attic"}]""")
                        "subscribe_events" -> {
                            assertEquals("state_changed", o.getString("event_type"))
                            answer("null")
                            webSocket.send("""{"id":$id,"type":"event","event":{"data":{"entity_id":"light.h","new_state":{"entity_id":"light.h","state":"on","attributes":{"friendly_name":"Hall sensor"}}}}}""")
                            webSocket.send("""{"id":$id,"type":"event","event":{"data":{"entity_id":"light.x","new_state":null}}}""")
                            webSocket.close(1000, "restart")
                        }
                    }
                }
            })
            else -> status(404)
        }
    }

    @Test
    fun `rooms and devices come from the registry`() {
        val all = HomeAssistantClient(socket().config(ServerType.HOME_ASSISTANT)).entities().associateBy { it.id }
        // Hidden there is hidden here.
        assertEquals(setOf("sensor.t", "light.h", "sensor.info", "switch.led"), all.keys)
        assertEquals(listOf("Hall", "Hall sensor", "Temperature", false), all.getValue("sensor.t").run { listOf(area, deviceName, short, minor) })
        assertTrue(all.getValue("sensor.info").minor && all.getValue("switch.led").minor)
        assertEquals("Attic", all.getValue("switch.led").area)
        assertEquals(listOf("sensor.t"), all.values.filter { it.ofRoom }.map { it.id })

        val (room, list) = devices(all.values.toList()).single()
        assertEquals("Hall", room)
        val device = list.single()
        assertEquals("Sensor", device.name)
        assertEquals(listOf("light.h"), device.controls.map { it.id })
        assertEquals(listOf("sensor.t"), device.readings.map { it.id })
        assertEquals(setOf("sensor.info", "switch.led"), device.rest.map { it.id }.toSet())
        assertEquals(1, pick(all.values.toList(), HaGroup.SENSORS, "", emptyList()).flatMap { it.second }.size)
        assertEquals(2, pick(all.values.toList(), HaGroup.SENSORS, "", emptyList(), all = true).flatMap { it.second }.size)
    }

    @Test
    fun `without the socket the page works as before`() {
        listOf(socket(token = "other"), socket(success = false)).forEach { server ->
            assertEquals(5, HomeAssistantClient(server.config(ServerType.HOME_ASSISTANT)).entities().size)
        }
    }

    @Test
    fun `changes arrive until the connection ends`() {
        val seen = mutableListOf<HaEntity>()
        val config = socket().config(ServerType.HOME_ASSISTANT)
        assertThrows(ApiException.Unreachable::class.java) { runBlocking { HaSocket(config).changes().collect { seen += it } } }
        val old = HaEntity("light.h", "Hall sensor", "off", area = "Hall", device = "d1", short = "")
        assertEquals("on" to "Hall", old.withStateOf(seen.single()).run { state to area })
        assertThrows(ApiException.Unauthorized::class.java) { runBlocking { HaSocket(socket("other").config(ServerType.HOME_ASSISTANT)).changes().toList() } }
    }

    @Test
    fun `names do not repeat the room`() {
        assertEquals("Lamp", shortened("Hall lamp", "Hall"))
        assertEquals("Hallway", shortened("Hallway", "Hall"))
        assertEquals("Hall", shortened("Hall", "Hall"))
        assertEquals("Lamp", shortened("Lamp", ""))
    }

    @Test
    fun `the demo has a whole home`() {
        val client = HomeAssistantClient(DemoServer.servers().first { it.type == "HOME_ASSISTANT" })
        val all = client.entities()
        val first = suggest(all, "Home", "Lights").pages.single()
        assertEquals("Home", first.name)
        assertTrue(first.cards.map { it.kind }.containsAll(listOf(CardKind.GROUP, CardKind.CLIMATE, CardKind.CHART, CardKind.ROOM)))
        assertTrue(first.cards.all { it.complete })
        val chart = first.cards.first { it.kind == CardKind.CHART }
        assertTrue(client.history(chart.entities.single(), 24).count { it.value != null } > 100)
        assertTrue(all.any { it.minor } && devices(all).size > 2)
    }
}
