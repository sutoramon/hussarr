package app.hussarr.ui.smarthome

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import app.hussarr.R
import app.hussarr.net.HaControl
import app.hussarr.net.HaEntity
import app.hussarr.ui.common.relativeTime
import java.text.NumberFormat
import java.time.OffsetDateTime

/** Home Assistant writes times with an offset. */
private fun time(state: String): String? =
    runCatching { OffsetDateTime.parse(state).toInstant() }.getOrNull()?.let { relativeTime(it.toString()) }

/** Not more digits than anybody reads. */
internal fun formatNumber(value: Double): String =
    NumberFormat.getInstance().apply { maximumFractionDigits = if (kotlin.math.abs(value) >= 100) 0 else if (kotlin.math.abs(value) >= 1) 1 else 2 }.format(value)

/** The name on a card. What measures the air of a room is called like the room; its icon tells the rest. */
internal val HaEntity.label: String
    get() = when {
        area.isNotBlank() && deviceClass in setOf("temperature", "humidity") -> area
        short.isBlank() && deviceName.isNotBlank() -> deviceName
        else -> name
    }

internal fun degrees(value: Double): String = NumberFormat.getInstance().apply { maximumFractionDigits = 1 }.format(value) + "°"

@Composable
internal fun stateText(e: HaEntity): String {
    val resources = LocalResources.current
    return stateText(e) { text, values -> resources.getString(text, *values) }
}

/** The state in words; widgets need them too. */
internal fun stateText(e: HaEntity, say: (Int, Array<out Any>) -> String): String {
    fun text(text: Int, vararg values: Any) = say(text, values)
    if (e.control == HaControl.CLIMATE && e.available) {
        val mode = when (e.state) {
            "off" -> R.string.state_off
            "heat" -> R.string.heating
            "cool" -> R.string.cooling
            "auto", "heat_cool" -> R.string.automatic
            else -> null
        }
        return listOfNotNull(mode?.let { text(it) } ?: e.state, e.current?.let { text(R.string.now_degrees, degrees(it)) }).joinToString(" · ")
    }
    if (e.control == HaControl.PRESS) {
        // The state of these is when they last ran.
        return time(e.state) ?: if (e.state == "on") text(R.string.state_running) else ""
    }
    val known = when (e.state) {
        "on" -> when (e.deviceClass) {
            "door", "window", "garage_door", "opening" -> R.string.state_open
            "motion", "occupancy", "presence", "moving" -> R.string.state_detected
            "problem", "smoke", "gas", "moisture", "safety", "tamper" -> R.string.state_alarm
            else -> R.string.state_on
        }
        "off" -> when (e.deviceClass) {
            "door", "window", "garage_door", "opening" -> R.string.state_closed
            "motion", "occupancy", "presence", "moving" -> R.string.state_clear
            "problem", "smoke", "gas", "moisture", "safety", "tamper" -> R.string.state_ok
            else -> R.string.state_off
        }
        "open" -> R.string.state_open
        "closed" -> R.string.state_closed
        "opening" -> R.string.state_opening
        "closing" -> R.string.state_closing
        "locked" -> R.string.state_locked
        "unlocked" -> R.string.state_unlocked
        "unavailable" -> R.string.not_reachable
        "unknown" -> R.string.state_unknown
        "home" -> R.string.state_home
        "not_home" -> R.string.state_away
        "playing" -> R.string.state_playing
        "paused" -> R.string.state_paused
        "idle", "standby" -> R.string.state_idle
        else -> null
    }
    if (known != null) return text(known)
    if (e.deviceClass == "timestamp") return time(e.state) ?: e.state
    val value = e.number?.let(::formatNumber) ?: e.state
    return listOf(value, e.unit).filter { it.isNotBlank() }.joinToString(" ")
}
