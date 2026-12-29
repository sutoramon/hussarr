package app.hussarr.ui.settings

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.data.SettingsStore
import app.hussarr.data.WakeDevice
import app.hussarr.net.UnraidClient
import app.hussarr.net.WakeOnLan
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [index] is its place in the list, or null for a new one. */
data class WakeForm(val index: Int? = null, val device: WakeDevice = WakeDevice("", ""))

data class WakeUiState(
    val devices: List<WakeDevice> = emptyList(),
    val form: WakeForm? = null,
    /** They can tell their address themselves. */
    val servers: List<ServerConfig> = emptyList(),
    val message: UiText? = null,
)

/** Sends the packet and says how it went. */
suspend fun wakeUp(device: WakeDevice): UiText =
    apiCall { WakeOnLan.wake(device) }.fold({ UiText(R.string.wake_sent, device.name) }, { UiText(R.string.wake_failed) })

class WakeViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SettingsStore.get(app)
    private val _state = MutableStateFlow(WakeUiState(store.settings.value.wake))
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            ServerRepository.from(app).servers.collect { all -> _state.update { it.copy(servers = all.filter { s -> s.serverType == ServerType.UNRAID }) } }
        }
    }

    fun edit(form: WakeForm?) = _state.update { it.copy(form = form) }

    fun save() {
        val form = _state.value.form ?: return
        val device = form.device.copy(name = form.device.name.trim(), mac = WakeDevice.mac(form.device.mac) ?: return, address = form.device.address.trim())
        val list = _state.value.devices
        keep(if (form.index == null) list + device else list.mapIndexed { i, d -> if (i == form.index) device else d })
    }

    fun delete() = _state.value.form?.index?.let { i -> keep(_state.value.devices.filterIndexed { n, _ -> n != i }) }

    private fun keep(list: List<WakeDevice>) {
        store.update { it.copy(wake = list) }
        _state.update { it.copy(devices = list, form = null) }
    }

    fun ask(server: ServerConfig) {
        viewModelScope.launch {
            val mac = apiCall { UnraidClient(server).mac() }
            _state.update { s ->
                val found = mac.getOrNull()
                if (found == null) {
                    s.copy(message = mac.exceptionOrNull()?.toUiText() ?: UiText(R.string.mac_unknown))
                } else {
                    s.copy(form = s.form?.let { it.copy(device = it.device.copy(mac = found, name = it.device.name.ifBlank { server.displayName })) })
                }
            }
        }
    }

    fun wake(device: WakeDevice) {
        viewModelScope.launch {
            val message = wakeUp(device)
            _state.update { it.copy(message = message) }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
}

data class WakeActions(
    val onClose: () -> Unit = {},
    val onEdit: (WakeForm?) -> Unit = {},
    val onSave: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onAsk: (ServerConfig) -> Unit = {},
    val onWake: (WakeDevice) -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun WakeScreen(onClose: () -> Unit, vm: WakeViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    WakeContent(state, WakeActions(onClose, vm::edit, vm::save, { vm.delete() }, vm::ask, vm::wake, vm::messageShown))
}

@Composable
fun WakeContent(state: WakeUiState, actions: WakeActions) {
    BackHandler(onBack = actions.onClose)
    AppScaffold(
        stringResource(R.string.wake_on_lan),
        {},
        onBack = actions.onClose,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        floatingActionButton = { FloatingActionButton({ actions.onEdit(WakeForm()) }) { AppIcon(R.drawable.ic_add, stringResource(R.string.add_device)) } },
    ) { padding ->
        if (state.devices.isEmpty()) {
            EmptyState(R.drawable.ic_power, stringResource(R.string.no_devices), Modifier.padding(padding), stringResource(R.string.wake_body))
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Text(stringResource(R.string.wake_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                itemsIndexed(state.devices) { i, d ->
                    Surface({ actions.onEdit(WakeForm(i, d)) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.name.ifBlank { d.mac }, style = MaterialTheme.typography.titleMedium)
                                Text(d.mac, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(12.dp))
                            FilledTonalButton({ actions.onWake(d) }) { Text(stringResource(R.string.wake)) }
                        }
                    }
                }
            }
        }
    }
    state.form?.let { FormDialog(it, state.servers, actions) }
}

@Composable
private fun FormDialog(form: WakeForm, servers: List<ServerConfig>, actions: WakeActions) {
    val d = form.device
    fun change(device: WakeDevice) = actions.onEdit(form.copy(device = device))
    val wrong = d.mac.isNotBlank() && WakeDevice.mac(d.mac) == null
    AlertDialog(
        { actions.onEdit(null) },
        { TextButton(actions.onSave, enabled = d.mac.isNotBlank() && !wrong) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            if (form.index != null) TextButton(actions.onDelete) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            TextButton({ actions.onEdit(null) }) { Text(stringResource(R.string.cancel)) }
        },
        title = { Text(stringResource(if (form.index == null) R.string.add_device else R.string.edit_device)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(d.name, { change(d.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_name)) }, singleLine = true)
                OutlinedTextField(
                    d.mac, { change(d.copy(mac = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.mac_address)) },
                    placeholder = { Text("AA:BB:CC:DD:EE:FF") }, isError = wrong, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    supportingText = if (wrong) ({ Text(stringResource(R.string.mac_wrong)) }) else null,
                )
                servers.forEach { s -> TextButton({ actions.onAsk(s) }) { Text(stringResource(R.string.ask_server, s.displayName)) } }
                OutlinedTextField(
                    d.address, { change(d.copy(address = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.wake_address)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), supportingText = { Text(stringResource(R.string.wake_address_hint)) },
                )
            }
        },
    )
}
