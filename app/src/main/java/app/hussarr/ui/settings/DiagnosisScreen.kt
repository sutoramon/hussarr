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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import app.hussarr.net.Diagnosis
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.diagnose
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.icon
import app.hussarr.ui.common.text
import app.hussarr.ui.common.toUiText
import app.hussarr.ui.theme.StatusColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Null for a server that is still being looked at. */
data class DiagnosisUiState(val servers: List<Pair<ServerConfig, List<Diagnosis>?>> = emptyList())

class DiagnosisViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(DiagnosisUiState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    fun start() {
        job?.cancel()
        job = viewModelScope.launch {
            val servers = ServerRepository.from(getApplication()).servers.first()
            _state.value = DiagnosisUiState(servers.map { it to null })
            servers.forEach { s ->
                launch {
                    val found = diagnose(s)
                    _state.update { st -> DiagnosisUiState(st.servers.map { if (it.first.id == s.id) s to found else it }) }
                }
            }
        }
    }
}

@Composable
fun DiagnosisScreen(onClose: () -> Unit, vm: DiagnosisViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val phone by PhoneNetwork.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.start() }
    DiagnosisContent(state, phone, vm::start, onClose)
}

@Composable
fun DiagnosisContent(state: DiagnosisUiState, phone: PhoneNetwork.State, onStart: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    AppScaffold(
        stringResource(R.string.check_connection),
        {},
        onBack = onClose,
        actions = { ActionIcon(R.drawable.ic_refresh, stringResource(R.string.refresh), onStart) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Panel {
                    Text(stringResource(R.string.this_phone), style = MaterialTheme.typography.titleSmall)
                    Step(phone.online, stringResource(if (phone.online) R.string.phone_online else R.string.phone_offline))
                    Step(phone.wifi != null, stringResource(if (phone.wifi != null) R.string.phone_wifi else R.string.phone_no_wifi))
                    // A VPN is no must, so its absence is no fault.
                    if (phone.vpn) Step(true, stringResource(R.string.phone_vpn))
                }
            }
            items(state.servers, key = { it.first.id }) { (server, found) ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(server.serverType.icon, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        Text(server.displayName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        if (found == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                    found?.forEach { AddressSteps(it) }
                }
            }
        }
    }
}

@Composable
private fun AddressSteps(d: Diagnosis) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(d.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (d.ip == null) {
            Step(false, stringResource(R.string.step_name_unknown))
            return@Column
        }
        if (d.connect == null) {
            Step(false, stringResource(R.string.step_no_connection))
            val host = app.hussarr.net.Http.parseUrl(d.address)?.host.orEmpty()
            if (PhoneNetwork.isHomeAddress(host)) Hint(R.string.step_home_hint)
            return@Column
        }
        Step(true, stringResource(if (d.detour) R.string.step_connected_wifi else R.string.step_connected, d.connect))
        val error = d.result.exceptionOrNull()
        Step(error == null, if (error == null) stringResource(R.string.step_answer, d.total) else error.toUiText().text())
    }
}

@Composable
private fun Hint(text: Int) =
    Text(stringResource(text), Modifier.padding(start = 28.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Step(ok: Boolean, text: String) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(
            if (ok) R.drawable.ic_check else R.drawable.ic_close, null,
            Modifier.size(18.dp), if (ok) StatusColors.ok else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
