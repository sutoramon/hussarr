package app.hussarr.ui.search

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.SearchResult
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.ServerPicker
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

data class SearchActions(
    val onMenu: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onSearch: () -> Unit = {},
    val onOpen: (SearchResult) -> Unit = {},
    val onSend: (SearchResult) -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun SearchScreen(onMenu: () -> Unit, onOpenSettings: () -> Unit, vm: SearchViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val open = { r: SearchResult ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.link)))
        } catch (_: ActivityNotFoundException) {
            vm.showMessage(UiText(R.string.no_app_for_link))
        }
    }
    SearchContent(
        state,
        SearchActions(onMenu, onOpenSettings, vm::selectServer, vm::setQuery, vm::search, open, vm::send, vm::messageShown),
    )
}

@Composable
fun SearchContent(state: SearchUiState, actions: SearchActions) {
    val keyboard = LocalSoftwareKeyboardController.current
    AppScaffold(
        stringResource(R.string.nav_search),
        actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        subtitle = { ServerPicker(state.servers.orEmpty(), state.server, actions.onSelectServer) },
    ) { padding ->
        if (state.servers == null) return@AppScaffold
        if (state.server == null) {
            EmptyState(
                R.drawable.ic_search,
                stringResource(R.string.no_indexer_title),
                Modifier.padding(padding),
                stringResource(R.string.no_indexer_body),
                stringResource(R.string.add_server),
                actions.onOpenSettings,
            )
            return@AppScaffold
        }
        Column(Modifier.padding(padding)) {
            OutlinedTextField(
                state.query,
                actions.onQuery,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(stringResource(R.string.search_indexers)) },
                leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        ActionIcon(R.drawable.ic_close, stringResource(R.string.clear), { actions.onQuery("") })
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); actions.onSearch() }),
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
            )
            when {
                state.loading -> Loading(stringResource(R.string.searching_indexers))
                state.error != null -> EmptyState(
                    R.drawable.ic_error,
                    stringResource(R.string.search_failed),
                    body = state.error.text(),
                    action = stringResource(R.string.retry),
                    onAction = actions.onSearch,
                )
                state.results == null -> EmptyState(
                    R.drawable.ic_search,
                    stringResource(R.string.search_prompt),
                    body = stringResource(R.string.search_prompt_body),
                )
                state.results.isEmpty() -> EmptyState(
                    R.drawable.ic_search,
                    stringResource(R.string.no_results),
                    body = stringResource(R.string.no_results_body),
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.results) { r ->
                        ResultCard(r, state.canSend(r), r.guid in state.sending, r.guid in state.sent, { actions.onSend(r) }) { actions.onOpen(r) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultCard(
    r: SearchResult,
    canSend: Boolean,
    sending: Boolean,
    sent: Boolean,
    onSend: () -> Unit,
    onOpen: () -> Unit,
) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.title, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (r.usenet) Tag("NZB", color = MaterialTheme.colorScheme.tertiary)
                    r.seeders?.let {
                        Tag(
                            stringResource(R.string.seeders, it),
                            color = if (it > 0) StatusColors.ok else MaterialTheme.colorScheme.error,
                        )
                    }
                    Tag(formatBytes(r.size))
                    if (r.published.length >= 10) Tag(r.published.take(10))
                    if (r.indexer.isNotBlank()) Tag(r.indexer)
                }
            }
            if (r.link.isNotBlank()) {
                ActionIcon(R.drawable.ic_open_in_new, stringResource(R.string.open_link), onOpen)
            }
            if (canSend) {
                FilledTonalIconButton(onSend, Modifier.padding(end = 8.dp), !sending && !sent) {
                    when {
                        sending -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        sent -> AppIcon(R.drawable.ic_check_circle, stringResource(R.string.grab_sent), tint = StatusColors.ok)
                        else -> AppIcon(R.drawable.ic_download, stringResource(R.string.grab))
                    }
                }
            }
        }
    }
}
