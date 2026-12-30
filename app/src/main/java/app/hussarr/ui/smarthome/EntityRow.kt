package app.hussarr.ui.smarthome

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.HaControl
import app.hussarr.net.HaEntity
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.text

enum class HaGroup(@StringRes val label: Int, internal val domains: Set<String>) {
    FAVORITES(R.string.favorites, emptySet()),
    ALL(R.string.filter_all, emptySet()),
    LIGHTS(R.string.lights, setOf("light")),
    SWITCHES(R.string.switches, setOf("switch", "input_boolean", "fan", "humidifier", "siren", "remote", "lock", "vacuum")),
    CLIMATE(R.string.climate, setOf("climate")),
    COVERS(R.string.covers, setOf("cover", "valve")),
    MEDIA(R.string.media, setOf("media_player")),
    SCENES(R.string.scenes, setOf("scene", "script", "button", "input_button", "automation")),
    SENSORS(R.string.sensors, setOf("sensor", "binary_sensor", "person", "alarm_control_panel")),
}

data class SmartHomeActions(
    val page: PageActions = PageActions(),
    val onSet: (HaEntity, Boolean) -> Unit = { _, _ -> },
    val onStop: (HaEntity) -> Unit = {},
    val onPress: (HaEntity) -> Unit = {},
    val onBrightness: (HaEntity, Int) -> Unit = { _, _ -> },
    val onTarget: (HaEntity, Double) -> Unit = { _, _ -> },
    val onFavorite: (HaEntity) -> Unit = {},
    /** Shows its past. */
    val onDetails: (HaEntity) -> Unit = {},
    val onRoom: (String) -> Unit = {},
)

/** By room, or in one list without a title when the order means something. */
internal fun pick(entities: List<HaEntity>, group: HaGroup, text: String, favorites: List<String>, all: Boolean = false): List<Pair<String?, List<HaEntity>>> {
    val words = text.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty() && group == HaGroup.FAVORITES) {
        val list = favorites.mapNotNull { id -> entities.firstOrNull { it.id == id } }
        return if (list.isEmpty()) emptyList() else listOf(null to list)
    }
    val found = entities.filter { e ->
        if (words.isEmpty()) (all || !e.minor) && (group.domains.isEmpty() || e.domain in group.domains) else words.all { it in "${e.name} ${e.area} ${e.id}".lowercase() }
    }
    return found.groupBy { it.area }.toList()
        // What has no room comes last.
        .sortedWith(compareBy({ it.first.isBlank() }, { it.first.lowercase() }))
        .map { (area, list) -> area to list.sortedWith(compareBy({ !it.available }, { it.control == HaControl.NONE }, { it.name.lowercase() })) }
        .let { if (it.size == 1 && it[0].first.isBlank()) listOf(null to it[0].second) else it }
}

@Composable
fun EntityCard(e: HaEntity, favorite: Boolean, busy: Boolean, actions: SmartHomeActions, modifier: Modifier = Modifier, name: String = e.name) {
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) { EntityRow(e, favorite, busy, actions, name) }
}

@Composable
internal fun EntityRow(e: HaEntity, favorite: Boolean, busy: Boolean, actions: SmartHomeActions, name: String) {
    var asking by remember { mutableStateOf(false) }
    // Letting someone into the house takes a second tap.
    fun set(on: Boolean) = if (on && e.isEntrance) asking = true else actions.onSet(e, on)
    Column(Modifier.fillMaxWidth().then(if (e.control == HaControl.NONE) Modifier.clickable { actions.onDetails(e) } else Modifier).padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActionIcon(
                if (favorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite,
                stringResource(if (favorite) R.string.remove_favorite else R.string.make_favorite), { actions.onFavorite(e) },
            )
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (e.control != HaControl.NONE) {
                    stateText(e).takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (e.isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Spacer(Modifier.width(8.dp))
            val enabled = e.available && !busy
            when (e.control) {
                HaControl.NONE -> Text(stateText(e), style = MaterialTheme.typography.titleSmall)
                HaControl.PRESS -> FilledTonalButton({ actions.onPress(e) }, enabled = e.state != "unavailable" && !busy) { Text(stringResource(R.string.run)) }
                HaControl.SWITCH, HaControl.LOCK -> Switch(e.isOn, { set(it) }, Modifier.semantics { contentDescription = e.name }, enabled = enabled)
                HaControl.CLIMATE -> if (e.target != null && enabled) {
                    ActionIcon(R.drawable.ic_remove, stringResource(R.string.colder), { actions.onTarget(e, e.target - e.step) })
                    Text(degrees(e.target), style = MaterialTheme.typography.titleMedium)
                    ActionIcon(R.drawable.ic_add, stringResource(R.string.warmer), { actions.onTarget(e, e.target + e.step) })
                }
                HaControl.MEDIA -> if (enabled && e.state in setOf("playing", "paused")) {
                    ActionIcon(if (e.isOn) R.drawable.ic_pause else R.drawable.ic_play_arrow, stringResource(if (e.isOn) R.string.pause_playing else R.string.resume_playing), { set(!e.isOn) })
                }
                HaControl.COVER -> if (enabled) {
                    ActionIcon(R.drawable.ic_expand_less, stringResource(R.string.open_cover), { set(true) })
                    ActionIcon(R.drawable.ic_stop, stringResource(R.string.stop), { actions.onStop(e) })
                    ActionIcon(R.drawable.ic_expand_more, stringResource(R.string.close_cover), { set(false) })
                }
            }
        }
        if (e.control == HaControl.SWITCH && e.dimmable && e.isOn) {
            Brightness(e, MaterialTheme.colorScheme.primary, true, actions, Modifier.padding(start = 12.dp))
        }
    }
    if (asking) OpenDialog(e, { asking = false }) { actions.onSet(e, true) }
}
