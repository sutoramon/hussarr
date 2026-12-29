package app.hussarr.ui.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.LabelKind
import app.hussarr.net.PaperLabel
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ChoiceField
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.text

/** What is known about a chosen file before it is sent. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UploadPage(state: DocumentsUiState, form: UploadForm, actions: DocumentsActions) {
    BackHandler(onBack = actions.onCancelUpload)
    AppScaffold(stringResource(R.string.upload_document), {}, onBack = actions.onCancelUpload) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            form.error?.let { ErrorBanner(it.text()) }
            Panel {
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(R.drawable.ic_description, null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(form.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            formatBytes(form.file.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            OutlinedTextField(
                form.title,
                { actions.onChangeUpload(form.copy(title = it.take(MAX_TITLE))) },
                Modifier.fillMaxWidth(),
                enabled = !form.sending,
                label = { Text(stringResource(R.string.title_to_find)) },
                singleLine = true,
            )
            Text(
                stringResource(R.string.upload_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Choice(state, LabelKind.CORRESPONDENT, form.correspondent) { actions.onChangeUpload(form.copy(correspondent = it)) }
            Choice(state, LabelKind.TYPE, form.type) { actions.onChangeUpload(form.copy(type = it)) }
            val tags = state.labels[LabelKind.TAG].orEmpty()
            if (tags.isNotEmpty()) {
                Column {
                    Text(stringResource(R.string.tags), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        tags.forEach { t ->
                            val on = t.id in form.tags
                            FilterChip(
                                on,
                                { actions.onChangeUpload(form.copy(tags = if (on) form.tags - t.id else form.tags + t.id)) },
                                { Text(t.name) },
                            )
                        }
                    }
                }
            }
            Button(actions.onUpload, Modifier.fillMaxWidth(), enabled = !form.sending) {
                if (form.sending) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    AppIcon(R.drawable.ic_upload, null, Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (form.sending) R.string.uploading else R.string.upload))
            }
        }
    }
}

@Composable
private fun Choice(state: DocumentsUiState, kind: LabelKind, selected: Long?, onSelect: (Long?) -> Unit) {
    val choices = state.labels[kind].orEmpty()
    if (choices.isEmpty()) return
    val none = PaperLabel(-1, stringResource(R.string.not_set))
    ChoiceField(stringResource(kind.title), listOf(none) + choices, state.label(kind, selected) ?: none, { it.name }, { onSelect(it.id.takeIf { id -> id >= 0 }) })
}

/** Paperless takes no longer titles. */
private const val MAX_TITLE = 128
