package app.hussarr.ui.plex

import android.app.Application
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.PlayingSession
import app.hussarr.net.PlexClient
import app.hussarr.net.PlexHome
import app.hussarr.net.PlexItem
import app.hussarr.net.PlexPoster
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.NowPlaying
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.PageState
import app.hussarr.ui.common.PollWhileShown
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.ServerPage
import app.hussarr.ui.common.ServerPageViewModel
import app.hussarr.ui.common.formatCount
import app.hussarr.ui.common.formatRating
import app.hussarr.ui.common.text
import app.hussarr.ui.everywhere.Hit

class PlexViewModel(app: Application) : ServerPageViewModel<PlexHome>(app, setOf(ServerType.PLEX)) {
    override fun load(server: ServerConfig) = PlexClient(server).home()

    fun stop(session: PlayingSession) {
        val reason = getApplication<Application>().getString(R.string.plex_stop_reason)
        act(session.id, settle = 1_500) { PlexClient(it).stop(session.id, reason) }
    }
}

@Composable
fun PlexScreen(onMenu: () -> Unit, open: Hit.Plex? = null, onOpened: () -> Unit = {}, vm: PlexViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf<Pair<ServerConfig, PlexItem>?>(null) }
    LaunchedEffect(open) {
        if (open == null) return@LaunchedEffect
        if (open.server != vm.state.value.server) vm.selectServer(open.server)
        shown = open.server to open.item
        onOpened()
    }
    PollWhileShown(vm, 20)
    PlexContent(state, PageActions(onMenu, vm::selectServer, vm::refresh, vm::messageShown), vm::stop) { item -> state.server?.let { shown = it to item } }
    shown?.let { (server, item) -> Details(server, item) { shown = null } }
}

@Composable
fun PlexContent(state: PageState<PlexHome>, actions: PageActions, onStop: (PlayingSession) -> Unit = {}, onOpen: (PlexItem) -> Unit = {}) {
    ServerPage(stringResource(R.string.nav_plex), state, actions) { home ->
        val server = state.server ?: return@ServerPage
        if (home.libraries.isEmpty() && home.playing.isNullOrEmpty()) return@ServerPage EmptyState(R.drawable.ic_live_tv, stringResource(R.string.plex_empty))
        val side = Modifier.padding(horizontal = 16.dp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.error?.let { item { ErrorBanner(it.text(), side) } }
            item("playing") {
                Column(side) {
                    when {
                        home.playing == null -> Text(stringResource(R.string.plex_not_owner), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        home.playing.isEmpty() -> {
                            SectionHeader(stringResource(R.string.now_playing))
                            Text(stringResource(R.string.plex_nobody), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        else -> NowPlaying(home.playing) { s, _ -> onStop(s) }
                    }
                }
            }
            home.libraries.forEach { library ->
                item("library-${library.id}") {
                    Column {
                        SectionHeader("${library.title} · ${formatCount(library.total)}", side)
                        if (library.newest.isEmpty()) return@Column
                        val square = library.type == "artist" || library.type == "photo"
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(library.newest, key = { it.id }) { item -> Tile(server, item, square) { onOpen(item) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tile(server: ServerConfig, item: PlexItem, square: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(112.dp).clickable(onClickLabel = item.title, onClick = onClick)) {
        Poster(item.image(server), "", Modifier.fillMaxWidth().aspectRatio(if (square) 1f else 2f / 3f))
        Text(item.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.year > 0) Text("${item.year}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun PlexItem.image(server: ServerConfig): PlexPoster? = poster.takeIf { it.isNotBlank() }?.let { PlexPoster(server, it) }

/** "2019 · 1 h 52 min · ★ 7.4" */
@Composable
internal fun PlexItem.facts(): String = listOfNotNull(
    parent.ifBlank { null }, year.takeIf { it > 0 }?.toString(), episodes.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.episodes_count, it, it) },
    minutes.takeIf { it > 0 && type == "movie" }?.let { stringResource(R.string.minutes, it) }, rating.takeIf { it > 0 }?.let { "★ ${formatRating(it)}" },
).joinToString(" · ")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Details(server: ServerConfig, item: PlexItem, onClose: () -> Unit) {
    ModalBottomSheet(onClose) { PlexDetails(server, item) }
}

@Composable
internal fun PlexDetails(server: ServerConfig, item: PlexItem) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row {
            Poster(item.image(server), "", Modifier.width(110.dp).aspectRatio(if (item.type in setOf("artist", "album")) 1f else 2f / 3f))
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleLarge)
                Text(item.facts(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (item.studio.isNotBlank()) Text(item.studio, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (item.summary.isNotBlank()) Text(item.summary, style = MaterialTheme.typography.bodyMedium)
    }
}
