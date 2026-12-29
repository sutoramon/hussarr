package app.hussarr.ui.unraid

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.ContainerAction
import app.hussarr.net.ParityAction
import app.hussarr.net.UnraidContainer
import app.hussarr.net.UnraidNotice
import app.hussarr.net.UnraidVm
import app.hussarr.net.VmAction
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.ServerPicker
import app.hussarr.ui.common.text

data class UnraidActions(
    val onMenu: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onTab: (UnraidTab) -> Unit = {},
    val onContainer: (ContainerAction, UnraidContainer) -> Unit = { _, _ -> },
    val onUpdateAll: () -> Unit = {},
    val onLog: (UnraidContainer) -> Unit = {},
    val onCloseLog: () -> Unit = {},
    val onVm: (VmAction, UnraidVm) -> Unit = { _, _ -> },
    val onParity: (ParityAction) -> Unit = {},
    val onArray: (Boolean) -> Unit = {},
    val onArchive: (UnraidNotice) -> Unit = {},
    val onArchiveAll: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun UnraidScreen(onMenu: () -> Unit, vm: UnraidViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.poll() } }
    UnraidContent(
        state,
        UnraidActions(
            onMenu, vm::selectServer, vm::setTab,
            onContainer = { action, container -> vm.run(action, container) },
            onUpdateAll = vm::updateAll,
            onLog = vm::openLog,
            onCloseLog = { vm.closeLog() },
            onVm = { action, machine -> vm.run(action, machine) },
            onParity = { vm.run(it) },
            onArray = vm::setArrayStarted,
            onArchive = vm::archive,
            onArchiveAll = vm::archiveAll,
            onMessageShown = { vm.messageShown() },
        ),
    )
}

@Composable
fun UnraidContent(state: UnraidUiState, actions: UnraidActions) {
    if (state.log != null) return LogPage(state.log, actions)
    AppScaffold(
        state.server?.displayName ?: "Unraid",
        actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        subtitle = { ServerPicker(state.servers, state.server, actions.onSelectServer) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            PrimaryScrollableTabRow(state.tab.ordinal, containerColor = MaterialTheme.colorScheme.background, edgePadding = 8.dp) {
                UnraidTab.entries.forEach { tab ->
                    val label = when (tab) {
                        UnraidTab.OVERVIEW -> R.string.tab_overview
                        UnraidTab.STORAGE -> R.string.storage
                        UnraidTab.DOCKER -> R.string.tab_docker
                        UnraidTab.VMS -> R.string.tab_vms
                    }
                    Tab(
                        tab == state.tab,
                        { actions.onTab(tab) },
                        text = { Text(stringResource(label)) },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when (state.tab) {
                UnraidTab.OVERVIEW -> OverviewTab(state, actions)
                UnraidTab.STORAGE -> PartView(state.array) { StorageTab(it, state, actions) }
                UnraidTab.DOCKER -> PartView(state.containers) { DockerTab(it, state, actions) }
                UnraidTab.VMS -> PartView(state.vms) { VmTab(it, state, actions) }
            }
        }
    }
}

/** Loading, failed, or the content. */
@Composable
private fun <T : Any> PartView(part: Part<T>, content: @Composable (T) -> Unit) {
    when {
        part.value != null -> content(part.value)
        part.error != null -> EmptyState(R.drawable.ic_error, stringResource(R.string.load_failed), Modifier.fillMaxSize(), part.error.text())
        else -> Loading(stringResource(R.string.loading))
    }
}
