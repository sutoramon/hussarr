package app.hussarr.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.Shared
import app.hussarr.data.ServerType
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.dashboard.DashboardScreen
import app.hussarr.ui.documents.DocumentsScreen
import app.hussarr.ui.downloads.DownloadsScreen
import app.hussarr.ui.library.LibraryScreen
import app.hussarr.ui.library.OpenRequest
import app.hussarr.ui.photos.PhotosScreen
import app.hussarr.ui.requests.RequestsScreen
import app.hussarr.ui.search.SearchScreen
import app.hussarr.ui.settings.SettingsScreen
import app.hussarr.ui.subtitles.SubtitlesScreen
import app.hussarr.ui.unraid.UnraidScreen
import kotlinx.coroutines.launch

/** Screens in menu order. One with [needs] is only listed when such a server exists. */
enum class Destination(@StringRes val label: Int, @DrawableRes val icon: Int, val needs: ServerType? = null) {
    HOME(R.string.nav_home, R.drawable.ic_home),
    SERIES(R.string.nav_series, R.drawable.ic_tv),
    MOVIES(R.string.nav_movies, R.drawable.ic_movie),
    DOWNLOADS(R.string.nav_downloads, R.drawable.ic_download),
    SEARCH(R.string.nav_search, R.drawable.ic_search),
    PHOTOS(R.string.nav_photos, R.drawable.ic_photo, ServerType.IMMICH),
    DOCUMENTS(R.string.nav_documents, R.drawable.ic_description, ServerType.PAPERLESS),
    UNRAID(R.string.nav_unraid, R.drawable.ic_storage, ServerType.UNRAID),
    REQUESTS(R.string.nav_requests, R.drawable.ic_playlist_add, ServerType.SEERR),
    SUBTITLES(R.string.nav_subtitles, R.drawable.ic_subtitles, ServerType.BAZARR),
    SETTINGS(R.string.nav_settings, R.drawable.ic_settings),
}

@Composable
fun HussarrApp(shared: Shared? = null, onSharedTaken: () -> Unit = {}, vm: AppViewModel = viewModel()) {
    val types by vm.types.collectAsStateWithLifecycle()
    // Kept back until it is known which servers there are.
    var forPage by remember { mutableStateOf<Pair<Destination, Shared>?>(null) }
    var current by rememberSaveable { mutableStateOf(Destination.HOME) }
    var openRequest by remember { mutableStateOf<OpenRequest?>(null) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val screens = rememberSaveableStateHolder()
    val send = { to: Destination, what: Shared ->
        forPage = to to what
        showQueue = false
        current = to
        onSharedTaken()
    }
    val known = types
    if (shared != null && known != null) {
        val targets = targets(shared, known)
        if (targets.size == 1) LaunchedEffect(shared) { send(targets.single(), shared) } else ShareDialog(targets, onSharedTaken) { send(it, shared) }
    }
    fun shareFor(page: Destination) = forPage?.takeIf { it.first == page }?.second
    val openMenu: () -> Unit = { scope.launch { drawer.open() } }

    // Handlers composed later win: open drawer, then the screen's own, then back to home.
    BackHandler(enabled = current != Destination.HOME) { current = Destination.HOME }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            DrawerContent(current, types.orEmpty()) {
                current = it
                scope.launch { drawer.close() }
            }
        },
    ) {
        screens.SaveableStateProvider(current.name) {
            when (current) {
                Destination.HOME -> DashboardScreen(
                    onMenu = openMenu,
                    onNavigate = { showQueue = false; current = it },
                    onOpenQueue = { showQueue = true; current = Destination.DOWNLOADS },
                    onOpenItem = {
                        openRequest = it
                        current = if (it.type == ServerType.SONARR) Destination.SERIES else Destination.MOVIES
                    },
                )
                Destination.SERIES, Destination.MOVIES -> LibraryScreen(
                    type = if (current == Destination.SERIES) ServerType.SONARR else ServerType.RADARR,
                    onMenu = openMenu,
                    onOpenSettings = { current = Destination.SETTINGS },
                    openRequest = openRequest,
                    onRequestHandled = { openRequest = null },
                )
                Destination.DOWNLOADS -> key(showQueue) {
                    DownloadsScreen(openMenu, { current = Destination.SETTINGS }, showQueue, shareFor(Destination.DOWNLOADS), { forPage = null })
                }
                Destination.SEARCH -> SearchScreen(openMenu, { current = Destination.SETTINGS })
                Destination.PHOTOS -> PhotosScreen(openMenu, shareFor(Destination.PHOTOS), { forPage = null })
                Destination.DOCUMENTS -> DocumentsScreen(openMenu, shareFor(Destination.DOCUMENTS), { forPage = null })
                Destination.UNRAID -> UnraidScreen(openMenu)
                Destination.REQUESTS -> RequestsScreen(openMenu)
                Destination.SUBTITLES -> SubtitlesScreen(openMenu)
                Destination.SETTINGS -> SettingsScreen(openMenu)
            }
        }
    }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
}

@Composable
fun DrawerContent(current: Destination, types: Set<ServerType>, onSelect: (Destination) -> Unit) {
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(
                Modifier.padding(start = 24.dp, top = 28.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(R.drawable.ic_launcher_monochrome, null, Modifier.size(48.dp), MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            }
            Destination.entries.filter { it.needs == null || it.needs in types }.forEach { d ->
                if (d == Destination.SETTINGS) {
                    HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 8.dp))
                }
                NavigationDrawerItem(
                    label = { Text(stringResource(d.label)) },
                    icon = { AppIcon(d.icon, null) },
                    selected = d == current,
                    onClick = { onSelect(d) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
