package app.hussarr.ui.dns

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.DnsFilterClient
import app.hussarr.net.DnsStatus
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.PageState
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.PollWhileShown
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.ServerPage
import app.hussarr.ui.common.ServerPageViewModel
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.formatCount
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

class DnsViewModel(app: Application) : ServerPageViewModel<DnsStatus>(app, DnsFilterClient.TYPES) {
    override fun load(server: ServerConfig) = DnsFilterClient.of(server).status()

    fun setEnabled(on: Boolean, seconds: Long?) =
        act("block", UiText(if (on) R.string.blocking_on else R.string.blocking_off)) { DnsFilterClient.of(it).setEnabled(on, seconds) }
}

@Composable
fun DnsScreen(onMenu: () -> Unit, vm: DnsViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    PollWhileShown(vm, 15)
    DnsContent(state, PageActions(onMenu, vm::selectServer, vm::refresh, vm::messageShown), vm::setEnabled)
}

private val PAUSES = listOf(5, 30, 60)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DnsContent(state: PageState<DnsStatus>, actions: PageActions, onSet: (Boolean, Long?) -> Unit) {
    ServerPage(stringResource(R.string.nav_dns), state, actions) { dns ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.error?.let { item { ErrorBanner(it.text()) } }
            item {
                Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, if (dns.enabled) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.errorContainer) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(R.drawable.ic_shield, null, Modifier.size(36.dp), if (dns.enabled) StatusColors.ok else MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(stringResource(if (dns.enabled) R.string.blocking_is_on else R.string.blocking_is_off), style = MaterialTheme.typography.titleLarge)
                                dns.resumesIn?.let {
                                    val minutes = ((it + 59) / 60).toInt()
                                    Text(pluralStringResource(R.plurals.blocking_resumes, minutes, minutes), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        val free = "block" !in state.busy
                        if (dns.enabled) {
                            Text(stringResource(R.string.pause_for), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PAUSES.forEach { m -> OutlinedButton({ onSet(false, m * 60L) }, enabled = free) { Text(stringResource(R.string.minutes_short, m)) } }
                                OutlinedButton({ onSet(false, null) }, enabled = free) { Text(stringResource(R.string.until_i_turn_on)) }
                            }
                        } else {
                            Button({ onSet(true, null) }, Modifier.fillMaxWidth(), enabled = free) { Text(stringResource(R.string.turn_on)) }
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Number(R.string.dns_queries, formatCount(dns.queries), Modifier.weight(1f))
                    Number(R.string.dns_blocked, formatCount(dns.blocked), Modifier.weight(1f))
                    Number(R.string.dns_share, "%.1f%%".format(dns.share * 100), Modifier.weight(1f))
                }
            }
            if (dns.topBlocked.isNotEmpty()) {
                item {
                    SectionHeader(stringResource(R.string.top_blocked))
                    Panel {
                        val most = dns.topBlocked.maxOf { it.second }.coerceAtLeast(1)
                        dns.topBlocked.forEach { (domain, count) ->
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Row {
                                    Text(domain, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(formatCount(count), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                LinearProgressIndicator({ count.toFloat() / most }, Modifier.fillMaxWidth().padding(top = 4.dp), drawStopIndicator = {})
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Number(label: Int, value: String, modifier: Modifier) {
    Surface(modifier, MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
