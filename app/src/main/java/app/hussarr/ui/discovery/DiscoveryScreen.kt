package app.hussarr.ui.discovery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.FoundService
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.SearchReport
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.icon
import app.hussarr.ui.settings.AddressTest
import app.hussarr.ui.settings.Credentials
import app.hussarr.ui.settings.TestResult
import app.hussarr.ui.settings.TestState
import app.hussarr.ui.theme.StatusColors

data class DiscoveryActions(
    val onClose: () -> Unit = {},
    val onType: (String) -> Unit = {},
    val onSearch: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onToggle: (FoundService) -> Unit = {},
    val onStart: () -> Unit = {},
    val onChange: (ServerConfig) -> Unit = {},
    val onConnect: () -> Unit = {},
    val onTrust: (AddressTest) -> Unit = {},
    val onSkip: () -> Unit = {},
    val onLeaveSetup: () -> Unit = {},
    val onAgain: () -> Unit = {},
)

@Composable
fun DiscoveryScreen(onClose: () -> Unit, vm: DiscoveryViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val phone by PhoneNetwork.state.collectAsStateWithLifecycle()
    DiscoveryContent(
        state, phone.home != null || state.demo,
        DiscoveryActions(
            { vm.stop(); vm.leaveSetup(); onClose() }, vm::type, vm::search, vm::stop, vm::toggle, vm::start, vm::change, vm::connect, vm::trust, vm::skip, vm::leaveSetup, vm::again,
        ),
    )
}

@Composable
fun DiscoveryContent(state: DiscoveryUiState, atHome: Boolean, actions: DiscoveryActions) {
    val setup = state.setup
    when {
        setup == null -> ListPage(state, atHome, actions)
        setup.finished -> DonePage(setup, actions)
        else -> key(setup.position) { SignInPage(setup, actions) }
    }
}

@Composable
private fun ListPage(state: DiscoveryUiState, atHome: Boolean, actions: DiscoveryActions) {
    val searching = state.progress != null
    BackHandler(onBack = actions.onClose)
    AppScaffold(stringResource(R.string.find_services), {}, onBack = actions.onClose) { padding ->
        Column(Modifier.padding(padding).imePadding().fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item("text") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.find_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!atHome) Note(stringResource(R.string.find_no_wifi))
                        OutlinedTextField(
                            state.address, actions.onType, Modifier.fillMaxWidth(), enabled = !searching, singleLine = true, isError = state.addressWrong,
                            label = { Text(stringResource(R.string.find_address)) }, placeholder = { Text("192.168.1.10") },
                            supportingText = { Text(stringResource(if (state.addressWrong) R.string.error_url else R.string.find_address_hint)) },
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                        )
                        if (searching) {
                            LinearProgressIndicator({ state.progress ?: 0f }, Modifier.fillMaxWidth(), drawStopIndicator = {})
                            OutlinedButton(actions.onStop, Modifier.fillMaxWidth()) { Text(stringResource(R.string.find_stop)) }
                        } else if (state.searched) {
                            OutlinedButton(actions.onSearch, Modifier.fillMaxWidth(), atHome || state.address.isNotBlank()) { Text(stringResource(R.string.find_again)) }
                        } else {
                            Button(actions.onSearch, Modifier.fillMaxWidth(), atHome || state.address.isNotBlank()) { Text(stringResource(R.string.find_start)) }
                        }
                        when {
                            state.new.isNotEmpty() -> Text(pluralStringResource(R.plurals.new_services_found, state.new.size, state.new.size), style = MaterialTheme.typography.titleMedium)
                            state.searched && !searching -> Note(stringResource(if (state.found.isEmpty()) R.string.find_nothing else R.string.find_nothing_new))
                        }
                    }
                }
                items(state.new, key = { "${it.type}${it.url}" }) { f -> FoundRow(f, known = false, f in state.doubles, f !in state.skipped) { actions.onToggle(f) } }
                if (state.known.isNotEmpty()) {
                    item("known") { Text(stringResource(R.string.already_added), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium) }
                    items(state.found.filter { it in state.known }, key = { "${it.type}${it.url}" }) { f -> FoundRow(f, known = true, double = false, chosen = false) {} }
                }
                if (!searching && state.report != null) item("report") { Report(state.report, state.containers) }
            }
            if (state.chosen.isNotEmpty()) {
                Button(actions.onStart, Modifier.fillMaxWidth().padding(16.dp)) { Text(pluralStringResource(R.plurals.set_up_services, state.chosen.size, state.chosen.size)) }
            }
        }
    }
}

/** Folded away; it helps to see why something is missing. */
@Composable
private fun Report(report: SearchReport, containers: Int?) {
    var open by rememberSaveable { mutableStateOf(false) }
    val phone by PhoneNetwork.state.collectAsStateWithLifecycle()
    Column {
        TextButton({ open = !open }) { Text(stringResource(if (open) R.string.find_details_hide else R.string.find_details)) }
        if (open) {
            val lines = listOfNotNull(
                stringResource(R.string.report_devices, report.devices),
                when (containers) { null -> null; -1 -> stringResource(R.string.report_unraid_silent); else -> stringResource(R.string.report_unraid, containers) },
                if (phone.vpn) stringResource(R.string.phone_vpn) else null,
                report.silent.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.report_silent, it.joinToString()) },
                report.unknown.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.report_unknown, it.joinToString()) },
            )
            Note(lines.joinToString("\n\n"))
        }
    }
}

@Composable
private fun Note(text: String) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FoundRow(f: FoundService, known: Boolean, double: Boolean, chosen: Boolean, onToggle: () -> Unit) {
    Surface(onToggle, Modifier.fillMaxWidth(), enabled = !known, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(f.type.icon, null, tint = if (known) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(f.type.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                    f.url.substringAfter("://"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (double) Text(stringResource(R.string.found_double, f.type.displayName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (known) AppIcon(R.drawable.ic_check, null, Modifier.padding(12.dp).size(24.dp), StatusColors.ok) else Checkbox(chosen, { onToggle() })
        }
    }
}

@Composable
private fun SignInPage(setup: Setup, actions: DiscoveryActions) {
    val draft = setup.draft
    val type = draft.serverType
    val filled = if (type.needsApiKey) draft.apiKey.isNotBlank() else type == ServerType.QBITTORRENT || draft.password.isNotBlank()
    BackHandler(onBack = actions.onLeaveSetup)
    AppScaffold(stringResource(R.string.step_of, setup.position + 1, setup.queue.size), {}, onBack = actions.onLeaveSetup) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(type.icon, null, Modifier.size(36.dp), MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(draft.displayName, style = MaterialTheme.typography.titleLarge)
                    Text(draft.baseUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Credentials(draft, true, actions.onChange)
            TestResult(setup.test, actions.onTrust)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(actions.onSkip, Modifier.weight(1f)) { Text(stringResource(R.string.skip)) }
                Button(actions.onConnect, Modifier.weight(1f), filled && setup.test != TestState.Running) { Text(stringResource(R.string.connect)) }
            }
        }
    }
}

@Composable
private fun DonePage(setup: Setup, actions: DiscoveryActions) {
    BackHandler(onBack = actions.onClose)
    AppScaffold(stringResource(R.string.find_services), {}, onBack = actions.onClose) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(pluralStringResource(R.plurals.services_added, setup.saved.size, setup.saved.size), style = MaterialTheme.typography.titleLarge)
            setup.saved.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(R.drawable.ic_check_circle, null, Modifier.size(20.dp), StatusColors.ok)
                    Spacer(Modifier.width(12.dp))
                    Text(s.displayName, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (setup.saved.any { it.serverType == ServerType.UNRAID }) {
                Note(stringResource(R.string.find_unraid_again))
                OutlinedButton(actions.onAgain, Modifier.fillMaxWidth()) { Text(stringResource(R.string.find_again)) }
            }
            Button(actions.onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.done)) }
        }
    }
}
