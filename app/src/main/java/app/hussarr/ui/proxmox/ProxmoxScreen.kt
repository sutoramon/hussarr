package app.hussarr.ui.proxmox

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.GuestAction
import app.hussarr.net.ProxmoxClient
import app.hussarr.net.ProxmoxCluster
import app.hussarr.net.ProxmoxGuest
import app.hussarr.net.ProxmoxNode
import app.hussarr.net.ProxmoxStorage
import app.hussarr.net.RunState
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.PageState
import app.hussarr.ui.common.PollWhileShown
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.ServerPage
import app.hussarr.ui.common.ServerPageViewModel
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.text
import app.hussarr.ui.everywhere.Hit
import app.hussarr.ui.theme.StatusColors
import app.hussarr.ui.unraid.MachineCard
import app.hussarr.ui.unraid.MachineItem
import app.hussarr.ui.unraid.levelColor
import app.hussarr.ui.unraid.runningFor
import java.time.Instant

class ProxmoxViewModel(app: Application) : ServerPageViewModel<ProxmoxCluster>(app, setOf(ServerType.PROXMOX)) {
    override fun load(server: ServerConfig) = ProxmoxClient(server).cluster()

    fun run(action: GuestAction, guest: ProxmoxGuest) {
        // What takes longer than the wait is seen when the page loads again.
        val done = if (action == GuestAction.SHUTDOWN || action == GuestAction.REBOOT) UiText(R.string.guest_asked, guest.name) else null
        act(guest.id, done) { ProxmoxClient(it).run(guest, action) }
    }
}

@Composable
fun ProxmoxScreen(onMenu: () -> Unit, found: Hit.Guest? = null, onFoundTaken: () -> Unit = {}, vm: ProxmoxViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    PollWhileShown(vm, 10)
    LaunchedEffect(found) {
        if (found == null) return@LaunchedEffect
        vm.selectServer(found.server)
        query = found.guest.name
        onFoundTaken()
    }
    ProxmoxContent(state, PageActions(onMenu, vm::selectServer, vm::refresh, vm::messageShown), query, { query = it }, vm::run)
}

@Composable
fun clusterSummary(c: ProxmoxCluster): String {
    val away = c.nodes.filter { it.online == false }
    return if (away.isEmpty()) stringResource(R.string.guests_running, c.running, c.guests.size) else "${away.joinToString { it.name }}: ${stringResource(R.string.not_reachable)}"
}

internal val ProxmoxGuest.icon: Int get() = if (container) R.drawable.ic_dns else R.drawable.ic_computer

internal fun ProxmoxGuest.kind(): String = "${if (container) "LXC" else "VM"} $number · $node"

@Composable
fun ProxmoxContent(state: PageState<ProxmoxCluster>, actions: PageActions, query: String = "", onQuery: (String) -> Unit = {}, onAction: (GuestAction, ProxmoxGuest) -> Unit = { _, _ -> }) {
    var asking by remember { mutableStateOf<Pair<GuestAction, ProxmoxGuest>?>(null) }
    ServerPage(stringResource(R.string.nav_proxmox), state, actions) { cluster ->
        if (cluster.nodes.isEmpty() && cluster.guests.isEmpty()) {
            return@ServerPage EmptyState(R.drawable.ic_computer, stringResource(R.string.proxmox_nothing), body = stringResource(R.string.proxmox_nothing_body))
        }
        val shown = cluster.guests.filter { it.name.contains(query.trim(), ignoreCase = true) || it.number.toString() == query.trim() }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.error?.let { item { ErrorBanner(it.text()) } }
            items(cluster.nodes, key = { "node/${it.name}" }) { NodeCard(it) }
            item("guests") {
                Column {
                    SectionHeader(stringResource(R.string.guests), Modifier.padding(top = 8.dp))
                    if (cluster.guests.isEmpty()) {
                        Text(stringResource(R.string.proxmox_nothing_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        OutlinedTextField(
                            query, onQuery, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.find_guest)) }, leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                            trailingIcon = { if (query.isNotEmpty()) ActionIcon(R.drawable.ic_close, stringResource(R.string.clear), { onQuery("") }) },
                            singleLine = true, shape = MaterialTheme.shapes.medium,
                        )
                        Text(
                            stringResource(R.string.guests_running, cluster.running, cluster.guests.size), Modifier.padding(top = 10.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(shown, key = { it.id }) { g -> GuestCard(g, g.id in state.busy, { onAction(GuestAction.START, g) }) { asking = it to g } }
            if (cluster.storages.isNotEmpty()) {
                item("storage") { SectionHeader(stringResource(R.string.storage), Modifier.padding(top = 8.dp)) }
                items(cluster.storages, key = { "storage/${it.name}/${it.node}" }) { StorageRow(it) }
            }
        }
    }
    asking?.let { (action, guest) ->
        val (title, body, label) = when (action) {
            GuestAction.REBOOT -> Triple(R.string.restart_title, R.string.interrupt_body, R.string.restart)
            GuestAction.STOP -> Triple(R.string.force_stop_title, R.string.force_stop_body, R.string.force_stop)
            else -> Triple(R.string.shut_down_title, R.string.interrupt_body, R.string.shut_down)
        }
        ConfirmDialog(stringResource(title, guest.name), stringResource(body), stringResource(label), { asking = null }) { onAction(action, guest) }
    }
}

@Composable
private fun NodeCard(node: ProxmoxNode) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, if (node.online == false) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(if (node.online == false) R.drawable.ic_error else R.drawable.ic_storage, null, Modifier.size(28.dp), if (node.online == true) StatusColors.ok else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(node.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        when (node.online) {
                            true -> stringResource(R.string.uptime_of, runningFor(Instant.now().minusSeconds(node.uptimeSeconds)))
                            false -> stringResource(R.string.not_reachable)
                            null -> stringResource(R.string.state_unknown)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (node.online == true && node.maxMemory > 0) {
                Level(stringResource(R.string.cpu), node.cpu, percent(node.cpu))
                Level(stringResource(R.string.memory), node.memory.toFloat() / node.maxMemory, usage(node.memory, node.maxMemory))
                if (node.maxDisk > 0) Level(stringResource(R.string.system_disk), node.disk.toFloat() / node.maxDisk, usage(node.disk, node.maxDisk))
            }
        }
    }
}

private fun percent(fraction: Float) = "%.0f%%".format(fraction * 100)

private fun usage(used: Long, total: Long) = "${formatBytes(used)} / ${formatBytes(total)}"

@Composable
private fun Level(label: String, fraction: Float, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
    LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth().height(6.dp), color = levelColor(fraction), drawStopIndicator = {})
}

@Composable
private fun GuestCard(g: ProxmoxGuest, busy: Boolean, onStart: () -> Unit, onAsk: (GuestAction) -> Unit) {
    MachineCard(
        title = g.name,
        subtitle = listOfNotNull(
            when (g.running) { true -> null; false -> stringResource(R.string.state_stopped); null -> stringResource(R.string.state_unknown) },
            g.kind(),
            if (g.running == true) runningFor(Instant.now().minusSeconds(g.uptimeSeconds)) else null,
        ).joinToString(" · "),
        state = if (g.running == true) RunState.RUNNING else RunState.STOPPED,
        busy = busy,
        icon = { AppIcon(g.icon, null, Modifier.size(28.dp), MaterialTheme.colorScheme.onSurfaceVariant) },
        onToggle = when (g.running) { true -> ({ onAsk(GuestAction.SHUTDOWN) }); false -> onStart; null -> null },
        tags = {
            if (g.running == true) {
                Text("${stringResource(R.string.cpu)} ${percent(g.cpu)} · ${usage(g.memory, g.maxMemory)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (g.lock.isNotBlank()) Tag(stringResource(R.string.guest_locked, g.lock), color = StatusColors.warning)
        },
        menu = if (g.running != true) null else { close ->
            MachineItem(R.drawable.ic_restart, R.string.restart, close) { onAsk(GuestAction.REBOOT) }
            MachineItem(R.drawable.ic_power, R.string.force_stop, close) { onAsk(GuestAction.STOP) }
        },
    )
}

@Composable
private fun StorageRow(s: ProxmoxStorage) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
            Level(listOf(s.name, s.node).filter { it.isNotBlank() }.joinToString(" · "), s.used.toFloat() / s.total, usage(s.used, s.total))
        }
    }
}
