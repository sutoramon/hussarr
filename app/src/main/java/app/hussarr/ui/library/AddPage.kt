package app.hussarr.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.ArrCandidate
import app.hussarr.net.ArrItem
import app.hussarr.net.MonitorChoice
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ChoiceField
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.SwitchRow
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

data class AddActions(
    val onClose: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onSearch: () -> Unit = {},
    /** Opens a title that is already in the library. */
    val onOpenExisting: (Long) -> Unit = {},
    val onChoose: (ArrCandidate) -> Unit = {},
    val onChange: ((AddForm) -> AddForm) -> Unit = {},
    val onCloseForm: () -> Unit = {},
    val onAdd: () -> Unit = {},
)

@Composable
fun AddContent(state: AddUiState, isSeries: Boolean, actions: AddActions) {
    if (state.form != null) FormPage(state.form, isSeries, actions) else SearchPage(state, isSeries, actions)
}

@Composable
private fun SearchPage(state: AddUiState, isSeries: Boolean, actions: AddActions) {
    BackHandler(onBack = actions.onClose)
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (state.results == null) focus.requestFocus() }
    AppScaffold(stringResource(if (isSeries) R.string.add_series else R.string.add_movie), {}, onBack = actions.onClose) { padding ->
        Column(Modifier.padding(padding)) {
            OutlinedTextField(
                state.query,
                actions.onQuery,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
                placeholder = { Text(stringResource(R.string.title_to_find)) },
                leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) ActionIcon(R.drawable.ic_close, stringResource(R.string.clear), { actions.onQuery("") })
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); actions.onSearch() }),
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
            )
            when {
                state.loading -> Loading(stringResource(R.string.searching))
                state.error != null -> EmptyState(
                    R.drawable.ic_error,
                    stringResource(R.string.search_failed),
                    body = state.error.text(),
                    action = stringResource(R.string.retry),
                    onAction = actions.onSearch,
                )
                state.results == null -> Unit
                state.results.isEmpty() -> EmptyState(
                    R.drawable.ic_search, stringResource(R.string.no_results), body = stringResource(R.string.no_results_body),
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.results) { c ->
                        Surface(
                            { c.libraryId?.let(actions.onOpenExisting) ?: actions.onChoose(c) },
                            Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) { Summary(c.item, c.libraryId != null, Modifier.padding(12.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(item: ArrItem, inLibrary: Boolean, modifier: Modifier = Modifier) {
    Row(modifier) {
        Poster(item.poster, "", Modifier.width(68.dp).aspectRatio(2f / 3f))
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    listOfNotNull(item.year.takeIf { it > 0 }?.toString(), item.studio.takeIf { it.isNotBlank() }).joinToString(" · "),
                    Modifier.weight(1f, false),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (inLibrary) Tag(stringResource(R.string.in_library), color = StatusColors.ok)
            }
            Text(
                item.overview,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FormPage(form: AddForm, isSeries: Boolean, actions: AddActions) {
    BackHandler(onBack = actions.onCloseForm)
    AppScaffold(stringResource(if (isSeries) R.string.add_series else R.string.add_movie), {}, onBack = actions.onCloseForm) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Summary(form.candidate.item, false)
            if (form.profiles == null) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
                return@Column
            }
            ChoiceField(stringResource(R.string.quality_profile), form.profiles, form.profile, { it.name }, { p -> actions.onChange { it.copy(profile = p) } })
            ChoiceField(
                stringResource(R.string.folder),
                form.folders,
                form.folder,
                { if (it.freeBytes > 0) stringResource(R.string.folder_free, it.path, formatBytes(it.freeBytes)) else it.path },
                { f -> actions.onChange { it.copy(folder = f) } },
            )
            if (isSeries) {
                ChoiceField(
                    stringResource(R.string.monitor),
                    MonitorChoice.entries,
                    form.monitor,
                    { stringResource(it.label) },
                    { m -> actions.onChange { it.copy(monitor = m) } },
                )
            }
            SwitchRow(stringResource(R.string.search_now), form.search, { s -> actions.onChange { it.copy(search = s) } }, body = stringResource(R.string.search_now_body))
            form.error?.let { ErrorBanner(it.text()) }
            Button(actions.onAdd, Modifier.fillMaxWidth(), form.ready) {
                if (form.sending) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.add_to_library))
                }
            }
        }
    }
}

private val MonitorChoice.label: Int
    get() = when (this) {
        MonitorChoice.ALL -> R.string.monitor_all
        MonitorChoice.FUTURE -> R.string.monitor_future
        MonitorChoice.FIRST_SEASON -> R.string.monitor_first
        MonitorChoice.LATEST_SEASON -> R.string.monitor_latest
        MonitorChoice.NONE -> R.string.monitor_none
    }
