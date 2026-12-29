package app.hussarr.ui.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.net.Album
import app.hussarr.net.AlbumChoice
import app.hussarr.net.Artist
import app.hussarr.net.ArtistCandidate
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ChoiceField
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.PageState
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.ServerPage
import app.hussarr.ui.common.SwitchRow
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.text
import app.hussarr.ui.everywhere.Hit
import app.hussarr.ui.theme.StatusColors

data class MusicActions(
    val page: PageActions = PageActions(),
    val onOpen: (Long) -> Unit = {},
    val onClose: () -> Unit = {},
    val onReload: (Long) -> Unit = {},
    val onMonitorArtist: (Artist, Boolean) -> Unit = { _, _ -> },
    val onMonitorAlbum: (Album, Boolean) -> Unit = { _, _ -> },
    val onSearchArtist: (Artist) -> Unit = {},
    val onSearchAlbum: (Album) -> Unit = {},
    val onDelete: (Artist, Boolean) -> Unit = { _, _ -> },
    val onStartAdding: () -> Unit = {},
    val onCancelAdding: () -> Unit = {},
    val onFind: (String) -> Unit = {},
    val onChoose: (ArtistCandidate) -> Unit = {},
    val onForm: (ArtistForm) -> Unit = {},
    val onAdd: () -> Unit = {},
)

@Composable
fun MusicScreen(onMenu: () -> Unit, open: Hit.Music? = null, onOpened: () -> Unit = {}, vm: MusicViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    // Kept back until the servers are known.
    LaunchedEffect(open, state.servers) {
        if (open == null || state.servers.isEmpty()) return@LaunchedEffect
        vm.open(open.server.id, open.artist.id)
        onOpened()
    }
    MusicContent(
        state, pages,
        MusicActions(
            PageActions(onMenu, vm::selectServer, vm::refresh, vm::messageShown), vm::open, vm::close, vm::loadAlbums, vm::setMonitored, vm::setMonitored,
            vm::search, vm::search, vm::delete, vm::startAdding, vm::cancelAdding, vm::find, vm::choose, vm::setForm, vm::add,
        ),
    )
}

@Composable
fun MusicContent(state: PageState<List<Artist>>, pages: MusicPages, actions: MusicActions) {
    // Above the choice, so that closing an artist leads back to the same place.
    val grid = rememberLazyGridState()
    val artist = pages.artist?.let { id -> state.value?.firstOrNull { it.id == id } }
    when {
        pages.adding?.form != null -> FormPage(pages.adding.form, actions)
        pages.adding != null -> FindPage(pages.adding, actions)
        artist != null -> ArtistPage(artist, pages, state, actions)
        else -> Artists(state, grid, actions)
    }
}

@Composable
private fun Artists(state: PageState<List<Artist>>, grid: LazyGridState, actions: MusicActions) {
    var text by rememberSaveable { mutableStateOf("") }
    var missing by rememberSaveable { mutableStateOf(false) }
    ServerPage(
        stringResource(R.string.nav_music), state, actions.page,
        floatingActionButton = { if (state.value != null) FloatingActionButton(actions.onStartAdding) { AppIcon(R.drawable.ic_add, stringResource(R.string.add_artist)) } },
    ) { artists ->
        if (artists.isEmpty()) return@ServerPage EmptyState(R.drawable.ic_music, stringResource(R.string.no_artists), action = stringResource(R.string.add_artist), onAction = actions.onStartAdding)
        val shown = artists.filter { (!missing || it.missing) && it.name.contains(text.trim(), ignoreCase = true) }
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.fillMaxSize(), grid,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("head", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    state.error?.let { ErrorBanner(it.text()) }
                    OutlinedTextField(
                        text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.search_artists)) }, leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                        trailingIcon = { if (text.isNotEmpty()) ActionIcon(R.drawable.ic_close, stringResource(R.string.clear), { text = "" }) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                    )
                    FilterChip(missing, { missing = !missing }, { Text(stringResource(R.string.filter_missing)) })
                }
            }
            items(shown, key = { it.id }) { a ->
                Column(Modifier.clip(MaterialTheme.shapes.medium).clickable { actions.onOpen(a.id) }) {
                    Poster(a.poster, a.name, Modifier.fillMaxWidth().aspectRatio(1f))
                    if (a.tracksExpected > 0) {
                        LinearProgressIndicator(
                            { a.tracks.toFloat() / a.tracksExpected }, Modifier.fillMaxWidth().padding(top = 4.dp),
                            color = if (a.missing) StatusColors.warning else StatusColors.ok, drawStopIndicator = {},
                        )
                    }
                    Text(a.name, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(R.string.tracks_of, a.tracks, a.tracksExpected), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistPage(a: Artist, pages: MusicPages, state: PageState<List<Artist>>, actions: MusicActions) {
    BackHandler(onBack = actions.onClose)
    var deleting by remember { mutableStateOf(false) }
    var whole by remember { mutableStateOf(false) }
    AppScaffold(
        a.name, {}, onBack = actions.onClose, message = state.message, onMessageShown = actions.page.onMessageShown,
        actions = {
            ActionIcon(
                if (a.monitored) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark, stringResource(if (a.monitored) R.string.stop_monitoring else R.string.start_monitoring),
                { actions.onMonitorArtist(a, !a.monitored) },
            )
            ActionIcon(R.drawable.ic_delete, stringResource(R.string.delete), { deleting = true })
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row {
                    Poster(a.poster, a.name, Modifier.size(120.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.tracks_of, a.tracks, a.tracksExpected), style = MaterialTheme.typography.titleMedium)
                        Text(
                            listOf(formatBytes(a.sizeOnDisk), a.genres.take(3).joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton({ actions.onSearchArtist(a) }, enabled = "search" !in state.busy) {
                            AppIcon(R.drawable.ic_search, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.search_missing))
                        }
                    }
                }
            }
            if (a.overview.isNotBlank()) {
                item {
                    Text(
                        a.overview, Modifier.clickable { whole = !whole }, style = MaterialTheme.typography.bodyMedium, maxLines = if (whole) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val albums = pages.albums
            when {
                albums == null && pages.albumsError != null -> item {
                    ErrorBanner(pages.albumsError.text())
                    TextButton({ actions.onReload(a.id) }) { Text(stringResource(R.string.retry)) }
                }
                albums == null -> item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() } }
                else -> items(albums, key = { it.id }) { AlbumRow(it, "search" !in state.busy, actions) }
            }
        }
    }
    if (deleting) DeleteDialog(a, { deleting = false }) { files -> deleting = false; actions.onDelete(a, files) }
}

@Composable
private fun AlbumRow(album: Album, free: Boolean, actions: MusicActions) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(album.cover, "", Modifier.size(56.dp), 6.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(album.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val whole = album.tracksExpected > 0 && album.tracks >= album.tracksExpected
                Text(
                    listOfNotNull(album.released?.year?.toString(), album.type.ifBlank { null }, stringResource(R.string.tracks_of, album.tracks, album.tracksExpected)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (whole) StatusColors.ok else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ActionIcon(R.drawable.ic_search, stringResource(R.string.search_album), { if (free) actions.onSearchAlbum(album) })
            ActionIcon(
                if (album.monitored) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark, stringResource(if (album.monitored) R.string.stop_monitoring else R.string.start_monitoring),
                { actions.onMonitorAlbum(album, !album.monitored) },
            )
        }
    }
}

@Composable
private fun DeleteDialog(a: Artist, onDismiss: () -> Unit, onDelete: (Boolean) -> Unit) {
    var files by remember { mutableStateOf(false) }
    AlertDialog(
        onDismiss,
        { TextButton({ onDelete(files) }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.delete_artist, a.name)) },
        text = {
            Row(Modifier.fillMaxWidth().toggleable(files, role = Role.Checkbox) { files = it }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(files, null)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.delete_files_too))
            }
        },
    )
}

@Composable
private fun FindPage(search: ArtistSearch, actions: MusicActions) {
    BackHandler(onBack = actions.onCancelAdding)
    AppScaffold(stringResource(R.string.add_artist), {}, onBack = actions.onCancelAdding) { padding ->
        Column(Modifier.padding(padding)) {
            OutlinedTextField(
                search.text, actions.onFind, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text(stringResource(R.string.artist_name)) },
                leadingIcon = { AppIcon(R.drawable.ic_search, null) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
            )
            val found = search.found
            when {
                search.error != null -> ErrorBanner(search.error.text(), Modifier.padding(16.dp))
                found == null && search.loading -> Loading(stringResource(R.string.loading))
                found == null -> Unit
                found.isEmpty() -> EmptyState(R.drawable.ic_search, stringResource(R.string.no_matches))
                else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (search.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    items(found) { c ->
                        Surface({ actions.onChoose(c) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Poster(c.artist.poster, "", Modifier.size(64.dp), 6.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(c.artist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (c.libraryId != null) stringResource(R.string.in_library) else c.artist.genres.take(3).joinToString(", ").ifBlank { c.artist.overview },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (c.libraryId != null) StatusColors.ok else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val AlbumChoice.label: Int
    get() = when (this) {
        AlbumChoice.ALL -> R.string.albums_all
        AlbumChoice.FUTURE -> R.string.albums_future
        AlbumChoice.LATEST -> R.string.albums_latest
        AlbumChoice.FIRST -> R.string.albums_first
        AlbumChoice.NONE -> R.string.albums_none
    }

@Composable
private fun FormPage(form: ArtistForm, actions: MusicActions) {
    BackHandler(onBack = actions.onCancelAdding)
    AppScaffold(form.candidate.artist.name, {}, onBack = actions.onCancelAdding) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            form.error?.let { ErrorBanner(it.text()) }
            val o = form.options
            if (o == null) {
                if (form.error == null) Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            ChoiceField(stringResource(R.string.quality_profile), o.quality, form.quality, { it.name }, { actions.onForm(form.copy(quality = it)) })
            ChoiceField(stringResource(R.string.metadata_profile), o.metadata, form.metadata, { it.name }, { actions.onForm(form.copy(metadata = it)) })
            ChoiceField(stringResource(R.string.root_folder), o.folders, form.folder, { "${it.path} (${formatBytes(it.freeBytes)})" }, { actions.onForm(form.copy(folder = it)) })
            ChoiceField(stringResource(R.string.albums_to_get), AlbumChoice.entries, form.albums, { stringResource(it.label) }, { actions.onForm(form.copy(albums = it)) })
            SwitchRow(stringResource(R.string.search_at_once), form.search, { actions.onForm(form.copy(search = it)) })
            Button(actions.onAdd, Modifier.fillMaxWidth(), enabled = form.ready) { Text(stringResource(R.string.add_to_library)) }
        }
    }
}
