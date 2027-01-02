package app.hussarr.ui.requests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.MediaDetails
import app.hussarr.net.MediaRequest
import app.hussarr.net.RequestState
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.ServerPicker
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.relativeTime
import app.hussarr.ui.common.text
import app.hussarr.ui.journey.JourneyTarget
import app.hussarr.ui.theme.StatusColors

data class RequestsActions(
    val onMenu: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onDecide: (MediaRequest, Boolean) -> Unit = { _, _ -> },
    val onMessageShown: () -> Unit = {},
    val onAll: (Boolean) -> Unit = {},
    val onFollow: (MediaRequest) -> Unit = {},
)

@Composable
fun RequestsScreen(onMenu: () -> Unit, onFollow: (JourneyTarget) -> Unit = {}, vm: RequestsViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Much can have happened since the page was last seen.
    LaunchedEffect(Unit) { vm.refresh() }
    RequestsContent(state, RequestsActions(onMenu, vm::selectServer, vm::refresh, vm::decide, vm::messageShown, vm::showAll) { r -> state.server?.let { onFollow(JourneyTarget.Request(it.id, r)) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequestsContent(state: RequestsUiState, actions: RequestsActions) {
    AppScaffold(
        stringResource(R.string.nav_requests),
        actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        subtitle = { ServerPicker(state.servers, state.server, actions.onSelectServer) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to R.string.requests_pending, true to R.string.filter_all).forEach { (all, label) -> FilterChip(state.all == all, { actions.onAll(all) }, { Text(stringResource(label)) }) }
            }
            when {
                state.requests == null && state.error != null -> EmptyState(
                    R.drawable.ic_error,
                    stringResource(R.string.load_failed),
                    Modifier,
                    state.error.text(),
                    stringResource(R.string.retry),
                    actions.onRefresh,
                )
                state.requests == null -> Loading(stringResource(R.string.loading_requests))
                else -> PullToRefreshBox(state.loading, actions.onRefresh, Modifier.fillMaxSize()) {
                    if (state.requests.isEmpty() && state.error == null) {
                        EmptyState(
                            R.drawable.ic_check_circle, stringResource(if (state.all) R.string.no_requests_all else R.string.no_requests),
                            body = if (state.all) "" else stringResource(R.string.no_requests_body),
                        )
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.error?.let { item { ErrorBanner(it.text()) } }
                            items(state.requests, key = { it.id }) { r ->
                                RequestCard(r, state.details[r.id], r.id in state.busy, { actions.onFollow(r) }) { actions.onDecide(r, it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RequestCard(r: MediaRequest, details: MediaDetails?, busy: Boolean, onFollow: () -> Unit, onDecide: (Boolean) -> Unit) {
    Surface(onFollow, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(12.dp)) {
            Poster(details?.poster.orEmpty(), "", Modifier.width(76.dp).aspectRatio(2f / 3f))
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    details?.title ?: "…",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(
                        stringResource(if (r.tv) R.string.type_series else R.string.type_movie),
                        details?.year.orEmpty(),
                        if (r.is4k) "4K" else "",
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.requested_by, r.user, relativeTime(r.created)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (r.state != RequestState.PENDING) {
                    Row(Modifier.padding(top = 4.dp)) { StateTag(r) }
                } else Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ onDecide(true) }, Modifier.weight(1f), !busy, contentPadding = PaddingValues(8.dp)) {
                        Text(stringResource(R.string.approve), maxLines = 1)
                    }
                    OutlinedButton({ onDecide(false) }, Modifier.weight(1f), !busy, contentPadding = PaddingValues(8.dp)) {
                        Text(stringResource(R.string.decline), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun StateTag(r: MediaRequest) = when {
    r.state == RequestState.DECLINED -> Tag(stringResource(R.string.request_state_declined))
    r.state == RequestState.FAILED -> Tag(stringResource(R.string.request_state_failed), color = MaterialTheme.colorScheme.error)
    r.available || r.state == RequestState.COMPLETED -> Tag(stringResource(R.string.request_state_available), color = StatusColors.ok)
    else -> Tag(stringResource(R.string.request_state_approved), color = MaterialTheme.colorScheme.primary)
}
