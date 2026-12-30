package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.demo.DemoServer
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/** What can be done with an entity from here. */
enum class HaControl { NONE, SWITCH, PRESS, COVER, LOCK, CLIMATE, MEDIA }

data class HaEntity(
    /** Like "light.kitchen". */
    val id: String,
    val name: String,
    val state: String,
    val unit: String = "",
    val deviceClass: String = "",
    /** In percent; null for lights that can't be dimmed and those that are off. */
    val brightness: Int? = null,
    val dimmable: Boolean = false,
    /** What a thermostat is set to and what it measures. */
    val target: Double? = null,
    val current: Double? = null,
    val step: Double = 0.5,
    val area: String = "",
    val device: String = "",
    val deviceName: String = "",
    /** What this is within its device; empty for the main thing. */
    val short: String = "",
    /** A setting or a detail that hardly anybody looks at. */
    val minor: Boolean = false,
    /** Home Assistant was told that this is the temperature or humidity of the room. */
    val ofRoom: Boolean = false,
) {
    val domain: String get() = id.substringBefore('.')
    val available: Boolean get() = state != "unavailable" && state != "unknown"
    val isOn: Boolean
        get() = when (control) {
            HaControl.COVER -> state != "closed" && available
            HaControl.LOCK -> state == "unlocked" || state == "open"
            HaControl.CLIMATE -> state != "off" && available
            HaControl.MEDIA -> state == "playing"
            else -> state == "on"
        }

    val control: HaControl
        get() = when (domain) {
            "light", "switch", "fan", "input_boolean", "automation", "humidifier", "siren", "remote" -> HaControl.SWITCH
            "scene", "script", "button", "input_button" -> HaControl.PRESS
            "cover", "valve" -> HaControl.COVER
            "lock" -> HaControl.LOCK
            "climate" -> HaControl.CLIMATE
            "media_player" -> HaControl.MEDIA
            else -> HaControl.NONE
        }

    val number: Double? get() = state.toDoubleOrNull()?.takeIf { it.isFinite() }

    /** Keeps what only the registry knows, which a new state does not repeat. */
    fun withStateOf(new: HaEntity) = new.copy(area = area, device = device, deviceName = deviceName, short = short, minor = minor, ofRoom = ofRoom)

    /** Whether opening it lets someone into the house. */
    val isEntrance: Boolean get() = domain == "lock" || (domain == "cover" && deviceClass in setOf("garage", "gate", "door"))
}

/** One value of an entity in the past; null while it was not available. */
data class HaPoint(val time: Long, val value: Double?)

/** Home Assistant's REST API, with a long-lived access token. */
class HomeAssistantClient(private val server: ServerConfig) {
    private val rest = RestClient(server, mapOf("Authorization" to "Bearer ${token(server)}"))

    fun version(): String = JSONObject(rest.get("api/config")).getString("version")

    /** Everything that is of use here, with the names of the rooms if the token may know them. */
    fun entities(): List<HaEntity> {
        val places = places()
        if (places != null) {
            return JSONArray(rest.get("api/states", timeoutSec = 30)).mapObjects(::entity).filter { it.domain in SHOWN }.mapNotNull { e ->
                val p = places[e.id] ?: return@mapNotNull e
                if (p.hidden) null else e.copy(area = p.area, device = p.device, deviceName = p.deviceName, short = p.short, minor = p.minor || e.isDetail(p), ofRoom = p.ofRoom)
            }
        }
        val rooms = runCatching { rooms() }.getOrNull()
        return JSONArray(rest.get("api/states", timeoutSec = 30)).mapObjects(::entity)
            .filter { it.domain in SHOWN && it.id !in rooms?.hidden.orEmpty() }
            .map { it.copy(area = rooms?.areas?.get(it.id).orEmpty()) }
    }

    fun entity(id: String): HaEntity = entity(JSONObject(rest.get("api/states/$id")))

    /** Kept for a while, because it is large and hardly ever changes. */
    private fun places(): Map<String, HaPlace>? {
        if (server.isDemo) return DemoServer.places()
        val now = System.currentTimeMillis()
        val known = known[server.id to server.baseUrl]
        if (known != null && now - known.first < PLACES_MILLIS) return known.second
        // Without the socket, for example behind some proxies, templates still know the rooms.
        val new = runCatching { runBlocking { withTimeout(8_000) { HaSocket(server).places() } } }.getOrNull() ?: return known?.second
        Companion.known[server.id to server.baseUrl] = now to new
        return new
    }

    /** Many integrations do not mark their details as such. These say nothing to a person. */
    private fun HaEntity.isDetail(p: HaPlace): Boolean {
        if (p.device.isBlank() || p.short.isBlank()) return false
        return when (domain) {
            "button" -> true
            "sensor" -> unit.isBlank() && deviceClass.isBlank()
            "binary_sensor" -> deviceClass.isBlank()
            else -> false
        }
    }

    /** Numbers of the last [hours], thinned out to what a chart can show. */
    fun history(id: String, hours: Int): List<HaPoint> {
        val now = Instant.now()
        val start = now.minusSeconds(hours * 3600L)
        val answer = JSONArray(
            rest.get(
                "api/history/period/$start",
                mapOf("filter_entity_id" to id, "end_time" to now, "minimal_response" to "", "no_attributes" to ""), timeoutSec = 30,
            ),
        )
        val points = answer.optJSONArray(0)?.mapObjects { o ->
            val time = runCatching { OffsetDateTime.parse(o.text("last_changed")).toInstant().toEpochMilli() }.getOrNull()
            time?.let { HaPoint(it, o.text("state").toDoubleOrNull()) }
        }.orEmpty().filterNotNull()
        return thin(points, start.toEpochMilli(), now.toEpochMilli())
    }

    private class Rooms(val areas: Map<String, String>, val hidden: Set<String>)

    /** Only templates know rooms. They need an administrator's token. */
    private fun rooms(): Rooms {
        val o = JSONObject(rest.postJson("api/template", JSONObject().put("template", ROOMS)))
        val areas = buildMap {
            o.getJSONArray("areas").mapObjects { a -> a.optJSONArray("entities").strings().forEach { put(it, a.text("name")) } }
        }
        return Rooms(areas, o.optJSONArray("hidden").strings().toSet())
    }

    fun setOn(e: HaEntity, on: Boolean) = when (e.control) {
        HaControl.COVER -> call(e, if (on) "open_${e.domain}" else "close_${e.domain}")
        HaControl.LOCK -> call(e, if (on) "unlock" else "lock")
        HaControl.MEDIA -> call(e, if (on) "media_play" else "media_pause")
        else -> call(e, if (on) "turn_on" else "turn_off")
    }

    fun stop(e: HaEntity) = call(e, "stop_${e.domain}")

    /** Runs a scene or script, or presses a button. */
    fun press(e: HaEntity) = call(e, if (e.domain.endsWith("button")) "press" else "turn_on")

    fun setBrightness(e: HaEntity, percent: Int) = call(e, "turn_on", "brightness_pct" to percent)

    fun setTarget(e: HaEntity, degrees: Double) = call(e, "set_temperature", "temperature" to degrees)

    private fun call(e: HaEntity, service: String, vararg data: Pair<String, Any>) {
        val body = JSONObject().put("entity_id", e.id)
        data.forEach { (name, value) -> body.put(name, value) }
        rest.postJson("api/services/${e.domain}/$service", body, timeoutSec = 30)
    }

    companion object {
        private const val PLACES_MILLIS = 5 * 60_000L
        private val known = ConcurrentHashMap<Pair<Long, String>, Pair<Long, Map<String, HaPlace>>>()

        internal fun token(server: ServerConfig) = server.apiKey.trim().removePrefix("Bearer ").trim()

        /** The mean of each of up to [parts] equal stretches of time; a value holds until the next one. */
        internal fun thin(points: List<HaPoint>, start: Long, end: Long, parts: Int = 120): List<HaPoint> {
            if (points.isEmpty()) return emptyList()
            val sorted = points.sortedBy { it.time }
            val step = (end - start) / parts
            var next = 0
            var last: Double? = null
            var seen = false
            return (0 until parts).mapNotNull { i ->
                val until = start + (i + 1) * step
                val within = mutableListOf<Double>()
                while (next < sorted.size && sorted[next].time < until) {
                    last = sorted[next++].value
                    last?.let(within::add)
                    seen = true
                }
                if (!seen) null else HaPoint(start + i * step + step / 2, if (within.isEmpty()) last else within.average())
            }
        }

        internal fun entity(o: JSONObject): HaEntity {
            val a = o.optJSONObject("attributes") ?: JSONObject()
            fun number(name: String) = a.optDouble(name).takeIf { it.isFinite() }
            val id = o.text("entity_id")
            val modes = a.optJSONArray("supported_color_modes").strings()
            return HaEntity(
                id = id,
                name = a.text("friendly_name").ifBlank { id.substringAfter('.').replace('_', ' ') },
                state = o.text("state"),
                unit = a.text("unit_of_measurement"),
                deviceClass = a.text("device_class"),
                brightness = number("brightness")?.let { (it / 255 * 100).roundToInt().coerceIn(1, 100) },
                dimmable = modes.any { it != "onoff" && it != "unknown" },
                target = number("temperature"),
                current = number("current_temperature"),
                step = number("target_temp_step")?.takeIf { it > 0 } ?: 0.5,
            )
        }

        /** Leaves out what only helps to run Home Assistant itself. */
        internal val SHOWN = setOf(
            "light", "switch", "fan", "input_boolean", "automation", "humidifier", "siren", "remote", "scene", "script", "button", "input_button", "cover",
            "valve", "lock", "climate", "media_player", "sensor", "binary_sensor", "person", "vacuum", "alarm_control_panel",
        )
        private const val ROOMS =
            "{% set ns = namespace(a=[]) %}{% for x in areas() %}{% set ns.a = ns.a + [{'name': area_name(x), 'entities': area_entities(x) | list}] %}{% endfor %}" +
                "{{ {'areas': ns.a, 'hidden': states | map(attribute='entity_id') | select('is_hidden_entity') | list} | to_json }}"
    }
}
