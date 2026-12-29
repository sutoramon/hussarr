package app.hussarr.ui.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.DownloadJob
import app.hussarr.net.SpeedLimits
import app.hussarr.ui.common.ChoiceField
import app.hussarr.ui.common.formatSpeed

/** A link or a file that is about to be downloaded; [file] is its name. */
data class NewDownload(val link: String = "", val file: String? = null, val category: String = "")

@Composable
internal fun AddDialog(state: DownloadsUiState, new: NewDownload, actions: DownloadsActions) {
    var category by remember { mutableStateOf("") }
    var link by rememberSaveable(new.link) { mutableStateOf(new.link) }
    val none = stringResource(R.string.not_set)
    AlertDialog(
        actions.onCancelAdd,
        {
            TextButton({ actions.onAdd(new.copy(link = link.trim(), category = category)) }, enabled = new.file != null || isLink(link)) {
                Text(stringResource(R.string.add))
            }
        },
        dismissButton = { TextButton(actions.onCancelAdd) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.add_download)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (new.file != null) {
                    Text(new.file, style = MaterialTheme.typography.bodyLarge)
                } else {
                    OutlinedTextField(
                        link, { link = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.download_link)) }, maxLines = 4,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                    )
                }
                val servers = state.servers.orEmpty()
                val server = state.server
                if (servers.size > 1 && server != null) {
                    ChoiceField<ServerConfig>(stringResource(R.string.download_with), servers, server, { it.displayName }, actions.onSelectServer)
                }
                if (state.categories.isNotEmpty()) {
                    ChoiceField(stringResource(R.string.category), listOf("") + state.categories, category, { it.ifEmpty { none } }, { category = it })
                }
            }
        },
    )
}

private fun isLink(text: String) = text.trim().let { it.startsWith("magnet:?") || it.startsWith("http://") || it.startsWith("https://") }

@Composable
internal fun CategoryDialog(job: DownloadJob, categories: List<String>, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    AlertDialog(
        onDismiss,
        {},
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.category)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(listOf("") + categories) { c ->
                    Text(
                        c.ifEmpty { stringResource(R.string.not_set) },
                        Modifier.fillMaxWidth().clickable { onSelect(c) }.padding(vertical = 14.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (c == job.category) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
    )
}

@Composable
internal fun LimitDialog(limits: SpeedLimits, onDismiss: () -> Unit, onSave: (SpeedLimits) -> Unit) {
    var down by remember { mutableStateOf(limits.down) }
    var up by remember { mutableStateOf(limits.up) }
    AlertDialog(
        onDismiss,
        { TextButton({ onDismiss(); onSave(SpeedLimits(down, up)) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.speed_limit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LimitField(R.string.download_speed, down) { down = it }
                up?.let { LimitField(R.string.upload_speed, it) { up = it } }
            }
        },
    )
}

@Composable
private fun LimitField(label: Int, value: Long, onChange: (Long) -> Unit) {
    val none = stringResource(R.string.unlimited)
    // A limit that was set elsewhere is a choice, too.
    val choices = (LIMITS + value).distinct().sorted()
    ChoiceField(stringResource(label), choices, value, { if (it == 0L) none else formatSpeed(it) }, onChange)
}

private const val MIB = 1024L * 1024
private val LIMITS = listOf(0, MIB / 4, MIB / 2, MIB, 2 * MIB, 5 * MIB, 10 * MIB, 20 * MIB, 50 * MIB, 100 * MIB)
