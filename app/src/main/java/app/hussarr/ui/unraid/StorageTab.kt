package app.hussarr.ui.unraid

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.DiskKind
import app.hussarr.net.ParityAction
import app.hussarr.net.ParityState
import app.hussarr.net.UnraidArray
import app.hussarr.net.UnraidDisk
import app.hussarr.net.UnraidParity
import app.hussarr.net.UnraidShare
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.SwitchRow
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.relativeTime
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

@Composable
internal fun StorageTab(array: UnraidArray, state: UnraidUiState, actions: UnraidActions) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.array.error?.let { item { ErrorBanner(it.text()) } }
        val busy = UnraidUiState.ARRAY in state.busy
        item("array") { ArrayPanel(array, busy, actions) }
        array.parity?.let { item("parity") { ParityPanel(it, array.started, busy, actions.onParity) } }
        DiskKind.entries.forEach { kind ->
            val disks = array.disks.filter { it.kind == kind }
            if (disks.isNotEmpty()) {
                item("disks-$kind") {
                    Column {
                        SectionHeader(stringResource(kind.label))
                        Panel {
                            disks.forEachIndexed { i, d ->
                                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                DiskRow(d)
                            }
                        }
                    }
                }
            }
        }
        val shares = state.shares.value.orEmpty()
        if (shares.isNotEmpty()) {
            item("shares-title") { SectionHeader(stringResource(R.string.shares)) }
            items(shares, key = { it.name }) { ShareRow(it, shares.maxOf { s -> s.usedBytes }) }
        }
    }
}

private val DiskKind.label: Int
    get() = when (this) {
        DiskKind.PARITY -> R.string.disks_parity
        DiskKind.DATA -> R.string.disks_data
        DiskKind.CACHE -> R.string.disks_cache
        DiskKind.BOOT -> R.string.disks_boot
    }

/** Colour of a fill level: disks close to full deserve attention. */
@Composable
internal fun levelColor(fraction: Float): Color = when {
    fraction > 0.95f -> MaterialTheme.colorScheme.error
    fraction > 0.88f -> StatusColors.warning
    else -> MaterialTheme.colorScheme.primary
}

@Composable
internal fun ArrayPanel(array: UnraidArray, busy: Boolean, actions: UnraidActions) {
    var confirm by remember { mutableStateOf(false) }
    val storage = array.storage
    Panel {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.array), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(
                when (storage.state) {
                    "STARTED" -> stringResource(R.string.array_started)
                    "STOPPED" -> stringResource(R.string.array_stopped)
                    else -> storage.state
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (array.started) StatusColors.ok else StatusColors.warning,
            )
        }
        if (storage.totalBytes > 0) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator({ storage.usedFraction }, Modifier.fillMaxWidth().height(8.dp), color = levelColor(storage.usedFraction), drawStopIndicator = {})
            Row(Modifier.padding(top = 8.dp)) {
                Text(
                    stringResource(R.string.storage_usage, formatBytes(storage.usedBytes, true), formatBytes(storage.totalBytes, true)),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("${(storage.usedFraction * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
            }
        }
        OutlinedButton({ confirm = true }, Modifier.align(Alignment.End).padding(top = 4.dp), !busy) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                AppIcon(R.drawable.ic_power, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (array.started) R.string.stop_array else R.string.start_array))
            }
        }
    }
    if (confirm) {
        ConfirmDialog(
            stringResource(if (array.started) R.string.stop_array_title else R.string.start_array_title),
            stringResource(if (array.started) R.string.stop_array_body else R.string.start_array_body),
            stringResource(if (array.started) R.string.stop_array else R.string.start_array),
            { confirm = false },
            dangerous = array.started,
        ) { actions.onArray(!array.started) }
    }
}

@Composable
private fun ParityPanel(parity: UnraidParity, arrayStarted: Boolean, busy: Boolean, onAction: (ParityAction) -> Unit) {
    var starting by remember { mutableStateOf(false) }
    var cancelling by remember { mutableStateOf(false) }
    val active = parity.state == ParityState.RUNNING || parity.state == ParityState.PAUSED
    Panel {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.parity_check), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            val (label, color) = when (parity.state) {
                ParityState.NEVER -> R.string.parity_never to MaterialTheme.colorScheme.onSurfaceVariant
                ParityState.RUNNING -> R.string.parity_running to MaterialTheme.colorScheme.primary
                ParityState.PAUSED -> R.string.paused to StatusColors.warning
                ParityState.COMPLETED -> R.string.state_completed to StatusColors.ok
                ParityState.CANCELLED -> R.string.parity_state_cancelled to StatusColors.warning
                ParityState.FAILED -> R.string.state_error to MaterialTheme.colorScheme.error
            }
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = color)
        }
        if (active) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator({ parity.progress / 100f }, Modifier.fillMaxWidth(), drawStopIndicator = {})
        }
        Text(
            listOfNotNull(
                "${parity.progress}%".takeIf { active },
                parity.speed.takeIf { active && it.isNotBlank() },
                relativeTime(parity.date).takeIf { !active && parity.date.isNotBlank() },
                stringResource(R.string.hours_minutes, parity.durationSeconds / 3600, parity.durationSeconds % 3600 / 60)
                    .takeIf { !active && parity.durationSeconds > 0 },
                stringResource(R.string.error_count, parity.errors).takeIf { parity.state != ParityState.NEVER },
            ).joinToString(" · "),
            Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = if (parity.errors > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.align(Alignment.End).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active) {
                OutlinedButton({ cancelling = true }, enabled = !busy) { Text(stringResource(R.string.abort)) }
                if (parity.state == ParityState.RUNNING) {
                    OutlinedButton({ onAction(ParityAction.PAUSE) }, enabled = !busy) { Text(stringResource(R.string.pause)) }
                } else {
                    OutlinedButton({ onAction(ParityAction.RESUME) }, enabled = !busy) { Text(stringResource(R.string.start)) }
                }
            } else {
                OutlinedButton({ starting = true }, enabled = !busy && arrayStarted) { Text(stringResource(R.string.start_check)) }
            }
        }
    }
    if (starting) {
        var correct by remember { mutableStateOf(false) }
        ConfirmDialog(
            stringResource(R.string.parity_start_title),
            stringResource(R.string.parity_start_body),
            stringResource(R.string.start_check),
            { starting = false },
            dangerous = false,
            extra = { SwitchRow(stringResource(R.string.parity_correct), correct, { correct = it }, Modifier.padding(top = 8.dp), stringResource(R.string.parity_correct_body)) },
        ) { onAction(if (correct) ParityAction.CORRECT else ParityAction.CHECK) }
    }
    if (cancelling) {
        ConfirmDialog(stringResource(R.string.parity_cancel_title), stringResource(R.string.parity_cancel_body), stringResource(R.string.abort), { cancelling = false }) {
            onAction(ParityAction.CANCEL)
        }
    }
}

@Composable
private fun DiskRow(disk: UnraidDisk) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(
                if (disk.healthy) R.drawable.ic_hard_drive else R.drawable.ic_error,
                null,
                Modifier.size(20.dp),
                if (disk.healthy) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(disk.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    listOf(disk.device, disk.fsType, formatBytes(disk.sizeBytes, true)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                when {
                    !disk.spinning -> stringResource(R.string.disk_sleeping)
                    disk.celsius != null -> "${disk.celsius} °C"
                    else -> ""
                },
                style = MaterialTheme.typography.labelLarge,
                color = if ((disk.celsius ?: 0) >= 50) StatusColors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (disk.fsBytes > 0) {
            LinearProgressIndicator({ disk.usedFraction }, Modifier.fillMaxWidth().padding(top = 8.dp), color = levelColor(disk.usedFraction), drawStopIndicator = {})
            Text(
                "${stringResource(R.string.storage_usage, formatBytes(disk.usedBytes, true), formatBytes(disk.fsBytes, true))} · ${(disk.usedFraction * 100).toInt()}%",
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!disk.healthy) {
            Text(
                listOfNotNull(
                    disk.status.takeIf { it != "DISK_OK" }?.let { stringResource(diskStatus(it)) },
                    disk.errors.takeIf { it > 0 }?.let { stringResource(R.string.error_count, it) },
                ).joinToString(" · "),
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun diskStatus(raw: String): Int = when (raw) {
    "DISK_NP_MISSING" -> R.string.disk_missing
    "DISK_DSBL", "DISK_DSBL_NEW" -> R.string.disk_disabled
    "DISK_NEW" -> R.string.disk_new
    "DISK_WRONG" -> R.string.disk_wrong
    else -> R.string.disk_invalid
}

@Composable
private fun ShareRow(share: UnraidShare, largest: Long) {
    Panel {
        Row(Modifier.padding(top = 2.dp)) {
            Column(Modifier.weight(1f)) {
                Text(share.name, style = MaterialTheme.typography.titleSmall)
                if (share.comment.isNotBlank()) {
                    Text(share.comment, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(formatBytes(share.usedBytes, true), style = MaterialTheme.typography.bodyMedium)
        }
        LinearProgressIndicator(
            { if (largest > 0) (share.usedBytes.toDouble() / largest).toFloat() else 0f },
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            drawStopIndicator = {},
        )
    }
}
