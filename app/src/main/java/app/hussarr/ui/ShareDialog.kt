package app.hussarr.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.Shared
import app.hussarr.data.ServerType
import app.hussarr.net.DownloadClient
import app.hussarr.ui.common.AppIcon

/** Pages that can take what was shared, given the servers there are. */
fun targets(shared: Shared, types: Set<ServerType>): List<Destination> = buildList {
    if (shared.isDownload) {
        if (types.any { it in DownloadClient.TYPES }) add(Destination.DOWNLOADS)
        return@buildList
    }
    if (shared.isMedia && ServerType.IMMICH in types) add(Destination.PHOTOS)
    // A photo of a receipt is a document, a video is none.
    if (shared.files.size == 1 && !shared.mime.startsWith("video/") && ServerType.PAPERLESS in types) add(Destination.DOCUMENTS)
}

/** Asks where it should go when there is a choice, or says that there is no place for it. */
@Composable
internal fun ShareDialog(targets: List<Destination>, onDismiss: () -> Unit, onSelect: (Destination) -> Unit) {
    AlertDialog(
        onDismiss,
        {},
        dismissButton = { TextButton(onDismiss) { Text(stringResource(if (targets.isEmpty()) R.string.close else R.string.cancel)) } },
        title = { Text(stringResource(if (targets.isEmpty()) R.string.share_nowhere else R.string.share_where)) },
        text = {
            if (targets.isEmpty()) {
                Text(stringResource(R.string.share_nowhere_body))
            } else {
                Column {
                    targets.forEach { t ->
                        Row(Modifier.fillMaxWidth().clickable { onSelect(t) }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(t.icon, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Text(stringResource(t.label), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
    )
}
