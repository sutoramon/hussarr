package app.hussarr.ui.unraid

import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.UnraidLoad
import app.hussarr.net.UnraidNotice
import app.hussarr.net.UnraidSystem
import app.hussarr.net.UnraidUps
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.FactRow
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.formatSpeed
import app.hussarr.ui.common.relativeTime
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors
import java.time.Duration
import java.time.Instant

@Composable
internal fun OverviewTab(state: UnraidUiState, actions: UnraidActions) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Everything fails alike when the server is gone, so one message is enough.
        (state.load.error ?: state.system.error ?: state.array.error)?.let { item("error") { ErrorBanner(it.text()) } }
        item("load") { LoadTiles(state) }
        state.array.value?.let { array ->
            item("array") { ArrayPanel(array, UnraidUiState.ARRAY in state.busy, actions) }
        }
        state.ups.value?.let { list -> items(list) { UpsPanel(it) } }
        val notices = state.notices.value.orEmpty()
        if (notices.isNotEmpty()) {
            item("notices-title") {
                SectionHeader(stringResource(R.string.notifications), action = stringResource(R.string.dismiss_all), onAction = actions.onArchiveAll)
            }
            items(notices, key = { it.id }) { NoticeCard(it, it.id in state.busy) { actions.onArchive(it) } }
        }
        state.system.value?.let { item("system") { SystemPanel(it) } }
    }
}

@Composable
private fun LoadTiles(state: UnraidUiState) {
    val load = state.load.value
    val unknown = "–"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LoadTile(
                R.drawable.ic_memory, stringResource(R.string.processor), load?.cpuPercent?.let { "${it.toInt()}%" } ?: unknown,
                "", state.trend.map { it.cpuPercent ?: 0f }, 100f, Modifier.weight(1f),
            )
            LoadTile(
                R.drawable.ic_storage, stringResource(R.string.memory), load?.memoryPercent?.let { "${it.toInt()}%" } ?: unknown,
                load.memoryText(), state.trend.map { it.memoryPercent ?: 0f }, 100f, Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val down = state.trend.map { it.network?.down?.toFloat() ?: 0f }
            LoadTile(
                R.drawable.ic_lan, stringResource(R.string.network), load?.network?.let { "↓ ${formatSpeed(it.down)}" } ?: unknown,
                load?.network?.up?.let { "↑ ${formatSpeed(it)}" }.orEmpty(), down, (down.maxOrNull() ?: 0f).coerceAtLeast(1f), Modifier.weight(1f),
            )
            val heat = state.trend.map { it.hottestCelsius ?: 0f }
            LoadTile(
                R.drawable.ic_thermostat, stringResource(R.string.temperature), load?.hottestCelsius?.let { "${it.toInt()} °C" } ?: unknown,
                load?.hottestName.orEmpty(), heat, 100f, Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun UnraidLoad?.memoryText(): String =
    if (this == null || memoryTotal == 0L) "" else "${formatBytes(memoryUsed)} / ${formatBytes(memoryTotal)}"

@Composable
private fun LoadTile(icon: Int, label: String, value: String, note: String, trend: List<Float>, max: Float, modifier: Modifier) {
    Surface(modifier, MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(icon, null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            Trend(trend, max, MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().height(32.dp))
        }
    }
}

/** The last few minutes as a line; decoration for the number above it. */
@Composable
private fun Trend(values: List<Float>, max: Float, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val step = size.width / (values.size - 1)
        fun point(i: Int) = Offset(i * step, size.height * (1 - (values[i] / max).coerceIn(0f, 1f)))
        val line = Path().apply {
            moveTo(0f, point(0).y)
            for (i in 1..values.lastIndex) lineTo(point(i).x, point(i).y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, color.copy(alpha = 0.15f))
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun UpsPanel(ups: UnraidUps) {
    Panel {
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_battery, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(ups.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    listOf(ups.status, stringResource(R.string.ups_load, ups.loadPercent), stringResource(R.string.minutes, ups.runtimeSeconds / 60))
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(
                    { ups.charge / 100f },
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    color = if (ups.charge < 30) MaterialTheme.colorScheme.error else StatusColors.ok,
                    drawStopIndicator = {},
                )
            }
            Spacer(Modifier.width(12.dp))
            Text("${ups.charge}%", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun NoticeCard(notice: UnraidNotice, busy: Boolean, onDismiss: () -> Unit) {
    val (icon, color) = when (notice.severity) {
        UnraidNotice.Severity.ALERT -> R.drawable.ic_error to MaterialTheme.colorScheme.error
        UnraidNotice.Severity.WARNING -> R.drawable.ic_warning to StatusColors.warning
        UnraidNotice.Severity.INFO -> R.drawable.ic_check_circle to MaterialTheme.colorScheme.tertiary
    }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp, end = 4.dp)) {
            AppIcon(icon, null, Modifier.padding(top = 4.dp).size(20.dp), color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                Text(notice.title, style = MaterialTheme.typography.titleSmall)
                Text(notice.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (notice.time.isNotBlank()) {
                    Text(relativeTime(notice.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            if (!busy) ActionIcon(R.drawable.ic_close, stringResource(R.string.dismiss), onDismiss)
        }
    }
}

@Composable
private fun SystemPanel(system: UnraidSystem) {
    Column {
        SectionHeader(stringResource(R.string.system))
        Panel {
            FactRow(stringResource(R.string.field_name_short), system.hostname)
            FactRow("Unraid", system.version)
            FactRow(stringResource(R.string.running_for), system.bootedAt?.let { runningFor(it) }.orEmpty())
            FactRow(
                stringResource(R.string.processor),
                listOf(system.cpu, if (system.cores > 0) stringResource(R.string.cores_threads, system.cores, system.threads) else "")
                    .filter { it.isNotBlank() }.joinToString("\n"),
            )
            FactRow(stringResource(R.string.board), system.board)
            FactRow("Kernel", system.kernel)
            FactRow("API", system.apiVersion)
        }
    }
}

@Composable
internal fun runningFor(since: Instant): String {
    val time = Duration.between(since, Instant.now())
    return if (time.toDays() > 0) {
        stringResource(R.string.days_hours, time.toDays(), time.toHours() % 24)
    } else {
        stringResource(R.string.hours_minutes, time.toHours(), time.toMinutes() % 60)
    }
}
