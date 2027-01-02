package app.hussarr.ui.library

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.ArrItem
import app.hussarr.net.ArrOption
import app.hussarr.net.ArrRelease
import app.hussarr.net.MediaFile
import app.hussarr.net.SeasonEpisode
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.ServerPicker
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.formatRating
import app.hussarr.ui.common.icon
import app.hussarr.ui.common.text
import app.hussarr.ui.dashboard.HistoryRow
import app.hussarr.ui.journey.JourneyTarget
import app.hussarr.ui.theme.StatusColors

/** Everything the library UI can ask for. */
data class LibraryActions(
    val onMenu: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    /** Shows the way of the open title. */
    val onFollow: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onFilter: (LibraryFilter) -> Unit = {},
    val onSort: (LibrarySort) -> Unit = {},
    val onOpen: (Long) -> Unit = {},
    val onClose: () -> Unit = {},
    val onOpenHistory: () -> Unit = {},
    val onCloseHistory: () -> Unit = {},
    val onAutomaticSearch: () -> Unit = {},
    val onFindReleases: (ReleaseTarget) -> Unit = {},
    val onMonitor: (Boolean) -> Unit = {},
    val onMonitorSeason: (Int, Boolean) -> Unit = { _, _ -> },
    val onMonitorEpisode: (SeasonEpisode, Boolean) -> Unit = { _, _ -> },
    val onToggleSeason: (Int) -> Unit = {},
    val onSearchEpisode: (SeasonEpisode) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onGenre: (String?) -> Unit = {},
    val onAsList: (Boolean) -> Unit = {},
    val onRescan: () -> Unit = {},
    val onProfile: (ArrOption) -> Unit = {},
    val onDeleteFile: (MediaFile) -> Unit = {},
    val onDeleteTitle: (Boolean) -> Unit = {},
    val onGrab: (ArrRelease) -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun LibraryScreen(
    type: ServerType,
    onMenu: () -> Unit,
    onOpenSettings: () -> Unit,
    openRequest: OpenRequest?,
    onRequestHandled: () -> Unit,
    onFollow: (JourneyTarget) -> Unit = {},
) {
    val app = LocalContext.current.applicationContext as Application
    val vm: LibraryViewModel = viewModel(
        key = "library-${type.name}",
        factory = viewModelFactory { initializer { LibraryViewModel(app, type) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(openRequest) {
        if (openRequest?.type == type) {
            vm.open(openRequest)
            onRequestHandled()
        }
    }
    var adding by rememberSaveable { mutableStateOf(false) }
    val server = state.server
    if (adding && server != null) {
        val add: AddViewModel = viewModel(key = "add-${type.name}")
        val addState by add.state.collectAsStateWithLifecycle()
        LaunchedEffect(server) { add.start(server) }
        val finish = { id: Long? ->
            adding = false
            add.reset()
            if (id != null) vm.openAdded(id)
        }
        LaunchedEffect(addState.added) { addState.added?.let(finish) }
        AddContent(
            addState,
            type == ServerType.SONARR,
            AddActions({ finish(null) }, add::setQuery, add::search, finish, add::choose, { add.change(it) }, { add.closeForm() }, add::add),
        )
        return
    }
    LibraryContent(
        state,
        LibraryActions(
            onMenu, onOpenSettings, { state.selected?.let { item -> state.server?.let { onFollow(JourneyTarget.Title(it.id, item.id)) } } }, vm::refresh, vm::selectServer, vm::setQuery, vm::setFilter, vm::setSort,
            vm::openItem, vm::closeItem, vm::openHistory, vm::closeHistory, vm::automaticSearch, vm::findReleases,
            vm::setMonitored, vm::setSeasonMonitored, vm::setEpisodeMonitored, vm::toggleSeason, vm::searchEpisode,
            { adding = true }, vm::setGenre, vm::setAsList, vm::rescan, vm::setProfile, vm::deleteFile, vm::deleteTitle,
            vm::grab, vm::messageShown,
        ),
    )
}

@Composable
fun LibraryContent(state: LibraryUiState, actions: LibraryActions) {
    // Kept here so the grid returns to the same place after a detail page.
    val grid = rememberLazyGridState()
    val selected = state.selected
    when {
        state.showHistory -> HistoryPage(state, actions)
        // A title opened from another one starts at the top.
        selected != null -> key(selected.id) { DetailPage(selected, state, actions) }
        else -> GridPage(state, actions, grid)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GridPage(
    state: LibraryUiState,
    actions: LibraryActions,
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
) {
    var searching by rememberSaveable { mutableStateOf(false) }
    val closeSearch = {
        searching = false
        actions.onQuery("")
    }
    BackHandler(enabled = searching) { closeSearch() }

    AppScaffold(
        title = stringResource(if (state.type == ServerType.SONARR) R.string.nav_series else R.string.nav_movies),
        onMenu = actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        floatingActionButton = {
            if (state.server != null) {
                FloatingActionButton(
                    actions.onAdd,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) { AppIcon(R.drawable.ic_add, stringResource(if (state.type == ServerType.SONARR) R.string.add_series else R.string.add_movie)) }
            }
        },
        subtitle = { ServerPicker(state.servers.orEmpty(), state.server, actions.onSelectServer) },
        actions = {
            if (state.server != null) {
                if (!searching) ActionIcon(R.drawable.ic_search, stringResource(R.string.search_library), { searching = true })
                if (state.asList) {
                    ActionIcon(R.drawable.ic_grid, stringResource(R.string.show_as_grid), { actions.onAsList(false) })
                } else {
                    ActionIcon(R.drawable.ic_list, stringResource(R.string.show_as_list), { actions.onAsList(true) })
                }
                SortMenu(state.sort, actions.onSort)
                ActionIcon(R.drawable.ic_history, stringResource(R.string.history), actions.onOpenHistory)
            }
        },
    ) { padding ->
        when {
            state.servers == null -> Unit
            state.server == null -> EmptyState(
                state.type.icon,
                stringResource(R.string.no_server_title, state.type.displayName),
                Modifier.padding(padding),
                stringResource(if (state.type == ServerType.SONARR) R.string.no_sonarr_body else R.string.no_radarr_body),
                stringResource(R.string.add_server),
                actions.onOpenSettings,
            )
            state.items.isEmpty() && state.loading -> Loading(stringResource(R.string.loading_library), Modifier.padding(padding))
            state.items.isEmpty() && state.error != null -> EmptyState(
                R.drawable.ic_error,
                stringResource(R.string.load_failed),
                Modifier.padding(padding),
                state.error.text(),
                stringResource(R.string.retry),
                actions.onRefresh,
            )
            else -> Column(Modifier.padding(padding)) {
                if (searching) SearchField(state.query, actions.onQuery, closeSearch)
                Filters(state, actions)
                state.error?.let { ErrorBanner(it.text(), Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                val shown = remember(state.items, state.query, state.filter, state.sort, state.genre) {
                    state.items.arranged(state.query, state.filter, state.sort, state.genre)
                }
                PullToRefreshBox(state.loading, actions.onRefresh, Modifier.fillMaxSize()) {
                    if (shown.isEmpty()) {
                        EmptyState(state.type.icon, stringResource(R.string.nothing_matches))
                    } else {
                        LazyVerticalGrid(
                            if (state.asList) GridCells.Fixed(1) else GridCells.Adaptive(104.dp),
                            Modifier.fillMaxSize(),
                            grid,
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item("summary", span = { GridItemSpan(maxLineSpan) }) { Summary(shown, state.type) }
                            items(shown, key = { it.id }) {
                                if (state.asList) ItemRow(it) { actions.onOpen(it.id) } else PosterCell(it) { actions.onOpen(it.id) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        query,
        onQuery,
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
        placeholder = { Text(stringResource(R.string.search_library)) },
        leadingIcon = { AppIcon(R.drawable.ic_search, null) },
        trailingIcon = { ActionIcon(R.drawable.ic_close, stringResource(R.string.close_search), onClose) },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
    )
}

@StringRes
private fun LibraryFilter.label() = when (this) {
    LibraryFilter.ALL -> R.string.filter_all
    LibraryFilter.MONITORED -> R.string.filter_monitored
    LibraryFilter.MISSING -> R.string.filter_missing
    LibraryFilter.UNMONITORED -> R.string.filter_unmonitored
}

@Composable
private fun Summary(items: List<ArrItem>, type: ServerType) {
    val missing = items.count { it.monitored && it.missing }
    val count = if (type == ServerType.SONARR) R.plurals.count_series else R.plurals.count_movies
    Text(
        listOfNotNull(
            pluralStringResource(count, items.size, items.size),
            missing.takeIf { it > 0 }?.let { stringResource(R.string.count_missing, it) },
            formatBytes(items.sumOf { it.sizeOnDisk }),
        ).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun GenreChip(state: LibraryUiState, onGenre: (String?) -> Unit) {
    val genres = remember(state.items) {
        state.items.flatMap { it.about.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    if (genres.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            state.genre != null,
            { open = true },
            { Text(state.genre ?: stringResource(R.string.genre)) },
            trailingIcon = { AppIcon(R.drawable.ic_expand_more, null, Modifier.size(18.dp)) },
        )
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.all_genres)) }, { open = false; onGenre(null) })
            genres.forEach { g -> DropdownMenuItem({ Text(g) }, { open = false; onGenre(g) }) }
        }
    }
}

@Composable
private fun Filters(state: LibraryUiState, actions: LibraryActions) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GenreChip(state, actions.onGenre)
        LibraryFilter.entries.forEach { f ->
            FilterChip(state.filter == f, { actions.onFilter(f) }, { Text(stringResource(f.label())) })
        }
    }
}

@Composable
private fun SortMenu(selected: LibrarySort, onSelect: (LibrarySort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionIcon(R.drawable.ic_sort, stringResource(R.string.sort), { open = true })
        DropdownMenu(open, { open = false }) {
            LibrarySort.entries.forEach { s ->
                val label = when (s) {
                    LibrarySort.TITLE -> R.string.sort_title
                    LibrarySort.ADDED -> R.string.sort_added
                    LibrarySort.RATING -> R.string.sort_rating
                    LibrarySort.YEAR -> R.string.sort_year
                    LibrarySort.SIZE -> R.string.sort_size
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(label),
                            color = if (s == selected) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        )
                    },
                    onClick = { open = false; onSelect(s) },
                )
            }
        }
    }
}

@Composable
private fun PosterCell(item: ArrItem, onClick: () -> Unit) {
    Column(Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            Poster(item.poster, item.title, Modifier.fillMaxSize())
            item.file?.resolutionLabel()?.let {
                Overlay(it, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
            if (item.rating > 0) {
                Overlay("★ ${formatRating(item.rating)}", Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            if (!item.monitored) {
                AppIcon(
                    R.drawable.ic_visibility_off,
                    stringResource(R.string.filter_unmonitored),
                    Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.Black.copy(alpha = 0.7f), CircleShape)
                        .padding(4.dp).size(16.dp),
                    Color.White,
                )
            }
        }
        if (item.filesExpected > 0) {
            LinearProgressIndicator(
                { item.files.toFloat() / item.filesExpected },
                Modifier.fillMaxWidth().padding(top = 4.dp),
                color = if (item.missing) MaterialTheme.colorScheme.primary else StatusColors.ok,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        Text(
            item.title,
            Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            listOfNotNull(
                item.year.takeIf { it > 0 }?.toString(),
                "${item.files}/${item.filesExpected}".takeIf { item.seasons.isNotEmpty() },
            ).joinToString(" · "),
            Modifier.padding(start = 2.dp, end = 2.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Readable on any artwork. */
@Composable
private fun Overlay(text: String, modifier: Modifier) =
    Tag(text, modifier, color = Color.White, container = Color.Black.copy(alpha = 0.7f))

@Composable
private fun ItemRow(item: ArrItem, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(item.poster, "", Modifier.width(64.dp).aspectRatio(2f / 3f))
            Column(Modifier.padding(start = 14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(item.year.takeIf { it > 0 }?.toString(), item.about.genres.take(2).joinToString(", ").takeIf { it.isNotBlank() })
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.rating > 0) Tag("★ ${formatRating(item.rating)}", color = StatusColors.warning)
                    item.file?.resolutionLabel()?.let { Tag(it) }
                    if (item.seasons.isNotEmpty()) {
                        Tag("${item.files}/${item.filesExpected}", color = if (item.missing) MaterialTheme.colorScheme.primary else StatusColors.ok)
                    } else if (item.missing) {
                        Tag(stringResource(R.string.tag_missing), color = MaterialTheme.colorScheme.primary)
                    }
                    if (item.sizeOnDisk > 0) Tag(formatBytes(item.sizeOnDisk))
                }
            }
            if (!item.monitored) {
                AppIcon(R.drawable.ic_visibility_off, stringResource(R.string.filter_unmonitored), Modifier.size(20.dp), MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/** "1920x1040" and "1920x800" are both 1080p: cropping changes the height, not the width. */
fun MediaFile.resolutionLabel(): String? {
    val (width, height) = resolution.split('x').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return null
    return when {
        width > 2600 || height > 1500 -> "4K"
        width > 1300 || height > 800 -> "1080p"
        width > 1000 || height > 600 -> "720p"
        else -> "SD"
    }
}

@Composable
private fun HistoryPage(state: LibraryUiState, actions: LibraryActions) {
    BackHandler(onBack = actions.onCloseHistory)
    AppScaffold(stringResource(R.string.history), actions.onMenu, onBack = actions.onCloseHistory) { padding ->
        val history = state.history
        when {
            history == null -> Loading(stringResource(R.string.loading_history), Modifier.padding(padding))
            state.historyError != null -> EmptyState(
                R.drawable.ic_error,
                stringResource(R.string.load_failed),
                Modifier.padding(padding),
                state.historyError.text(),
                stringResource(R.string.retry),
                actions.onOpenHistory,
            )
            history.isEmpty() -> EmptyState(R.drawable.ic_history, stringResource(R.string.history_empty), Modifier.padding(padding))
            else -> LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(history) { h ->
                    HistoryRow(h, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}
