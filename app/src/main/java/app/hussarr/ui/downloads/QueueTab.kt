package app.hussarr.ui.downloads

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.QueueState
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.SwitchRow
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.icon
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

/** What Sonarr and Radarr are waiting for, with the reason when something is stuck. */
@Composable
internal fun QueueTab(state: DownloadsUiState, actions: DownloadsActions) {
    var removing by remember { mutableStateOf<QueueItem?>(null) }
    when {
        state.queue == null && state.queueError != null -> EmptyState(
            R.drawable.ic_error,
            stringResource(R.string.load_failed),
            body = state.queueError.text(),
            action = stringResource(R.string.retry),
            onAction = actions.onRetry,
        )
        state.queue == null -> Loading(stringResource(R.string.loading_queue))
        state.queue.isEmpty() && state.queueError == null ->
            EmptyState(R.drawable.ic_check_circle, stringResource(R.string.queue_empty), body = stringResource(R.string.queue_empty_body))
        else -> LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.queueError?.let { item { ErrorBanner(it.text()) } }
            items(state.queue, key = { "${it.server.id}/${it.entry.id}" }) { QueueCard(it) { removing = it } }
        }
    }
    removing?.let { item ->
        RemoveDialog(item, { removing = null }) { blocklist ->
            removing = null
            actions.onRemove(item, blocklist)
        }
    }
}

@Composable
private fun QueueCard(item: QueueItem, onRemove: () -> Unit) {
    val entry = item.entry
    val (label, color) = when (entry.state) {
        QueueState.PROBLEM -> R.string.queue_problem to MaterialTheme.colorScheme.error
        QueueState.IMPORTING -> R.string.queue_importing to MaterialTheme.colorScheme.tertiary
        QueueState.DOWNLOADING -> R.string.state_downloading to MaterialTheme.colorScheme.primary
        QueueState.WAITING -> R.string.state_queued to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(item.server.serverType.icon, item.server.displayName, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(
                    entry.media.ifBlank { stringResource(R.string.queue_unknown) },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                entry.title,
                Modifier.padding(top = 4.dp, end = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator({ entry.progress }, Modifier.fillMaxWidth().padding(end = 8.dp), color = color, drawStopIndicator = {})
            entry.messages.take(3).forEach {
                Text(it, Modifier.padding(top = 8.dp, end = 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${stringResource(label)} · ${(entry.progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = color)
                    Text(
                        listOf(formatBytes(entry.size), entry.client).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ActionIcon(R.drawable.ic_delete, stringResource(R.string.queue_remove), onRemove)
            }
        }
    }
}

@Composable
private fun RemoveDialog(item: QueueItem, onDismiss: () -> Unit, onRemove: (Boolean) -> Unit) {
    // A stuck release is usually bad, so suggest looking for another one.
    var blocklist by remember { mutableStateOf(item.entry.state == QueueState.PROBLEM) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.queue_remove_title)) },
        text = {
            Column {
                Text(stringResource(R.string.queue_remove_body))
                Spacer(Modifier.height(8.dp))
                SwitchRow(stringResource(R.string.queue_blocklist), blocklist, { blocklist = it })
            }
        },
        confirmButton = {
            TextButton({ onRemove(blocklist) }) { Text(stringResource(R.string.queue_remove), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
