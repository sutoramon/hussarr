package app.hussarr.net

import app.hussarr.data.ServerConfig
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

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

    /** Whether opening it lets someone into the house. */
    val isEntrance: Boolean get() = domain == "lock" || (domain == "cover" && deviceClass in setOf("garage", "gate", "door"))
}

/** Home Assistant's REST API, with a long-lived access token. */
class HomeAssistantClient(server: ServerConfig) {
    private val rest = RestClient(server, mapOf("Authorization" to "Bearer ${server.apiKey.trim().removePrefix("Bearer ").trim()}"))

    fun version(): String = JSONObject(rest.get("api/config")).getString("version")

    /** Everything that is of use here, with the names of the rooms if the token may know them. */
    fun entities(): List<HaEntity> {
        val rooms = runCatching { rooms() }.getOrNull()
        return JSONArray(rest.get("api/states", timeoutSec = 30)).mapObjects(::entity)
            .filter { it.domain in SHOWN && it.id !in rooms?.hidden.orEmpty() }
            .map { it.copy(area = rooms?.areas?.get(it.id).orEmpty()) }
    }

    fun entity(id: String): HaEntity = entity(JSONObject(rest.get("api/states/$id")))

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

    private fun entity(o: JSONObject): HaEntity {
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

    companion object {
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
