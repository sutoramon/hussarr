package app.hussarr.demo

import app.hussarr.net.HaPlace
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.json.JSONObject

/** Lidarr with invented artists. */
internal object DemoMusic {
    private val names = listOf("The Paper Boats", "Lanterna", "North Pier", "Violet Static", "Kilometer Zero", "Slow Comets")
    private val records = listOf("Harbour Lights", "Second Winter", "Glasshouse", "Early Trains")
    private val artists by lazy { names.mapIndexed { i, n -> artist(i + 1L, n) }.associateBy { it.getLong("id") }.toMutableMap() }
    private val albums by lazy { artists.keys.flatMap(::albums).toMutableList() }

    private fun picture(kind: String, seed: Long) = obj("coverType" to kind, "remoteUrl" to "https://demo.invalid/art/album/$seed")

    private fun artist(id: Long, name: String): JSONObject {
        val whole = id % 3 != 0L
        return obj(
            "id" to id, "artistName" to name, "sortName" to name.lowercase().removePrefix("the "), "monitored" to true, "genres" to arr(listOf("Indie", "Folk")),
            "overview" to say("An invented artist for the demo. None of this music exists.", "Kitalált előadó a demóhoz. Ez a zene nem létezik."),
            "images" to arr(listOf(picture("poster", id * 10))), "added" to Instant.now().minus(id, ChronoUnit.DAYS).toString(),
            "statistics" to obj("albumCount" to 4, "trackFileCount" to if (whole) 41 else 29, "trackCount" to 41, "totalTrackCount" to 41, "sizeOnDisk" to 1_300_000_000L + id * 90_000_000),
        )
    }

    private fun albums(artist: Long) = records.mapIndexed { i, title ->
        val tracks = if (i == 3) 5 else 12
        obj(
            "id" to artist * 100 + i, "artistId" to artist, "title" to title, "albumType" to if (i == 3) "EP" else "Album", "monitored" to true,
            "releaseDate" to "${LocalDate.now().minusYears(i * 2L + artist % 2)}T00:00:00Z", "images" to arr(listOf(picture("cover", artist * 10 + i))),
            "statistics" to obj("trackFileCount" to if (artist % 3 == 0L && i == 0) 0 else tracks, "totalTrackCount" to tracks),
        )
    }

    fun answer(call: DemoCall): Any {
        val path = call.path.removePrefix("api/v1/")
        return when {
            path == "system/status" -> obj("version" to "2.14.5")
            path == "health" -> arr(emptyList())
            path == "artist/lookup" -> arr(listOf(artist(0, call.query("term").orEmpty().replaceFirstChar { it.uppercase() } + " (Demo)").apply { remove("statistics") }) + artists.values.filter { it.getString("artistName").contains(call.query("term").orEmpty(), true) })
            path == "artist" && call.method == "GET" -> arr(artists.values)
            path == "artist" -> {
                val id = (artists.keys.maxOrNull() ?: 0) + 1
                artists[id] = artist(id, call.json().getString("artistName"))
                albums += albums(id)
                artists.getValue(id)
            }
            path == "album/monitor" -> obj().also {
                val body = call.json()
                albums.filter { it.getLong("id") == body.getJSONArray("albumIds").getLong(0) }.forEach { it.put("monitored", body.getBoolean("monitored")) }
            }
            path == "album" -> arr(albums.filter { it.getLong("artistId") == call.query("artistId")?.toLong() })
            path == "qualityprofile" -> arr(listOf(obj("id" to 1, "name" to "Lossless"), obj("id" to 2, "name" to "Standard")))
            path == "metadataprofile" -> arr(listOf(obj("id" to 1, "name" to "Standard"), obj("id" to 2, "name" to "None")))
            path == "rootfolder" -> arr(listOf(obj("path" to "/media/music", "freeSpace" to 5_000_000_000_000)))
            path == "queue" || path == "history" -> obj("records" to arr(emptyList<Any>()))
            path.startsWith("artist/") -> when (call.method) {
                "PUT" -> call.json().also { artists[call.id()] = it }
                "DELETE" -> obj().also { artists.remove(call.id()) }
                else -> artists[call.id()] ?: Unit
            }
            call.method != "GET" -> obj("id" to 1)
            else -> Unit
        }
    }
}

/** Home Assistant in an invented flat. */
internal object DemoSmartHome {
    private val rooms by lazy {
        linkedMapOf(
            say("Living room", "Nappali") to listOf("light.living_room", "climate.living_room", "media_player.living_room", "sensor.living_room_temperature", "sensor.living_room_humidity", "sensor.living_room_battery"),
            say("Bedroom", "Hálószoba") to listOf("light.bedroom", "cover.bedroom", "binary_sensor.bedroom_window"),
            say("Hall", "Előszoba") to listOf("lock.front_door", "binary_sensor.hall_motion", "switch.heater"),
        )
    }
    private val states by lazy {
        val temperature = "°C"
        listOf(
            state("light.living_room", say("Living room lamp", "Nappali lámpa"), "on", "brightness" to 178, "supported_color_modes" to arr(listOf("brightness"))),
            state("climate.living_room", say("Thermostat", "Termosztát"), "heat", "temperature" to 21.5, "current_temperature" to 20.8, "target_temp_step" to 0.5),
            state("media_player.living_room", say("Radio", "Rádió"), "playing"),
            state("sensor.living_room_temperature", say("Temperature", "Hőmérséklet"), "20.8", "unit_of_measurement" to temperature, "device_class" to "temperature"),
            state("sensor.living_room_humidity", say("Humidity", "Páratartalom"), "47", "unit_of_measurement" to "%", "device_class" to "humidity"),
            state("sensor.living_room_battery", say("Sensor battery", "Érzékelő eleme"), "84", "unit_of_measurement" to "%", "device_class" to "battery"),
            state("button.sensor_info", say("Sensor info", "Érzékelő infó"), "unknown"),
            state("light.bedroom", say("Bedside lamp", "Éjjeli lámpa"), "off", "supported_color_modes" to arr(listOf("brightness"))),
            state("cover.bedroom", say("Blind", "Redőny"), "open", "device_class" to "shutter"),
            state("binary_sensor.bedroom_window", say("Window", "Ablak"), "off", "device_class" to "window"),
            state("lock.front_door", say("Front door", "Bejárati ajtó"), "locked"),
            state("binary_sensor.hall_motion", say("Motion", "Mozgás"), "off", "device_class" to "motion"),
            state("switch.heater", say("Towel rail", "Törölközőszárító"), "off"),
            state("scene.evening", say("Evening", "Este"), Instant.now().minus(20, ChronoUnit.HOURS).toString()),
            state("sensor.outside_temperature", say("Outside", "Kint"), "3.4", "unit_of_measurement" to temperature, "device_class" to "temperature"),
            state("sensor.power", say("Power use", "Fogyasztás"), "412", "unit_of_measurement" to "W", "device_class" to "power"),
        ).associateBy { it.getString("entity_id") }
    }

    private fun state(id: String, name: String, state: String, vararg attributes: Pair<String, Any?>) =
        obj("entity_id" to id, "state" to state, "attributes" to obj("friendly_name" to name, *attributes))

    fun answer(call: DemoCall): Any {
        val parts = call.path.removePrefix("api/").split('/')
        return when {
            parts[0] == "config" -> obj("version" to "2026.12.4")
            parts[0] == "template" -> obj("areas" to arr(rooms.map { (name, ids) -> obj("name" to name, "entities" to arr(ids)) }), "hidden" to arr(emptyList<Any>()))
            parts[0] == "states" -> if (parts.size > 1) states[parts[1]] ?: Unit else arr(states.values)
            parts[0] == "history" -> arr(listOf(arr(history(call.query("filter_entity_id").orEmpty()))))
            parts[0] == "services" -> arr(emptyList<Any>()).also { run(parts[2], call.json()) }
            else -> Unit
        }
    }

    fun places(): Map<String, HaPlace> = rooms.flatMap { (room, ids) ->
        ids.map { id -> id to (if (id in climate) HaPlace(room, "climate-$room", say("Sensor", "Érzékelő"), say(climate.getValue(id).first, climate.getValue(id).second)) else HaPlace(room)) }
    }.toMap() + ("button.sensor_info" to HaPlace(rooms.keys.first(), "climate-${rooms.keys.first()}", say("Sensor", "Érzékelő"), "Info", minor = true))

    /** What one small sensor measures. */
    private val climate = mapOf(
        "sensor.living_room_temperature" to ("Temperature" to "Hőmérséklet"), "sensor.living_room_humidity" to ("Humidity" to "Páratartalom"), "sensor.living_room_battery" to ("Battery" to "Elem"),
    )

    /** A calm day: colder at night, a little restless. */
    private fun history(id: String): List<JSONObject> {
        val now = states[id]?.optString("state")?.toDoubleOrNull() ?: return emptyList()
        val span = maxOf(1.0, now * 0.12)
        return (0..336).map { i ->
            val hours = i * 0.5
            val value = now + span * (kotlin.math.cos(hours / 24 * 2 * Math.PI) - 1) + span * 0.15 * kotlin.math.sin(i * 1.7) * minOf(1.0, i / 4.0)
            obj("state" to "%.2f".format(java.util.Locale.ROOT, value), "last_changed" to Instant.now().minusSeconds((hours * 3600).toLong()).toString().replace("Z", "+00:00"))
        }.reversed()
    }

    private fun run(service: String, body: JSONObject) {
        val e = states[body.optString("entity_id")] ?: return
        val a = e.getJSONObject("attributes")
        if (body.has("brightness_pct")) a.put("brightness", body.getInt("brightness_pct") * 255 / 100)
        val state = when (service) {
            "turn_on" -> if (e.getString("entity_id").startsWith("scene.")) Instant.now().toString() else "on"
            "turn_off" -> "off"
            "open_cover" -> "open"
            "close_cover" -> "closed"
            "lock" -> "locked"
            "unlock" -> "unlocked"
            "media_play" -> "playing"
            "media_pause" -> "paused"
            "set_temperature" -> return Unit.also { a.put("temperature", body.getDouble("temperature")) }
            else -> return
        }
        e.put("state", state)
    }
}

/** Uptime Kuma's metrics page. */
internal object DemoKuma {
    fun answer(call: DemoCall): Any {
        if (call.path != "metrics") return Unit
        val monitors = listOf(
            Triple(say("Website", "Weboldal"), "https://example.org", 1), Triple("Jellyfin", "http://192.168.1.10:8096", 1), Triple("Immich", "http://192.168.1.10:2283", 1),
            Triple(say("Router", "Router"), "192.168.1.1", 1), Triple(say("Backup server", "Mentőszerver"), "192.168.1.20", 0),
        )
        return buildString {
            append("# HELP monitor_status Monitor Status (1 = UP, 0= DOWN, 2= PENDING, 3= MAINTENANCE)\n# TYPE monitor_status gauge\n")
            monitors.forEachIndexed { i, (name, target, state) ->
                val web = target.startsWith("http")
                val about = "monitor_id=\"${i + 1}\",monitor_name=\"$name\",monitor_type=\"${if (web) "http" else "ping"}\",monitor_url=\"${if (web) target else "null"}\",monitor_hostname=\"${if (web) "null" else target}\",monitor_port=\"null\""
                append("monitor_status{$about} $state\n")
                append("monitor_response_time{$about} ${if (state == 1) 12 + i * 37 else -1}\n")
                append("monitor_uptime_ratio{$about,window=\"1d\"} ${if (state == 1) 1 - i * 0.002 else 0.81}\n")
                if (i == 0) append("monitor_cert_days_remaining{$about} 12\n")
            }
        }
    }
}

/** AdGuard Home. */
internal object DemoDns {
    private var on = true
    private var until = 0L

    fun answer(call: DemoCall): Any {
        if (!on && until > 0 && System.currentTimeMillis() > until) on = true
        return when (call.path) {
            "control/status" -> obj("version" to "v0.107.71", "protection_enabled" to on, "protection_disabled_duration" to if (on) 0 else maxOf(0, until - System.currentTimeMillis()))
            "control/stats" -> obj(
                "num_dns_queries" to 48_211, "num_blocked_filtering" to 9_634,
                "top_blocked_domains" to arr(listOf("ads.example.com" to 2_410, "metrics.example.net" to 1_730, "tracker.example.org" to 1_122, "telemetry.example.com" to 640).map { (d, n) -> obj(d to n) }),
            )
            "control/protection" -> "OK".also {
                val body = call.json()
                on = body.getBoolean("enabled")
                until = body.optLong("duration").let { if (it > 0) System.currentTimeMillis() + it else 0 }
            }
            else -> Unit
        }
    }
}
