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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.LabelKind
import app.hussarr.net.PaperDocument
import app.hussarr.net.PaperLabel
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ChoiceField
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.formatDate
import app.hussarr.ui.common.text
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** What is known about a chosen file before it is sent. */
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
            Tags(state, form.tags) { actions.onChangeUpload(form.copy(tags = it)) }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tags(state: DocumentsUiState, selected: Set<Long>, onChange: (Set<Long>) -> Unit) {
    val tags = state.labels[LabelKind.TAG].orEmpty()
    if (tags.isEmpty()) return
    Column {
        Text(stringResource(R.string.tags), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { t ->
                val on = t.id in selected
                FilterChip(on, { onChange(if (on) selected - t.id else selected + t.id) }, { Text(t.name) })
            }
        }
    }
}

/** Title, date and labels of a document that is there already. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditPage(state: DocumentsUiState, form: EditForm, actions: DocumentsActions) {
    BackHandler(onBack = actions.onCancelEdit)
    val d = form.changed
    fun change(new: PaperDocument) = actions.onChangeEdit(form.copy(changed = new))
    var dating by remember { mutableStateOf(false) }
    AppScaffold(stringResource(R.string.edit_document), {}, onBack = actions.onCancelEdit) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            form.error?.let { ErrorBanner(it.text()) }
            OutlinedTextField(
                d.title, { change(d.copy(title = it.take(MAX_TITLE))) }, Modifier.fillMaxWidth(), enabled = !form.sending,
                label = { Text(stringResource(R.string.title_to_find)) }, maxLines = 3,
            )
            Choice(state, LabelKind.CORRESPONDENT, d.correspondent) { change(d.copy(correspondent = it)) }
            Choice(state, LabelKind.TYPE, d.type) { change(d.copy(type = it)) }
            OutlinedButton({ dating = true }, Modifier.fillMaxWidth(), enabled = !form.sending) {
                AppIcon(R.drawable.ic_event, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("${stringResource(R.string.document_date)}: ${d.created?.let(::formatDate) ?: stringResource(R.string.not_set)}")
            }
            OutlinedTextField(
                d.archiveNumber?.toString().orEmpty(),
                { text -> change(d.copy(archiveNumber = text.filter { it in '0'..'9' }.take(9).toLongOrNull())) },
                Modifier.fillMaxWidth(), enabled = !form.sending, label = { Text(stringResource(R.string.archive_number)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Tags(state, d.tags.toSet()) { change(d.copy(tags = it.toList())) }
            Button(actions.onSaveEdit, Modifier.fillMaxWidth(), enabled = !form.sending && d != form.document && d.title.isNotBlank()) {
                if (form.sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.save))
            }
        }
    }
    if (dating) {
        // The picker counts days in UTC.
        val picker = rememberDatePickerState((d.created ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            { dating = false },
            {
                TextButton({
                    dating = false
                    picker.selectedDateMillis?.let { change(d.copy(created = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())) }
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton({ dating = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(picker) }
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
