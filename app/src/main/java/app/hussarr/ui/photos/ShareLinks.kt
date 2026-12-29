package app.hussarr.ui.photos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.SharedLink
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.ChoiceField
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.SwitchRow
import app.hussarr.ui.common.formatDate
import java.time.Instant
import java.time.ZoneId

/** How long a link works, in days; 0 is for ever. */
private val PERIODS = listOf(1, 7, 30, 0)

@Composable
internal fun ShareLinkDialog(onDismiss: () -> Unit, onCreate: (days: Int?, download: Boolean) -> Unit) {
    var days by remember { mutableStateOf(7) }
    var download by remember { mutableStateOf(false) }
    val labels = PERIODS.associateWith { if (it == 0) stringResource(R.string.never_expires) else pluralStringResource(R.plurals.days, it, it) }
    AlertDialog(
        onDismiss,
        { TextButton({ onDismiss(); onCreate(days.takeIf { it > 0 }, download) }) { Text(stringResource(R.string.create)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.share_link)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.share_link_body))
                ChoiceField(stringResource(R.string.link_works), PERIODS, days, { labels.getValue(it) }, { days = it })
                SwitchRow(stringResource(R.string.allow_download), download, { download = it }, body = stringResource(R.string.allow_download_body))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinksSheet(state: PhotosUiState, actions: PhotosActions, onDismiss: () -> Unit) {
    LaunchedEffect(state.server) { actions.onLoadLinks() }
    ModalBottomSheet(onDismiss) { Links(state, actions) }
}

@Composable
internal fun Links(state: PhotosUiState, actions: PhotosActions) {
    var deleting by remember { mutableStateOf<SharedLink?>(null) }
    val links = state.links
    Text(stringResource(R.string.shared_links), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
    when {
        links == null -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }
        links.isEmpty() -> Text(stringResource(R.string.no_links), Modifier.padding(24.dp))
        else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(links, key = { it.id }) { l ->
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val photos = pluralStringResource(R.plurals.photo_items, l.count, l.count)
                        Text(l.album?.ifBlank { null } ?: photos, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val ends = l.expires?.atZone(ZoneId.systemDefault())?.toLocalDate()
                        Text(
                            when {
                                ends == null -> stringResource(R.string.never_expires)
                                l.expires < Instant.now() -> stringResource(R.string.expired)
                                else -> stringResource(R.string.works_until, formatDate(ends))
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(l.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    ActionIcon(R.drawable.ic_share, stringResource(R.string.share), { actions.onSendLink(l.url) })
                    if (state.can.deleteLinks) ActionIcon(R.drawable.ic_delete, stringResource(R.string.delete), { deleting = l })
                }
            }
        }
    }
    deleting?.let { l ->
        ConfirmDialog(stringResource(R.string.delete_link), stringResource(R.string.delete_link_body), stringResource(R.string.delete), { deleting = null }) { actions.onDeleteLink(l) }
    }
}
