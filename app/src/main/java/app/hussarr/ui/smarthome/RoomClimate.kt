package app.hussarr.ui.smarthome

import app.hussarr.net.HaEntity
import kotlin.math.roundToInt

/** Devices that measure these are sockets and machines; their temperature is that of their inside. */
private val POWER = setOf("power", "current", "energy", "apparent_power", "power_factor")

/** What could be the thermometer of a room; all of these can be chosen by hand. */
internal fun thermometers(room: List<HaEntity>): List<HaEntity> = room.filter { it.domain == "sensor" && it.deviceClass == "temperature" }

/**
 * How warm a room is. Many devices also report how hot they are themselves, which must not count.
 * In this order: what the user [chosen] for the card, what Home Assistant has for the room, sensors that measure
 * humidity as well, thermostats, and other thermometers that are not part of a machine.
 */
internal fun roomTemperature(room: List<HaEntity>, chosen: String? = null): Double? {
    room.firstOrNull { it.id == chosen }?.number?.let { return it }
    val all = thermometers(room).filter { !it.minor && it.number != null }
    fun siblings(e: HaEntity) = if (e.device.isBlank()) emptyList() else room.filter { it.device == e.device }
    return average(all.filter { it.ofRoom })
        ?: average(all.filter { e -> siblings(e).any { it.deviceClass == "humidity" } })
        ?: room.firstNotNullOfOrNull { it.current }
        ?: average(all.filter { e -> siblings(e).none { it.deviceClass in POWER } })
}

internal fun roomHumidity(room: List<HaEntity>): Double? {
    val all = room.filter { it.domain == "sensor" && it.deviceClass == "humidity" && !it.minor }
    return average(all.filter { it.ofRoom }) ?: average(all)
}

/** The sensor to show for a room when only one can be. */
internal fun bestThermometer(room: List<HaEntity>): HaEntity? {
    val all = thermometers(room).filter { !it.minor && it.number != null }
    return all.firstOrNull { it.ofRoom } ?: all.firstOrNull { e -> e.device.isNotBlank() && room.any { it.device == e.device && it.deviceClass == "humidity" } }
}

internal fun deviceCount(room: List<HaEntity>): Int = room.filter { !it.minor }.map { it.device.ifBlank { it.id } }.distinct().size

private fun average(sensors: List<HaEntity>): Double? =
    sensors.mapNotNull { it.number }.takeIf { it.isNotEmpty() }?.average()?.let { (it * 10).roundToInt() / 10.0 }
