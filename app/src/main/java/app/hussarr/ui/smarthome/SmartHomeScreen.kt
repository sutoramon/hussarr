package app.hussarr.ui.smarthome

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.FavoriteStore
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.HaControl
import app.hussarr.net.HaEntity
import app.hussarr.net.HomeAssistantClient
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.PageState
import app.hussarr.ui.common.PollWhileShown
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.ServerPage
import app.hussarr.ui.common.ServerPageViewModel
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.relativeTime
import app.hussarr.ui.common.text
import app.hussarr.ui.everywhere.Hit
import java.text.NumberFormat
import java.time.OffsetDateTime
import kotlin.math.roundToInt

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
)

class SmartHomeViewModel(app: Application) : ServerPageViewModel<List<HaEntity>>(app, setOf(ServerType.HOME_ASSISTANT)) {
    private val store = FavoriteStore.get(app)
    val favorites = store.all

    fun favoritesOf(server: ServerConfig?): List<String> = server?.let(store::of).orEmpty()

    override fun load(server: ServerConfig) = HomeAssistantClient(server).entities()

    private fun on(e: HaEntity, done: UiText? = null, call: HomeAssistantClient.() -> Unit) = act(e.id, done) { HomeAssistantClient(it).call() }

    private fun show(id: String, edit: (HaEntity) -> HaEntity) = change { list -> list.map { if (it.id == id) edit(it) else it } }

    fun set(e: HaEntity, on: Boolean) {
        // Shown at once; the answer of the server corrects it if need be.
        if (e.control == HaControl.SWITCH) show(e.id) { it.copy(state = if (on) "on" else "off") }
        on(e) { setOn(e, on) }
    }

    fun stop(e: HaEntity) = on(e) { stop(e) }
    fun press(e: HaEntity) = on(e, UiText(R.string.started_entity, e.name)) { press(e) }

    fun setBrightness(e: HaEntity, percent: Int) {
        show(e.id) { it.copy(brightness = percent) }
        on(e) { setBrightness(e, percent) }
    }

    fun setTarget(e: HaEntity, degrees: Double) {
        show(e.id) { it.copy(target = degrees) }
        on(e) { setTarget(e, degrees) }
    }

    fun toggleFavorite(e: HaEntity) {
        state.value.server?.let { store.toggle(it, e.id) }
    }
}

@Composable
fun SmartHomeScreen(onMenu: () -> Unit, open: Hit.Device? = null, onOpened: () -> Unit = {}, vm: SmartHomeViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(open) { open?.let { if (it.server != vm.state.value.server) vm.selectServer(it.server) } }
    val stored by vm.favorites.collectAsStateWithLifecycle()
    PollWhileShown(vm, 10)
    SmartHomeContent(
        state,
        remember(stored, state.server) { vm.favoritesOf(state.server) },
        actions = SmartHomeActions(
            PageActions(onMenu, vm::selectServer, vm::refresh, vm::messageShown), vm::set, vm::stop, vm::press, vm::setBrightness, vm::setTarget, vm::toggleFavorite,
        ),
        find = open?.entity?.name,
        onFound = onOpened,
    )
}

@Composable
fun SmartHomeContent(state: PageState<List<HaEntity>>, favorites: List<String>, actions: SmartHomeActions, find: String? = null, onFound: () -> Unit = {}) {
    var chosen by rememberSaveable { mutableStateOf<HaGroup?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(find) {
        if (find != null) text = find
        onFound()
    }
    ServerPage(stringResource(R.string.nav_smart_home), state, actions.page) { entities ->
        val group = chosen ?: if (favorites.isEmpty()) HaGroup.ALL else HaGroup.FAVORITES
        val shown = remember(entities, group, text, favorites) { pick(entities, group, text, favorites) }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("head") {
                Column {
                    OutlinedTextField(
                        text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        placeholder = { Text(stringResource(R.string.search_devices)) },
                        leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                        trailingIcon = { if (text.isNotEmpty()) ActionIcon(R.drawable.ic_close, stringResource(R.string.clear), { text = "" }) },
                        singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Only what there is.
                        HaGroup.entries.filter { g -> g.domains.isEmpty() || entities.any { it.domain in g.domains } }.forEach { g ->
                            FilterChip(g == group && text.isBlank(), { chosen = g; text = "" }, { Text(stringResource(g.label)) })
                        }
                    }
                }
            }
            state.error?.let { item { ErrorBanner(it.text(), Modifier.padding(horizontal = 16.dp)) } }
            if (shown.isEmpty()) {
                item("empty") {
                    val none = group == HaGroup.FAVORITES && text.isBlank()
                    EmptyState(
                        if (none) R.drawable.ic_star else R.drawable.ic_lightbulb, stringResource(if (none) R.string.no_favorites else R.string.no_matches), Modifier.fillParentMaxSize(),
                        stringResource(R.string.no_favorites_body).takeIf { none },
                    )
                }
            }
            shown.forEach { (area, list) ->
                if (area != null) item("area-$area") { SectionHeader(area.ifBlank { stringResource(R.string.no_room) }, Modifier.padding(horizontal = 16.dp)) }
                items(list, key = { it.id }) { e -> EntityCard(e, e.id in favorites, e.id in state.busy, actions, Modifier.padding(horizontal = 16.dp)) }
            }
        }
    }
}

/** By room, or in one list without a title when the order means something. */
internal fun pick(entities: List<HaEntity>, group: HaGroup, text: String, favorites: List<String>): List<Pair<String?, List<HaEntity>>> {
    val words = text.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty() && group == HaGroup.FAVORITES) {
        val list = favorites.mapNotNull { id -> entities.firstOrNull { it.id == id } }
        return if (list.isEmpty()) emptyList() else listOf(null to list)
    }
    val found = entities.filter { e ->
        if (words.isEmpty()) group.domains.isEmpty() || e.domain in group.domains else words.all { it in "${e.name} ${e.area} ${e.id}".lowercase() }
    }
    return found.groupBy { it.area }.toList()
        // What has no room comes last.
        .sortedWith(compareBy({ it.first.isBlank() }, { it.first.lowercase() }))
        .map { (area, list) -> area to list.sortedWith(compareBy({ !it.available }, { it.control == HaControl.NONE }, { it.name.lowercase() })) }
        .let { if (it.size == 1 && it[0].first.isBlank()) listOf(null to it[0].second) else it }
}

@Composable
fun EntityCard(e: HaEntity, favorite: Boolean, busy: Boolean, actions: SmartHomeActions, modifier: Modifier = Modifier) {
    var asking by remember { mutableStateOf(false) }
    // Letting someone into the house takes a second tap.
    fun set(on: Boolean) = if (on && e.isEntrance) asking = true else actions.onSet(e, on)
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActionIcon(
                    if (favorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite,
                    stringResource(if (favorite) R.string.remove_favorite else R.string.make_favorite), { actions.onFavorite(e) },
                )
                Column(Modifier.weight(1f)) {
                    Text(e.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                var value by remember(e.brightness) { mutableFloatStateOf((e.brightness ?: 100).toFloat()) }
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(R.drawable.ic_lightbulb, null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    val label = stringResource(R.string.brightness)
                    Slider(value, { value = it }, Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = label }, valueRange = 1f..100f, onValueChangeFinished = { actions.onBrightness(e, value.roundToInt()) })
                    Text("${value.roundToInt()}%", Modifier.width(44.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    if (asking) {
        ConfirmDialog(
            stringResource(R.string.open_entrance, e.name), stringResource(R.string.open_entrance_body), stringResource(if (e.control == HaControl.LOCK) R.string.unlock_door else R.string.open_cover),
            { asking = false },
        ) { actions.onSet(e, true) }
    }
}

/** Home Assistant writes times with an offset. */
private fun time(state: String): String? =
    runCatching { OffsetDateTime.parse(state).toInstant() }.getOrNull()?.let { relativeTime(it.toString()) }

private fun degrees(value: Double): String = NumberFormat.getInstance().apply { maximumFractionDigits = 1 }.format(value) + "°"

@Composable
internal fun stateText(e: HaEntity): String {
    if (e.control == HaControl.CLIMATE && e.available) {
        val mode = when (e.state) {
            "off" -> R.string.state_off
            "heat" -> R.string.heating
            "cool" -> R.string.cooling
            "auto", "heat_cool" -> R.string.automatic
            else -> null
        }
        return listOfNotNull(mode?.let { stringResource(it) } ?: e.state, e.current?.let { stringResource(R.string.now_degrees, degrees(it)) }).joinToString(" · ")
    }
    if (e.control == HaControl.PRESS) {
        // The state of these is when they last ran.
        return time(e.state) ?: if (e.state == "on") stringResource(R.string.state_running) else ""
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
    if (known != null) return stringResource(known)
    if (e.deviceClass == "timestamp") return time(e.state) ?: e.state
    val number = e.state.toDoubleOrNull()
    val value = if (number != null && e.state.length < 16) NumberFormat.getInstance().apply { maximumFractionDigits = 2 }.format(number) else e.state
    return listOf(value, e.unit).filter { it.isNotBlank() }.joinToString(" ")
}
