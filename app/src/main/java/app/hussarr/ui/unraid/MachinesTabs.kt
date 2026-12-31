package app.hussarr.ui.unraid

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.ContainerAction
import app.hussarr.net.RunState
import app.hussarr.net.UnraidContainer
import app.hussarr.net.UnraidVm
import app.hussarr.net.VmAction
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors
import coil.compose.AsyncImage

@Composable
internal fun DockerTab(containers: List<UnraidContainer>, state: UnraidUiState, actions: UnraidActions) {
    if (containers.isEmpty()) return EmptyState(R.drawable.ic_dns, stringResource(R.string.no_containers))
    var query by rememberSaveable { mutableStateOf("") }
    var updating by remember { mutableStateOf(false) }
    val shown = containers.filter { it.name.contains(query.trim(), ignoreCase = true) }.sortedBy { it.state != RunState.RUNNING }
    val updates = containers.count { it.updateAvailable }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.containers.error?.let { item { ErrorBanner(it.text()) } }
        item("filter") {
            Column {
                OutlinedTextField(
                    query,
                    { query = it },
                    Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.find_container)) },
                    leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.running_count, containers.count { it.state == RunState.RUNNING }, containers.size),
                        Modifier.weight(1f).padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (updates > 0) {
                        TextButton({ updating = true }, enabled = UnraidUiState.ALL !in state.busy) {
                            Text(stringResource(if (UnraidUiState.ALL in state.busy) R.string.updating else R.string.update_all, updates))
                        }
                    }
                }
            }
        }
        items(shown, key = { it.id }) { c ->
            ContainerCard(c, c.id in state.busy || (UnraidUiState.ALL in state.busy && c.updateAvailable), actions)
        }
    }
    if (updating) {
        ConfirmDialog(
            stringResource(R.string.update_all, updates),
            stringResource(R.string.update_all_body),
            stringResource(R.string.update),
            { updating = false },
            dangerous = false,
            onConfirm = actions.onUpdateAll,
        )
    }
}

@Composable
private fun ContainerCard(c: UnraidContainer, busy: Boolean, actions: UnraidActions) {
    val uris = LocalUriHandler.current
    var asking by remember { mutableStateOf<ContainerAction?>(null) }
    MachineCard(
        title = c.name,
        subtitle = c.status.ifBlank { c.image },
        state = c.state,
        busy = busy,
        icon = {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                AppIcon(R.drawable.ic_dns, null, tint = MaterialTheme.colorScheme.outline)
                AsyncImage(c.icon.ifBlank { null }, null, Modifier.size(36.dp))
            }
        },
        tags = { if (c.updateAvailable) Tag(stringResource(R.string.update_available), color = MaterialTheme.colorScheme.primary) },
        onToggle = {
            when (c.state) {
                RunState.STOPPED -> actions.onContainer(ContainerAction.START, c)
                RunState.PAUSED -> actions.onContainer(ContainerAction.RESUME, c)
                RunState.RUNNING -> asking = ContainerAction.STOP
            }
        },
    ) { close ->
        if (c.webUi.isNotBlank() && c.state == RunState.RUNNING) {
            MachineItem(R.drawable.ic_open_in_new, R.string.web_interface, close) { runCatching { uris.openUri(c.webUi) } }
        }
        MachineItem(R.drawable.ic_terminal, R.string.log, close) { actions.onLog(c) }
        if (c.state == RunState.RUNNING) {
            MachineItem(R.drawable.ic_restart, R.string.restart, close) { asking = ContainerAction.RESTART }
            MachineItem(R.drawable.ic_pause, R.string.pause, close) { asking = ContainerAction.PAUSE }
        }
        MachineItem(R.drawable.ic_update, R.string.update, close) { asking = ContainerAction.UPDATE }
    }
    asking?.let { action ->
        val (title, label) = when (action) {
            ContainerAction.RESTART -> R.string.restart_title to R.string.restart
            ContainerAction.PAUSE -> R.string.pause_title to R.string.pause
            ContainerAction.UPDATE -> R.string.update_title to R.string.update
            else -> R.string.stop_title to R.string.stop
        }
        val body = if (action == ContainerAction.UPDATE) R.string.update_container_body else R.string.interrupt_body
        ConfirmDialog(stringResource(title, c.name), stringResource(body), stringResource(label), { asking = null }, dangerous = action != ContainerAction.UPDATE) { actions.onContainer(action, c) }
    }
}

@Composable
internal fun VmTab(vms: List<UnraidVm>, state: UnraidUiState, actions: UnraidActions) {
    if (vms.isEmpty()) return EmptyState(R.drawable.ic_computer, stringResource(R.string.no_vms))
    var forcing by remember { mutableStateOf<UnraidVm?>(null) }
    var asking by remember { mutableStateOf<Pair<VmAction, UnraidVm>?>(null) }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.vms.error?.let { item { ErrorBanner(it.text()) } }
        items(vms, key = { it.id }) { vm ->
            MachineCard(
                title = vm.name,
                subtitle = "",
                state = vm.state,
                busy = vm.id in state.busy,
                icon = { AppIcon(R.drawable.ic_computer, null, Modifier.size(28.dp), MaterialTheme.colorScheme.onSurfaceVariant) },
                onToggle = {
                    when (vm.state) {
                        RunState.STOPPED -> actions.onVm(VmAction.START, vm)
                        RunState.PAUSED -> actions.onVm(VmAction.RESUME, vm)
                        RunState.RUNNING -> asking = VmAction.STOP to vm
                    }
                },
                menu = if (vm.state == RunState.STOPPED) {
                    null
                } else {
                    { close ->
                        if (vm.state == RunState.RUNNING) {
                            MachineItem(R.drawable.ic_restart, R.string.restart, close) { asking = VmAction.REBOOT to vm }
                            MachineItem(R.drawable.ic_pause, R.string.pause, close) { asking = VmAction.PAUSE to vm }
                        }
                        MachineItem(R.drawable.ic_power, R.string.force_stop, close) { forcing = vm }
                    }
                },
            )
        }
    }
    asking?.let { (action, vm) ->
        val (title, label) = when (action) {
            VmAction.REBOOT -> R.string.restart_title to R.string.restart
            VmAction.PAUSE -> R.string.pause_title to R.string.pause
            else -> R.string.stop_title to R.string.stop
        }
        ConfirmDialog(stringResource(title, vm.name), stringResource(R.string.interrupt_body), stringResource(label), { asking = null }) { actions.onVm(action, vm) }
    }
    forcing?.let { vm ->
        ConfirmDialog(
            stringResource(R.string.force_stop_title, vm.name), stringResource(R.string.force_stop_body), stringResource(R.string.force_stop), { forcing = null },
        ) { actions.onVm(VmAction.FORCE_STOP, vm) }
    }
}

@Composable
internal fun MachineItem(@DrawableRes icon: Int, label: Int, close: () -> Unit, onClick: () -> Unit) =
    DropdownMenuItem({ Text(stringResource(label)) }, { close(); onClick() }, leadingIcon = { AppIcon(icon, null) })

/** A container or a virtual machine: state, one button for the obvious action, a menu for the rest. */
@Composable
internal fun MachineCard(
    title: String,
    subtitle: String,
    state: RunState,
    busy: Boolean,
    icon: @Composable () -> Unit,
    /** Null while nothing can be done with it. */
    onToggle: (() -> Unit)?,
    tags: @Composable () -> Unit = {},
    menu: (@Composable (close: () -> Unit) -> Unit)?,
) {
    var open by remember { mutableStateOf(false) }
    val (label, color) = when (state) {
        RunState.RUNNING -> R.string.running to StatusColors.ok
        RunState.PAUSED -> R.string.paused to StatusColors.warning
        RunState.STOPPED -> R.string.state_stopped to MaterialTheme.colorScheme.outline
    }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(color, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        subtitle.ifBlank { stringResource(label) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                tags()
            }
            if (busy) {
                CircularProgressIndicator(Modifier.padding(14.dp).size(20.dp), strokeWidth = 2.dp)
            } else if (onToggle != null) {
                val running = state == RunState.RUNNING
                ActionIcon(if (running) R.drawable.ic_stop else R.drawable.ic_play_arrow, stringResource(if (running) R.string.stop else R.string.start_machine), onToggle)
                if (menu != null) {
                    Box {
                        ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { open = true })
                        DropdownMenu(open, { open = false }) { menu { open = false } }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LogPage(log: ContainerLog, actions: UnraidActions) {
    BackHandler(onBack = actions.onCloseLog)
    AppScaffold(
        log.container.name,
        {},
        onBack = actions.onCloseLog,
        actions = { ActionIcon(R.drawable.ic_refresh, stringResource(R.string.refresh), { actions.onLog(log.container) }) },
    ) { padding ->
        when {
            log.error != null -> EmptyState(R.drawable.ic_error, stringResource(R.string.load_failed), Modifier.padding(padding), log.error.text())
            log.lines == null -> Loading(stringResource(R.string.loading), Modifier.padding(padding))
            log.lines.isEmpty() -> EmptyState(R.drawable.ic_terminal, stringResource(R.string.log_empty), Modifier.padding(padding))
            else -> {
                val list = rememberLazyListState()
                // The newest lines are at the end, and usually the ones that matter.
                LaunchedEffect(log.lines) { list.scrollToItem(log.lines.lastIndex) }
                SelectionContainer(Modifier.padding(padding)) {
                    LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                        items(log.lines) {
                            Text(it, Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}
