package app.hussarr.ui.subtitles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.MissingSubtitles
import app.hussarr.net.SubtitleLanguage
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.ServerPicker
import app.hussarr.ui.common.text

data class SubtitlesActions(
    val onMenu: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onDownload: (MissingSubtitles, SubtitleLanguage) -> Unit = { _, _ -> },
    val onMessageShown: () -> Unit = {},
)

@Composable
fun SubtitlesScreen(onMenu: () -> Unit, vm: SubtitlesViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    SubtitlesContent(state, SubtitlesActions(onMenu, vm::selectServer, vm::refresh, vm::download, vm::messageShown))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubtitlesContent(state: SubtitlesUiState, actions: SubtitlesActions) {
    AppScaffold(
        stringResource(R.string.nav_subtitles),
        actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        subtitle = { ServerPicker(state.servers, state.server, actions.onSelectServer) },
    ) { padding ->
        when {
            state.missing == null && state.error != null -> EmptyState(
                R.drawable.ic_error,
                stringResource(R.string.load_failed),
                Modifier.padding(padding),
                state.error.text(),
                stringResource(R.string.retry),
                actions.onRefresh,
            )
            state.missing == null -> Loading(stringResource(R.string.loading_subtitles), Modifier.padding(padding))
            else -> PullToRefreshBox(state.loading, actions.onRefresh, Modifier.padding(padding).fillMaxSize()) {
                if (state.missing.isEmpty() && state.error == null) {
                    EmptyState(R.drawable.ic_check_circle, stringResource(R.string.no_subtitles), body = stringResource(R.string.no_subtitles_body))
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.error?.let { item { ErrorBanner(it.text()) } }
                        items(state.missing, key = { "${it.seriesId}/${it.id}" }) { m ->
                            MissingCard(m, { m to it in state.busy }) { actions.onDownload(m, it) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissingCard(m: MissingSubtitles, busy: (SubtitleLanguage) -> Boolean, onDownload: (SubtitleLanguage) -> Unit) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
            Text(m.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (m.detail.isNotBlank()) {
                Text(
                    m.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                m.languages.forEach { l ->
                    val name = listOfNotNull(
                        l.name,
                        stringResource(R.string.subtitles_hi).takeIf { l.hearingImpaired },
                        stringResource(R.string.subtitles_forced).takeIf { l.forced },
                    ).joinToString(", ")
                    AssistChip(
                        onClick = { onDownload(l) },
                        enabled = !busy(l),
                        label = { Text(name) },
                        leadingIcon = {
                            if (busy(l)) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                AppIcon(R.drawable.ic_download, stringResource(R.string.search_subtitles), Modifier.size(18.dp))
                            }
                        },
                    )
                }
            }
        }
    }
}
