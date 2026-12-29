package app.hussarr.ui.downloads

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.Shared
import app.hussarr.data.ServerConfig
import app.hussarr.net.DownloadJob
import app.hussarr.net.JobState
import app.hussarr.net.SpeedLimits
import app.hussarr.net.Speeds
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.ServerPicker
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.formatEta
import app.hussarr.ui.common.formatSpeed
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

data class DownloadsActions(
    val onMenu: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onFilter: (DownloadsFilter) -> Unit = {},
    val onStop: (DownloadJob) -> Unit = {},
    val onStart: (DownloadJob) -> Unit = {},
    val onDelete: (DownloadJob, Boolean) -> Unit = { _, _ -> },
    val onRemove: (QueueItem, Boolean) -> Unit = { _, _ -> },
    val onMessageShown: () -> Unit = {},
    val onStartAdding: () -> Unit = {},
    val onCancelAdd: () -> Unit = {},
    val onAdd: (NewDownload) -> Unit = {},
    val onCategory: (DownloadJob, String) -> Unit = { _, _ -> },
    val onLimits: (SpeedLimits) -> Unit = {},
)

@Composable
fun DownloadsScreen(
    onMenu: () -> Unit,
    onOpenSettings: () -> Unit,
    showQueue: Boolean = false,
    shared: Shared? = null,
    onSharedTaken: () -> Unit = {},
    vm: DownloadsViewModel = viewModel(),
) {
    LaunchedEffect(shared) {
        if (shared == null) return@LaunchedEffect
        val file = shared.files.firstOrNull()
        if (file != null) vm.startAdding(file) else vm.startAdding(shared.link.orEmpty())
        onSharedTaken()
    }

    val state by vm.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    // Polling stops as soon as the app goes to the background.
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.poll() } }
    DownloadsContent(
        state,
        DownloadsActions(
            onMenu, onOpenSettings, vm::selectServer, vm::refresh, vm::setFilter, vm::stop, vm::start, vm::delete,
            vm::removeFromQueue, vm::messageShown, vm::startAdding, vm::cancelAdding, vm::add, vm::setCategory, vm::setLimits,
        ),
        showQueue,
    )
}

@Composable
fun DownloadsContent(state: DownloadsUiState, actions: DownloadsActions, showQueue: Boolean = false) {
    var queueTab by rememberSaveable { mutableStateOf(showQueue) }
    val hasClient = state.server != null
    val hasQueue = state.managers.isNotEmpty()
    val onQueue = hasQueue && (queueTab || !hasClient)
    var limiting by remember { mutableStateOf(false) }
    if (limiting) state.limits?.let { LimitDialog(it, { limiting = false }, actions.onLimits) }
    if (hasClient) state.adding?.let { AddDialog(state, it, actions) }
    AppScaffold(
        stringResource(R.string.nav_downloads),
        actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        subtitle = { if (!onQueue) ServerPicker(state.servers.orEmpty(), state.server, actions.onSelectServer) },
        actions = {
            if (!onQueue && state.limits != null) ActionIcon(R.drawable.ic_speed, stringResource(R.string.speed_limit), { limiting = true })
        },
        floatingActionButton = {
            if (hasClient && !onQueue) {
                FloatingActionButton(actions.onStartAdding) { AppIcon(R.drawable.ic_add, stringResource(R.string.add_download)) }
            }
        },
    ) { padding ->
        if (state.servers == null) return@AppScaffold
        if (!hasClient && !hasQueue) {
            EmptyState(
                R.drawable.ic_download,
                stringResource(R.string.no_client_title),
                Modifier.padding(padding),
                stringResource(R.string.no_client_body),
                stringResource(R.string.add_server),
                actions.onOpenSettings,
            )
            return@AppScaffold
        }
        Column(Modifier.padding(padding)) {
            if (hasClient && hasQueue) {
                PrimaryTabRow(if (onQueue) 1 else 0, containerColor = MaterialTheme.colorScheme.background) {
                    val idle = MaterialTheme.colorScheme.onSurfaceVariant
                    Tab(!onQueue, { queueTab = false }, unselectedContentColor = idle, text = { Text(state.server?.displayName.orEmpty(), maxLines = 1) })
                    Tab(onQueue, { queueTab = true }, unselectedContentColor = idle, text = { QueueTabLabel(state.problems) })
                }
            }
            if (onQueue) QueueTab(state, actions) else JobsTab(state, actions)
        }
    }
}

@Composable
private fun QueueTabLabel(problems: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.queue), maxLines = 1)
        if (problems > 0) {
            Spacer(Modifier.width(8.dp))
            Badge(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) { Text("$problems") }
        }
    }
}

@Composable
private fun JobsTab(state: DownloadsUiState, actions: DownloadsActions) {
    var deleting by remember { mutableStateOf<DownloadJob?>(null) }
    var sorting by remember { mutableStateOf<DownloadJob?>(null) }
    when {
        state.jobs == null && state.error != null -> EmptyState(
            R.drawable.ic_error,
            stringResource(R.string.load_failed),
            body = state.error.text(),
            action = stringResource(R.string.retry),
            onAction = actions.onRetry,
        )
        state.jobs == null -> Loading(stringResource(R.string.loading_downloads))
        else -> Column {
            Spacer(Modifier.height(12.dp))
            state.speeds?.let { Speeds(it, state.limits) }
            Filters(state.filter, actions.onFilter)
            state.error?.let { ErrorBanner(it.text(), Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            val shown = state.shown
            if (shown.isEmpty()) {
                EmptyState(
                    R.drawable.ic_download,
                    stringResource(if (state.jobs.isEmpty()) R.string.no_downloads else R.string.nothing_matches),
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(shown, key = { it.id }) { t ->
                        JobCard(t, { sorting = t }.takeIf { state.categories.isNotEmpty() }, { if (t.stopped) actions.onStart(t) else actions.onStop(t) }, { deleting = t })
                    }
                }
            }
        }
    }
    sorting?.let { t ->
        CategoryDialog(t, state.categories, { sorting = null }) {
            sorting = null
            actions.onCategory(t, it)
        }
    }
    deleting?.let { t ->
        DeleteDialog(t, { deleting = null }) { files ->
            deleting = null
            actions.onDelete(t, files)
        }
    }
}

@Composable
private fun Speeds(speeds: Speeds, limits: SpeedLimits?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SpeedTile(R.drawable.ic_download, R.string.download_speed, speeds.down, limits?.down, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
        speeds.up?.let { SpeedTile(R.drawable.ic_upload, R.string.upload_speed, it, limits?.up, StatusColors.ok, Modifier.weight(1f)) }
    }
}

@Composable
private fun SpeedTile(icon: Int, @StringRes label: Int, speed: Long, limit: Long?, tint: Color, modifier: Modifier) {
    Surface(modifier, MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon, null, Modifier.size(22.dp), tint)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(formatSpeed(speed), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (limit != null && limit > 0) stringResource(R.string.at_most, formatSpeed(limit)) else stringResource(label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Filters(selected: DownloadsFilter, onSelect: (DownloadsFilter) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DownloadsFilter.entries.forEach { f ->
            val label = when (f) {
                DownloadsFilter.ALL -> R.string.filter_all
                DownloadsFilter.DOWNLOADING -> R.string.filter_downloading
                DownloadsFilter.FINISHED -> R.string.filter_finished
                DownloadsFilter.STOPPED -> R.string.filter_stopped
            }
            FilterChip(selected == f, { onSelect(f) }, { Text(stringResource(label)) })
        }
    }
}

@Composable
private fun JobCard(t: DownloadJob, onCategory: (() -> Unit)?, onToggle: () -> Unit, onDelete: () -> Unit) {
    val (label, color) = stateLabel(t.state)
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 6.dp)) {
            Text(t.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (onCategory != null) {
                Box(Modifier.padding(top = 6.dp).clickable(onClickLabel = stringResource(R.string.category), onClick = onCategory)) {
                    Tag(t.category.ifEmpty { stringResource(R.string.no_category) })
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator({ t.progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = color, drawStopIndicator = {})
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        listOfNotNull(
                            stringResource(label),
                            "${(t.progress * 100).toInt()}%",
                            if (t.finished || t.stopped) null else formatEta(t.etaSeconds),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = color,
                    )
                    Text(
                        listOfNotNull(
                            formatBytes(t.size),
                            t.downSpeed.takeIf { it > 0 }?.let { "↓ ${formatSpeed(it)}" },
                            t.upSpeed.takeIf { it > 0 }?.let { "↑ ${formatSpeed(it)}" },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (t.stopped) {
                    ActionIcon(R.drawable.ic_play_arrow, stringResource(R.string.start), onToggle)
                } else {
                    ActionIcon(R.drawable.ic_pause, stringResource(R.string.stop), onToggle)
                }
                ActionIcon(R.drawable.ic_delete, stringResource(R.string.delete), onDelete)
            }
        }
    }
}

@Composable
private fun stateLabel(state: JobState): Pair<Int, Color> = when (state) {
    JobState.DOWNLOADING -> R.string.state_downloading to MaterialTheme.colorScheme.primary
    JobState.SEEDING -> R.string.state_seeding to StatusColors.ok
    JobState.COMPLETED -> R.string.state_completed to StatusColors.ok
    JobState.STALLED -> R.string.state_stalled to StatusColors.warning
    JobState.CHECKING -> R.string.state_checking to MaterialTheme.colorScheme.tertiary
    JobState.ERROR -> R.string.state_error to MaterialTheme.colorScheme.error
    JobState.QUEUED -> R.string.state_queued to MaterialTheme.colorScheme.onSurfaceVariant
    JobState.STOPPED -> R.string.state_stopped to MaterialTheme.colorScheme.onSurfaceVariant
    JobState.UNKNOWN -> R.string.state_unknown to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun DeleteDialog(t: DownloadJob, onDismiss: () -> Unit, onDelete: (Boolean) -> Unit) {
    var files by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_job_title)) },
        text = {
            Column {
                Text(t.name)
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().toggleable(files, role = Role.Checkbox) { files = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(files, null)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.delete_files_too))
                }
            }
        },
        confirmButton = {
            TextButton({ onDelete(files) }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
