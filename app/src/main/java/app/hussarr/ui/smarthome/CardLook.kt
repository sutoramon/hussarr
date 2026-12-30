package app.hussarr.ui.smarthome

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.hussarr.R
import app.hussarr.data.CardColor
import app.hussarr.data.CardIcon
import app.hussarr.data.CardKind
import app.hussarr.data.HomeCard
import app.hussarr.net.HaControl
import app.hussarr.net.HaEntity
import app.hussarr.ui.theme.isDark

/** For lines, icons and numbers on a card. */
val CardColor.tone: Color
    @Composable get() = when (this) {
        CardColor.ORANGE -> if (isDark()) Color(0xFFFF8A3D) else Color(0xFF9A4600)
        CardColor.BLUE -> if (isDark()) Color(0xFF8AB8FF) else Color(0xFF1F5FA8)
        CardColor.GREEN -> if (isDark()) Color(0xFF63D1A2) else Color(0xFF0E6B47)
        CardColor.YELLOW -> if (isDark()) Color(0xFFF5C451) else Color(0xFF7A5700)
        CardColor.PURPLE -> if (isDark()) Color(0xFFCBA6F7) else Color(0xFF6B3FA0)
        CardColor.RED -> if (isDark()) Color(0xFFFF8080) else Color(0xFFB3261E)
    }

val CardColor.label: Int
    get() = when (this) {
        CardColor.ORANGE -> R.string.color_orange
        CardColor.BLUE -> R.string.color_blue
        CardColor.GREEN -> R.string.color_green
        CardColor.YELLOW -> R.string.color_yellow
        CardColor.PURPLE -> R.string.color_purple
        CardColor.RED -> R.string.color_red
    }

private val CardIcon.drawable: Int?
    get() = when (this) {
        CardIcon.AUTO -> null
        CardIcon.HOME -> R.drawable.ic_home
        CardIcon.LIGHT -> R.drawable.ic_lightbulb
        CardIcon.POWER -> R.drawable.ic_power
        CardIcon.TEMPERATURE -> R.drawable.ic_thermostat
        CardIcon.WATER -> R.drawable.ic_water
        CardIcon.ENERGY -> R.drawable.ic_bolt
        CardIcon.DOOR -> R.drawable.ic_door
        CardIcon.LOCK -> R.drawable.ic_lock
        CardIcon.BED -> R.drawable.ic_bed
        CardIcon.SOFA -> R.drawable.ic_sofa
        CardIcon.TV -> R.drawable.ic_tv
        CardIcon.MUSIC -> R.drawable.ic_music
        CardIcon.CAMERA -> R.drawable.ic_photo_camera
        CardIcon.STAR -> R.drawable.ic_star
    }

/** What fits the entity when the user chose nothing. */
fun iconOf(e: HaEntity?): Int = when {
    e == null -> R.drawable.ic_home
    e.deviceClass == "temperature" || e.domain == "climate" -> R.drawable.ic_thermostat
    e.deviceClass == "humidity" || e.deviceClass == "moisture" -> R.drawable.ic_water
    e.deviceClass == "battery" -> R.drawable.ic_battery
    e.deviceClass in setOf("power", "energy", "voltage", "current") -> R.drawable.ic_bolt
    e.deviceClass in setOf("motion", "occupancy", "presence", "moving") -> R.drawable.ic_walk
    e.deviceClass in setOf("door", "window", "garage_door", "opening", "garage", "gate") -> R.drawable.ic_door
    e.domain == "light" || e.deviceClass == "illuminance" -> R.drawable.ic_lightbulb
    e.domain == "lock" -> R.drawable.ic_lock
    e.domain == "media_player" -> R.drawable.ic_music
    e.domain == "person" -> R.drawable.ic_person
    e.domain == "cover" -> R.drawable.ic_door
    e.control == HaControl.PRESS -> R.drawable.ic_play_arrow
    e.control == HaControl.SWITCH -> R.drawable.ic_power
    else -> R.drawable.ic_monitoring
}

fun HomeCard.drawable(e: HaEntity?): Int = icon.drawable ?: when (kind) {
    CardKind.ROOM -> R.drawable.ic_sofa
    else -> iconOf(e)
}

fun CardIcon.drawable(e: HaEntity?): Int = drawable ?: iconOf(e)

val CardKind.label: Int
    get() = when (this) {
        CardKind.BUTTON -> R.string.card_button
        CardKind.VALUE -> R.string.card_value
        CardKind.CHART -> R.string.card_chart
        CardKind.GAUGE -> R.string.card_gauge
        CardKind.CLIMATE -> R.string.card_climate
        CardKind.GROUP -> R.string.card_group
        CardKind.ROOM -> R.string.card_room
    }

val CardKind.hint: Int
    get() = when (this) {
        CardKind.BUTTON -> R.string.card_button_hint
        CardKind.VALUE -> R.string.card_value_hint
        CardKind.CHART -> R.string.card_chart_hint
        CardKind.GAUGE -> R.string.card_gauge_hint
        CardKind.CLIMATE -> R.string.card_climate_hint
        CardKind.GROUP -> R.string.card_group_hint
        CardKind.ROOM -> R.string.card_room_hint
    }

/** Whether such a card has a use for the entity. */
fun CardKind.takes(e: HaEntity): Boolean = when (this) {
    CardKind.BUTTON -> e.control != HaControl.NONE && e.control != HaControl.CLIMATE
    CardKind.VALUE -> e.control == HaControl.NONE
    CardKind.CHART, CardKind.GAUGE -> e.control == HaControl.NONE && (e.number != null || e.unit.isNotBlank())
    CardKind.CLIMATE -> e.control == HaControl.CLIMATE
    // One tap must not open the house.
    CardKind.GROUP -> (e.control == HaControl.SWITCH || e.control == HaControl.COVER) && !e.isEntrance
    CardKind.ROOM -> false
}
