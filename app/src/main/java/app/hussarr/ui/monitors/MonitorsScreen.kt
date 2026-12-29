package app.hussarr.ui.monitors

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.KumaClient
import app.hussarr.net.Monitor
import app.hussarr.net.MonitorState
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.PageState
import app.hussarr.ui.common.PollWhileShown
import app.hussarr.ui.common.ServerPage
import app.hussarr.ui.common.ServerPageViewModel
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

class MonitorsViewModel(app: Application) : ServerPageViewModel<List<Monitor>>(app, setOf(ServerType.UPTIME_KUMA)) {
    override fun load(server: ServerConfig) = KumaClient(server).monitors()
}

@Composable
fun MonitorsScreen(onMenu: () -> Unit, vm: MonitorsViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    PollWhileShown(vm, 20)
    MonitorsContent(state, PageActions(onMenu, vm::selectServer, vm::refresh, vm::messageShown))
}

@Composable
fun MonitorsContent(state: PageState<List<Monitor>>, actions: PageActions) {
    ServerPage(stringResource(R.string.nav_monitors), state, actions) { monitors ->
        if (monitors.isEmpty()) return@ServerPage EmptyState(R.drawable.ic_monitoring, stringResource(R.string.no_monitors))
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.error?.let { item { ErrorBanner(it.text()) } }
            item { Summary(monitors) }
            items(monitors, key = { it.id }) { MonitorRow(it) }
        }
    }
}

@Composable
fun monitorSummary(monitors: List<Monitor>): String {
    val down = monitors.count { it.state == MonitorState.DOWN }
    return if (down == 0) stringResource(R.string.all_up) else pluralStringResource(R.plurals.monitors_down, down, down)
}

@Composable
private fun Summary(monitors: List<Monitor>) {
    val bad = monitors.any { it.state == MonitorState.DOWN }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, if (bad) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(if (bad) R.drawable.ic_error else R.drawable.ic_check_circle, null, Modifier.size(32.dp), if (bad) MaterialTheme.colorScheme.onErrorContainer else StatusColors.ok)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(monitorSummary(monitors), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.up_of, monitors.count { it.state == MonitorState.UP }, monitors.size), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MonitorRow(m: Monitor) {
    val (label, color) = when (m.state) {
        MonitorState.UP -> R.string.monitor_up to StatusColors.ok
        MonitorState.DOWN -> R.string.monitor_down to MaterialTheme.colorScheme.error
        MonitorState.PENDING -> R.string.monitor_pending to StatusColors.warning
        MonitorState.MAINTENANCE -> R.string.monitor_maintenance to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(m.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val certificate = m.certificateDays?.takeIf { it <= 21 }?.let { pluralStringResource(R.plurals.certificate_days, it.coerceAtLeast(0), it.coerceAtLeast(0)) }
                Text(
                    listOfNotNull(stringResource(label), m.responseMillis?.takeIf { m.state == MonitorState.UP }?.let { "$it ms" }, m.target.ifBlank { m.type }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (m.state == MonitorState.DOWN) color else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (certificate != null) Text(certificate, style = MaterialTheme.typography.bodySmall, color = StatusColors.warning)
            }
            m.uptime?.let {
                Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
                    Text("%.1f%%".format(it * 100), style = MaterialTheme.typography.titleSmall, color = if (it < 0.99f) StatusColors.warning else Color.Unspecified)
                    Text(stringResource(R.string.last_day), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
