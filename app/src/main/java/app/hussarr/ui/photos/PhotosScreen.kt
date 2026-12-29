package app.hussarr.ui.photos

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.Shared
import app.hussarr.data.AppSettings
import app.hussarr.data.PhotoLayout
import app.hussarr.data.ServerConfig
import app.hussarr.net.ImmichImage
import app.hussarr.net.Photo
import app.hussarr.net.PhotoAlbum
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PhotoMemory
import app.hussarr.net.PhotoMonth
import app.hussarr.net.PhotoPerson
import app.hussarr.net.PhotoPlace
import app.hussarr.net.PhotoSize
import app.hussarr.net.SharedLink
import app.hussarr.shareText
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.CheckItem
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.ServerPicker
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.text
import app.hussarr.ui.everywhere.Hit
import coil.compose.AsyncImage
import java.time.LocalDate
import java.time.LocalDateTime

data class PhotosActions(
    val onMenu: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onTab: (PhotosTab) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onNeed: (PhotoMonth) -> Unit = {},
    val onMore: () -> Unit = {},
    val onOpenAlbum: (PhotoAlbum) -> Unit = {},
    val onOpenMemory: (PhotoMemory) -> Unit = {},
    /** Opens the search page with this filter. */
    val onOpenSearch: (PhotoFilter) -> Unit = {},
    val onSearch: (PhotoFilter) -> Unit = {},
    val onClose: () -> Unit = {},
    val onView: (Int) -> Unit = {},
    val onCloseViewer: () -> Unit = {},
    val onDetails: (Photo) -> Unit = {},
    val onChangeSettings: ((AppSettings) -> AppSettings) -> Unit = {},
    val onOpenArchive: () -> Unit = {},
    val onOpenTrash: () -> Unit = {},
    val onToggle: (Photo) -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onFavorite: (List<Photo>, Boolean) -> Unit = { _, _ -> },
    val onArchive: (List<Photo>, Boolean) -> Unit = { _, _ -> },
    val onTrash: (List<Photo>) -> Unit = {},
    val onRestore: (List<Photo>) -> Unit = {},
    val onNeedAlbums: () -> Unit = {},
    val onAddToAlbum: (List<Photo>, PhotoAlbum) -> Unit = { _, _ -> },
    val onRemoveFromAlbum: (List<Photo>, PhotoAlbum) -> Unit = { _, _ -> },
    val onCreateAlbum: (String, List<Photo>) -> Unit = { _, _ -> },
    val onRenameAlbum: (PhotoAlbum, String) -> Unit = { _, _ -> },
    val onDeleteAlbum: (PhotoAlbum) -> Unit = {},
    val onRenamePerson: (PhotoPerson, String) -> Unit = { _, _ -> },
    val onMergePeople: (PhotoPerson, PhotoPerson) -> Unit = { _, _ -> },
    val onDescribe: (Photo, String) -> Unit = { _, _ -> },
    val onDate: (Photo, LocalDateTime) -> Unit = { _, _ -> },
    val onFindPlaces: (String) -> Unit = {},
    val onPlace: (List<Photo>, PhotoPlace) -> Unit = { _, _ -> },
    val onPickUpload: () -> Unit = {},
    val onCancelUpload: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
    val onToggleAll: (List<Photo>) -> Unit = {},
    val onShare: (List<Photo>, PhotoAlbum?, Int?, Boolean) -> Unit = { _, _, _, _ -> },
    val onLoadLinks: () -> Unit = {},
    val onDeleteLink: (SharedLink) -> Unit = {},
    val onSendLink: (String) -> Unit = {},
)

@Composable
fun PhotosScreen(onMenu: () -> Unit, shared: Shared? = null, onSharedTaken: () -> Unit = {}, open: Hit.Picture? = null, onOpened: () -> Unit = {}, vm: PhotosViewModel = viewModel()) {
    LaunchedEffect(open) {
        if (open == null) return@LaunchedEffect
        if (vm.state.value.server != open.server) vm.selectServer(open.server)
        vm.closeAll()
        vm.openSearch(PhotoFilter(text = open.text))
        onOpened()
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var picked by remember { mutableStateOf<List<Uri>>(emptyList()) }
    LaunchedEffect(shared) {
        if (shared == null) return@LaunchedEffect
        // What another app shares goes to the library, not to an album that happens to be open.
        vm.closeAll()
        picked = shared.files
        onSharedTaken()
    }
    val context = LocalContext.current
    LaunchedEffect(state.newLink) {
        state.newLink?.let { shareText(context, it) }
        vm.linkTaken()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked = it }
    PhotosContent(
        state,
        settings,
        PhotosActions(
            onMenu, vm::selectServer, vm::setTab, vm::refresh, vm::need, vm::more, vm::openAlbum, vm::openMemory, vm::openSearch,
            { vm.search(it) }, vm::close, vm::view, vm::closeViewer, vm::loadDetails, vm::changeSettings,
            vm::openArchive, vm::openTrash, vm::toggle, vm::clearSelection, vm::favorite, vm::archive, vm::trash, vm::restore, vm::needAlbums,
            vm::addToAlbum, vm::removeFromAlbum, vm::createAlbum, vm::renameAlbum, vm::deleteAlbum, vm::renamePerson, vm::mergePeople,
            vm::describe, vm::setDate, vm::findPlaces, vm::setPlace,
            onPickUpload = { runCatching { picker.launch(arrayOf("image/*", "video/*")) }.onFailure { vm.noPicker() } },
            vm::cancelUpload, vm::messageShown,
            vm::toggleAll, vm::share, vm::loadLinks, vm::deleteLink, { shareText(context, it) },
        ),
    )
    // The dialog forgets the choice before it confirms.
    val files = picked
    if (files.isNotEmpty()) {
        val album = (state.opened?.source as? PhotoSource.Album)?.album
        ConfirmDialog(
            stringResource(R.string.upload_photos_title, files.size),
            listOfNotNull(album?.let { stringResource(R.string.upload_to_album, it.name) }, stringResource(R.string.upload_photos_body)).joinToString("\n\n"),
            stringResource(R.string.upload),
            { picked = emptyList() },
            dangerous = false,
        ) { vm.upload(files) }
    }
}

@Composable
fun PhotosContent(state: PhotosUiState, settings: AppSettings, actions: PhotosActions) {
    val server = state.server ?: return
    // Kept here, so closing a photo or an album returns to the same place.
    val timelineList = rememberLazyListState()
    val opened = state.opened
    val openedList = key(opened?.source) { rememberLazyListState() }
    when {
        state.viewing != null -> PhotoViewer(server, state, state.viewing, actions)
        opened?.source is PhotoSource.Search -> SearchPage(server, state, opened, opened.source.filter, settings, openedList, actions)
        opened != null -> OpenedPage(server, state, opened, settings, openedList, actions)
        else -> MainPage(server, state, settings, timelineList, actions)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainPage(server: ServerConfig, state: PhotosUiState, settings: AppSettings, list: LazyListState, actions: PhotosActions) {
    var jump by remember { mutableStateOf<LocalDate?>(null) }
    val selecting = state.selected.isNotEmpty()
    var naming by remember { mutableStateOf(false) }
    BackHandler(enabled = selecting, onBack = actions.onClearSelection)
    AppScaffold(
        if (selecting) selectedCount(state) else stringResource(R.string.nav_photos),
        actions.onMenu,
        onBack = actions.onClearSelection.takeIf { selecting },
        message = state.message,
        onMessageShown = actions.onMessageShown,
        subtitle = { if (!selecting) ServerPicker(state.servers, server, actions.onSelectServer) },
        floatingActionButton = {
            if (state.tab == PhotosTab.TIMELINE) {
                UploadButton(state, actions)
            } else if (state.tab == PhotosTab.ALBUMS && state.can.createAlbum) {
                FloatingActionButton({ naming = true }) { AppIcon(R.drawable.ic_add, stringResource(R.string.new_album)) }
            }
        },
        actions = {
            if (selecting) {
                PhotoButtons(server, state, state.selected.values.toList(), actions)
                return@AppScaffold
            }
            if (state.tab == PhotosTab.TIMELINE) {
                YearMenu(state.timeline) { jump = it }
                LayoutMenu(settings, actions.onChangeSettings)
            }
            if (state.tab != PhotosTab.SERVER) {
                ActionIcon(R.drawable.ic_search, stringResource(R.string.search_photos), { actions.onOpenSearch(PhotoFilter()) })
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            PrimaryTabRow(state.tab.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                PhotosTab.entries.forEach { tab ->
                    val label = when (tab) {
                        PhotosTab.TIMELINE -> R.string.timeline
                        PhotosTab.ALBUMS -> R.string.albums
                        PhotosTab.PEOPLE -> R.string.people
                        PhotosTab.SERVER -> R.string.server
                    }
                    Tab(
                        tab == state.tab,
                        { actions.onTab(tab) },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        // The usual text slot has wide margins, which four tabs have no room for.
                        Text(
                            stringResource(label),
                            Modifier.padding(horizontal = 2.dp, vertical = 14.dp),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            state.upload?.let { UploadBanner(it, actions.onCancelUpload) }
            PullToRefreshBox(state.refreshing, actions.onRefresh, Modifier.fillMaxSize()) {
                when (state.tab) {
                    PhotosTab.TIMELINE -> PhotoList(server, state.timeline, settings, list, actions, state, jump, { jump = null }) {
                        Memories(server, state.memories, actions.onOpenMemory)
                    }
                    PhotosTab.ALBUMS -> AlbumsGrid(server, state, actions)
                    PhotosTab.PEOPLE -> PeopleGrid(server, state, actions)
                    PhotosTab.SERVER -> ServerTab(state.info, state.can, actions.onRefresh)
                }
            }
        }
    }
    if (naming) NameDialog(R.string.new_album, "", R.string.create, { naming = false }) { actions.onCreateAlbum(it, emptyList()) }
}

@Composable
internal fun selectedCount(state: PhotosUiState): String = pluralStringResource(R.plurals.photo_items, state.selected.size, state.selected.size)

@Composable
private fun UploadButton(state: PhotosUiState, actions: PhotosActions) {
    if (!state.can.upload || state.upload != null || state.selected.isNotEmpty()) return
    FloatingActionButton(actions.onPickUpload) { AppIcon(R.drawable.ic_upload, stringResource(R.string.upload_photos)) }
}

/** An album, a memory, the archive or the trash. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenedPage(
    server: ServerConfig, state: PhotosUiState, timeline: Timeline, settings: AppSettings, list: LazyListState, actions: PhotosActions,
) {
    BackHandler(onBack = actions.onClose)
    val selecting = state.selected.isNotEmpty()
    BackHandler(enabled = selecting, onBack = actions.onClearSelection)
    val album = (timeline.source as? PhotoSource.Album)?.album
    AppScaffold(
        if (selecting) selectedCount(state) else when (val source = timeline.source) {
            PhotoSource.Archive -> stringResource(R.string.archive_page)
            PhotoSource.Trash -> stringResource(R.string.trash)
            is PhotoSource.Album -> source.album.name.ifBlank { stringResource(R.string.no_title) }
            is PhotoSource.Memory -> yearsAgo(source.memory.year)
            else -> ""
        },
        {},
        onBack = if (selecting) actions.onClearSelection else actions.onClose,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        floatingActionButton = { if (album != null && state.can.addToAlbum) UploadButton(state, actions) },
        subtitle = {
            if (!selecting) Text(
                pluralStringResource(R.plurals.photo_items, timeline.total, timeline.total),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        actions = {
            if (selecting) {
                PhotoButtons(server, state, state.selected.values.toList(), actions)
            } else {
                LayoutMenu(settings, actions.onChangeSettings)
                if (album != null) AlbumMenu(album, state, actions)
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            state.upload?.let { UploadBanner(it, actions.onCancelUpload) }
            PullToRefreshBox(state.refreshing, actions.onRefresh, Modifier.fillMaxSize()) {
                PhotoList(server, timeline, settings, list, actions, state)
            }
        }
    }
}

@Composable
internal fun yearsAgo(year: Int): String {
    val years = (LocalDate.now().year - year).coerceAtLeast(1)
    return pluralStringResource(R.plurals.years_ago, years, years)
}

/** Jumps far back without scrolling through everything. */
@Composable
private fun YearMenu(timeline: Timeline, onJump: (LocalDate) -> Unit) {
    val months = timeline.months.orEmpty()
    val first = remember(months) { months.map { it.date }.distinctBy { it.year } }
    if (first.size < 2) return
    var open by remember { mutableStateOf(false) }
    Box {
        ActionIcon(R.drawable.ic_event, stringResource(R.string.jump_to_year), { open = true })
        DropdownMenu(open, { open = false }) {
            first.forEach { month -> DropdownMenuItem({ Text("${month.year}") }, { open = false; onJump(month) }) }
        }
    }
}

@Composable
internal fun LayoutMenu(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionIcon(R.drawable.ic_view_comfy, stringResource(R.string.view_mode), { open = true })
        DropdownMenu(open, { open = false }) {
            PhotoLayout.entries.forEach { layout ->
                CheckItem(stringResource(layout.label()), layout == settings.photoLayout) {
                    open = false
                    onChange { it.copy(photoLayout = layout) }
                }
            }
            HorizontalDivider()
            CheckItem(stringResource(R.string.group_by_day), settings.photosByDay) {
                open = false
                onChange { it.copy(photosByDay = !it.photosByDay) }
            }
        }
    }
}

private fun PhotoLayout.label() = when (this) {
    PhotoLayout.SMALL -> R.string.layout_small
    PhotoLayout.MEDIUM -> R.string.layout_medium
    PhotoLayout.LARGE -> R.string.layout_large
    PhotoLayout.MOSAIC -> R.string.layout_mosaic
    PhotoLayout.LIST -> R.string.layout_list
}

@Composable
private fun Memories(server: ServerConfig, memories: List<PhotoMemory>, onOpen: (PhotoMemory) -> Unit) {
    if (memories.isEmpty()) return
    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(memories, key = { it.id }) { memory ->
            Box(
                Modifier.size(116.dp, 156.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onOpen(memory) },
            ) {
                AsyncImage(ImmichImage(server, memory.photos.first().id, PhotoSize.THUMBNAIL), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
                Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                    Text(yearsAgo(memory.year), style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text("${memory.year}", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
    }
}

/** What to show before a list has anything in it. */
@Composable
internal fun <T> Loaded(items: List<T>?, error: UiText?, empty: String, onRetry: () -> Unit, content: @Composable (List<T>) -> Unit) = when {
    items == null && error != null ->
        EmptyState(R.drawable.ic_error, stringResource(R.string.load_failed), body = error.text(), action = stringResource(R.string.retry), onAction = onRetry)
    items == null -> Loading(stringResource(R.string.loading))
    items.isEmpty() -> EmptyState(R.drawable.ic_photo, empty)
    else -> content(items)
}

@Composable
private fun AlbumsGrid(server: ServerConfig, state: PhotosUiState, actions: PhotosActions) = Column {
    var links by remember { mutableStateOf(false) }
    if (links) LinksSheet(state, actions) { links = false }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Shelf(R.drawable.ic_favorite, R.string.favorites) { actions.onOpenSearch(PhotoFilter(favorites = true)) }
        if (state.can.seeLinks) Shelf(R.drawable.ic_share, R.string.shared_links) { links = true }
        Shelf(R.drawable.ic_archive, R.string.archive_page, actions.onOpenArchive)
        Shelf(R.drawable.ic_delete, R.string.trash, actions.onOpenTrash)
    }
    Loaded(state.albums, state.albumsError, stringResource(R.string.no_albums), actions.onRefresh) { albums ->
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(albums, key = { it.id }) { album -> AlbumCard(server, album) { actions.onOpenAlbum(album) } }
        }
    }
}

/** Photos that are kept apart from the albums. */
@Composable
private fun Shelf(icon: Int, label: Int, onClick: () -> Unit) =
    AssistChip(onClick, { Text(stringResource(label)) }, leadingIcon = { AppIcon(icon, null, Modifier.size(18.dp)) })

@Composable
private fun AlbumCard(server: ServerConfig, album: PhotoAlbum, onClick: () -> Unit) {
    Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            if (album.coverId.isNotBlank()) {
                AsyncImage(ImmichImage(server, album.coverId, PhotoSize.THUMBNAIL), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (album.shared) {
                Tag(
                    stringResource(R.string.shared), Modifier.align(Alignment.BottomStart).padding(8.dp),
                    color = Color.White, container = Color.Black.copy(alpha = 0.7f),
                )
            }
        }
        Text(
            album.name.ifBlank { stringResource(R.string.no_title) },
            Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            pluralStringResource(R.plurals.photo_items, album.count, album.count),
            Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PeopleGrid(server: ServerConfig, state: PhotosUiState, actions: PhotosActions) =
    Loaded(state.people, state.peopleError, stringResource(R.string.no_people), actions.onRefresh) { people ->
        LazyVerticalGrid(
            GridCells.Adaptive(96.dp),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(people, key = { it.id }) { person ->
                Column(
                    Modifier.clip(MaterialTheme.shapes.medium).clickable { actions.onOpenSearch(PhotoFilter(person = person)) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AsyncImage(
                        ImmichImage(server, person.id, PhotoSize.FACE),
                        person.name.ifBlank { stringResource(R.string.unnamed_person) },
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentScale = ContentScale.Crop,
                    )
                    if (person.name.isNotBlank()) {
                        Text(
                            person.name,
                            Modifier.padding(vertical = 6.dp),
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
