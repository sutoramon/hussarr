package app.hussarr.ui.smarthome

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.HaControl
import app.hussarr.net.HaEntity
import app.hussarr.net.HaPoint
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.theme.StatusColors

/** Everything that belongs to one thing in the home. */
data class HaDevice(
    val key: String,
    val name: String,
    val area: String,
    val controls: List<HaEntity>,
    val readings: List<HaEntity>,
    /** Settings, details, and what would be too much. */
    val rest: List<HaEntity>,
) {
    val available: Boolean get() = (controls + readings).any { it.available }
}

/** More switches than this are the settings of a camera or the like. */
private const val MOST_CONTROLS = 4
private val IMPORTANT = listOf("temperature", "humidity", "door", "window", "motion", "occupancy", "power")

/** By room, those without one last. Devices of which only settings are left are not listed. */
internal fun devices(entities: List<HaEntity>): List<Pair<String, List<HaDevice>>> {
    val groups = entities.groupBy { it.device.ifBlank { it.id } }.map { (key, list) ->
        val (details, main) = list.partition { it.minor }
        val (readings, controls) = main.partition { it.control == HaControl.NONE }
        // What the device mainly does has no name of its own.
        val sorted = controls.sortedWith(compareBy({ it.short.isNotBlank() }, { it.domain != "light" }, { it.name.lowercase() }))
        val first = list.first()
        HaDevice(
            key, shortened(first.deviceName.ifBlank { first.name }, first.area), main.firstOrNull()?.area ?: first.area,
            sorted.take(MOST_CONTROLS), readings.sortedBy { r -> IMPORTANT.indexOf(r.deviceClass).let { if (it < 0) IMPORTANT.size else it } },
            sorted.drop(MOST_CONTROLS) + details,
        )
    }
    return groups.filter { it.controls.isNotEmpty() || it.readings.isNotEmpty() }.groupBy { it.area }.toList()
        .sortedWith(compareBy({ it.first.isBlank() }, { it.first.lowercase() }))
        .map { (area, list) -> area to list.sortedWith(compareBy({ !it.available }, { it.controls.isEmpty() }, { it.name.lowercase() })) }
}

/** The room is in the heading already. */
internal fun shortened(name: String, area: String): String {
    if (area.isBlank() || !name.startsWith(area, ignoreCase = true)) return name
    val rest = name.drop(area.length)
    // "Hallway" does not begin with the room "Hall".
    if (rest.isBlank() || rest.first().isLetterOrDigit()) return name
    return rest.trim(' ', '-', ':', ',').replaceFirstChar { it.uppercase() }.ifBlank { name }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeviceCard(d: HaDevice, favorites: List<String>, busy: Set<String>, actions: SmartHomeActions, modifier: Modifier = Modifier) {
    var open by rememberSaveable(d.key) { mutableStateOf(false) }
    val only = d.controls.singleOrNull()
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(vertical = 6.dp)) {
            // One switch and its device are one line.
            val single = only != null
            if (!single) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(iconOf(d.controls.firstOrNull() ?: d.readings.first()), null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(d.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!d.available) Text(stringResource(R.string.not_reachable), Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            d.controls.forEach { e -> EntityRow(e, e.id in favorites, e.id in busy, actions, if (single) d.name else e.short.ifBlank { d.name }) }
            if (d.readings.any { it.available }) {
                FlowRow(
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { d.readings.filter { it.available }.forEach { Reading(it) { actions.onDetails(it) } } }
            }
            if (d.rest.isNotEmpty()) {
                TextButton({ open = !open }, Modifier.padding(start = 6.dp).height(36.dp)) {
                    Text(if (open) stringResource(R.string.fewer) else stringResource(R.string.more_entities, d.rest.size), style = MaterialTheme.typography.labelMedium)
                }
                if (open) d.rest.forEach { e -> EntityRow(e, e.id in favorites, e.id in busy, actions, e.short.ifBlank { e.name }) }
            }
        }
    }
}

/** One value as a small tag that leads to its past. */
@Composable
private fun Reading(e: HaEntity, onClick: () -> Unit) {
    val alert = (e.deviceClass == "battery" && (e.number ?: 100.0) < 20) || (e.state == "on" && e.deviceClass in setOf("smoke", "gas", "moisture", "problem", "safety", "tamper"))
    val active = e.state == "on" && e.domain == "binary_sensor"
    Surface(
        Modifier.clickable(onClickLabel = e.name, onClick = onClick), MaterialTheme.shapes.small,
        if (alert) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(iconOf(e), null, Modifier.size(16.dp), if (active && !alert) StatusColors.warning else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            // Icons say enough for the usual ones only.
            val named = iconOf(e) == R.drawable.ic_monitoring
            Text(if (named) "${e.short.ifBlank { e.name }}: ${stateText(e)}" else stateText(e), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One value and what it was before. */
@Composable
internal fun EntityDetails(e: HaEntity, favorite: Boolean, charts: Map<Pair<String, Int>, List<HaPoint>>, onLoad: (Set<Pair<String, Int>>) -> Unit, onFavorite: () -> Unit) {
    var hours by rememberSaveable { mutableIntStateOf(24) }
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (e.area.isNotBlank()) Text(e.area, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ActionIcon(if (favorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite, stringResource(if (favorite) R.string.remove_favorite else R.string.make_favorite), onFavorite)
        }
        Text(stateText(e), style = MaterialTheme.typography.headlineMedium)
        if (e.number != null || e.unit.isNotBlank()) {
            LaunchedEffect(e.id, hours) { onLoad(setOf(e.id to hours)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Periods(hours) { hours = it } }
            Chart(charts[e.id to hours], MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().height(180.dp), labels = true)
        }
    }
}
