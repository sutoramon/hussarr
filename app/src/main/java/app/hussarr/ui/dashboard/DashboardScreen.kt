package app.hussarr.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.HomeLayout
import app.hussarr.data.HomeSection
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.data.WakeDevice
import app.hussarr.net.ArrEpisode
import app.hussarr.net.ArrHistoryEntry
import app.hussarr.net.ArrItem
import app.hussarr.net.DownloadJob
import app.hussarr.net.Http
import app.hussarr.net.ImmichImage
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.Photo
import app.hussarr.net.PhotoSize
import app.hussarr.net.PlayingSession
import app.hussarr.net.ServiceInfo
import app.hussarr.net.UnraidLoad
import app.hussarr.net.UnraidStorage
import app.hussarr.ui.Destination
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.dayLabel
import app.hussarr.ui.common.formatAgo
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.formatCount
import app.hussarr.ui.common.formatRating
import app.hussarr.ui.common.formatSpeed
import app.hussarr.ui.common.icon
import app.hussarr.ui.common.relativeTime
import app.hussarr.ui.common.text
import app.hussarr.ui.common.toUiText
import app.hussarr.ui.everywhere.EverywhereScreen
import app.hussarr.ui.everywhere.Hit
import app.hussarr.ui.library.OpenRequest
import app.hussarr.ui.monitors.monitorSummary
import app.hussarr.ui.photos.photoLabel
import app.hussarr.ui.settings.DiagnosisScreen
import app.hussarr.ui.smarthome.EntityCard
import app.hussarr.ui.smarthome.CardRows
import app.hussarr.ui.smarthome.SmartHomeActions
import app.hussarr.ui.theme.StatusColors
import coil.compose.AsyncImage

@Composable
fun DashboardScreen(
    onMenu: () -> Unit,
    onNavigate: (Destination) -> Unit,
    onOpenItem: (OpenRequest) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenHit: (Hit) -> Unit = {},
    vm: DashboardViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var customizing by rememberSaveable { mutableStateOf(false) }
    var diagnosing by rememberSaveable { mutableStateOf(false) }
    // Stays open, so that coming back from a result leads to the others.
    var searching by rememberSaveable { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.watch() } }
    if (searching) {
        EverywhereScreen({ searching = false }, onOpenHit)
    } else if (diagnosing) {
        DiagnosisScreen({ diagnosing = false })
    } else if (customizing) {
        CustomizeScreen(settings.home, state.servers.orEmpty(), vm::changeLayout) {
            customizing = false
            // Sections that were just turned on have nothing yet.
            vm.refresh()
        }
    } else {
        DashboardContent(
            state, onMenu, vm::refresh, onNavigate, onOpenItem, onOpenQueue, vm::startDemo, vm::endDemo, settings.home, { customizing = true }, { diagnosing = true },
            vm::control, vm::messageShown, settings.wake, vm::wake, { searching = true },
            { server ->
                SmartHomeActions(
                    PageActions(), { e, on -> vm.control(server) { setOn(e, on) } }, { e -> vm.control(server) { stop(e) } }, { e -> vm.control(server) { press(e) } },
                    { e, percent -> vm.control(server) { setBrightness(e, percent) } }, { e, degrees -> vm.control(server) { setTarget(e, degrees) } }, { vm.toggleFavorite(server, it) },
                    { onNavigate(Destination.SMART_HOME) }, { onNavigate(Destination.SMART_HOME) },
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardContent(
    state: DashboardUiState,
    onMenu: () -> Unit,
    onRefresh: () -> Unit,
    onNavigate: (Destination) -> Unit,
    onOpenItem: (OpenRequest) -> Unit,
    onOpenQueue: () -> Unit,
    onStartDemo: () -> Unit = {},
    onEndDemo: () -> Unit = {},
    layout: HomeLayout = HomeLayout(),
    onCustomize: () -> Unit = {},
    onDiagnose: () -> Unit = {},
    onControl: (PlayingSession, Boolean) -> Unit = { _, _ -> },
    onMessageShown: () -> Unit = {},
    wake: List<WakeDevice> = emptyList(),
    onWake: (WakeDevice) -> Unit = {},
    onSearch: () -> Unit = {},
    devices: (ServerConfig) -> SmartHomeActions = { SmartHomeActions() },
) {
    AppScaffold(
        stringResource(R.string.nav_home),
        onMenu,
        message = state.message,
        onMessageShown = onMessageShown,
        subtitle = {
            state.kept.values.minOrNull()?.let {
                Text(
                    stringResource(R.string.data_from, formatAgo(it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        actions = {
            if (!state.servers.isNullOrEmpty()) {
                ActionIcon(R.drawable.ic_search, stringResource(R.string.search_everywhere), onSearch)
                ActionIcon(R.drawable.ic_edit, stringResource(R.string.customize_home), onCustomize)
            }
        },
    ) { padding ->
        val servers = state.servers ?: return@AppScaffold
        if (servers.isEmpty()) {
            Column(Modifier.padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(
                    R.drawable.ic_dns,
                    stringResource(R.string.welcome_title),
                    Modifier.weight(1f),
                    stringResource(R.string.welcome_body),
                    stringResource(R.string.add_server),
                ) { onNavigate(Destination.SETTINGS) }
                TextButton(onStartDemo, Modifier.padding(bottom = 24.dp)) { Text(stringResource(R.string.try_demo)) }
            }
            return@AppScaffold
        }
        PullToRefreshBox(state.refreshing, onRefresh, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.isDemo) item("demo") { DemoNote(onEndDemo) }
                val lost = state.unreachable
                if (lost.size > 1) item("unreachable") { Unreachable(lost, onRefresh, onDiagnose) }
                if (state.problemCount > 0) item("problems") { Problems(state.problemCount, onOpenQueue) }
                val open = { r: RecentItem -> onOpenItem(OpenRequest(r.server.serverType, r.server.id, r.item.id)) }
                val hero = if (layout.shows(HomeSection.NEWEST)) state.recent.firstOrNull { it.item.fanart.isNotBlank() } else null
                layout.sections.forEach { section ->
                    // A section without content is left out.
                    when (section) {
                        HomeSection.NEWEST -> if (hero != null) item("hero") { Hero(hero.item) { open(hero) } }
                        HomeSection.PLAYING -> if (state.nowPlaying.isNotEmpty()) item("playing") { NowPlaying(state.nowPlaying, onControl) }
                        HomeSection.SERVICES -> {
                            val tiles = layout.arrange(servers).filter { it.id !in layout.hiddenTiles }
                            if (tiles.isNotEmpty()) item("services") { Services(tiles, state, layout.compactTiles, onNavigate) }
                        }
                        HomeSection.SYSTEM -> if (state.loads.isNotEmpty()) {
                            item("system") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SectionHeader(stringResource(R.string.server_load))
                                    servers.forEach { s -> state.loads[s.id]?.let { LoadCard(s.displayName, it) { onNavigate(Destination.UNRAID) } } }
                                }
                            }
                        }
                        HomeSection.WAKE -> if (wake.isNotEmpty()) item("wake") { Wake(wake, onWake) }
                        HomeSection.SMART_HOME -> servers.forEach { s ->
                            val list = state.devices[s.id].orEmpty()
                            val cards = state.cards[s.id]
                            if (list.isEmpty() && cards == null) return@forEach
                            item("devices-${s.id}") {
                                SectionHeader(stringResource(R.string.nav_smart_home), action = stringResource(R.string.see_all)) { onNavigate(Destination.SMART_HOME) }
                            }
                            if (cards != null) item("cards-${s.id}") { CardRows(cards.first, cards.second, devices(s)) }
                            items(list, key = { "device-${s.id}-${it.id}" }) { EntityCard(it, true, false, devices(s)) }
                        }
                        HomeSection.DOWNLOADS -> if (state.active.isNotEmpty()) {
                            item("active") { ActiveDownloads(state.active) { onNavigate(Destination.DOWNLOADS) } }
                        }
                        HomeSection.RECENT -> {
                            val others = state.recent.filter { it != hero }
                            if (others.isNotEmpty()) item("recent") { Recent(others, open) }
                        }
                        HomeSection.UPCOMING -> if (state.upcoming.isNotEmpty()) item("upcoming") { Upcoming(state.upcoming) }
                        HomeSection.PHOTOS -> if (state.latestPhotos.isNotEmpty()) {
                            item("photos") { LatestPhotos(state.latestPhotos) { onNavigate(Destination.PHOTOS) } }
                        }
                        HomeSection.STORAGE -> if (state.storage.isNotEmpty()) {
                            item("storage") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SectionHeader(stringResource(R.string.storage))
                                    servers.forEach { s -> state.storage[s.id]?.let { StorageCard(s.displayName, it) { onNavigate(Destination.UNRAID) } } }
                                }
                            }
                        }
                        HomeSection.HISTORY -> if (state.history.isNotEmpty()) item("history") { History(state.history) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Wake(devices: List<WakeDevice>, onWake: (WakeDevice) -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.wake_up))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            devices.forEach { d ->
                AssistChip({ onWake(d) }, { Text(d.name.ifBlank { d.mac }) }, leadingIcon = { AppIcon(R.drawable.ic_power, null, Modifier.size(18.dp)) })
            }
        }
    }
}

@Composable
private fun DemoNote(onEnd: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_science, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.demo_note), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onEnd) { Text(stringResource(R.string.demo_end)) }
        }
    }
}

@Composable
private fun Hero(item: ArrItem, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(item.fanart, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f)),
            ),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(
                stringResource(R.string.newly_added),
                style = MaterialTheme.typography.labelMedium,
                color = StatusColors.onArtworkAccent,
            )
            Text(
                item.title,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.year > 0) {
                    Text("${item.year}", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    Spacer(Modifier.width(12.dp))
                }
                if (item.rating > 0) {
                    AppIcon(R.drawable.ic_star, null, Modifier.size(16.dp), StatusColors.star)
                    Spacer(Modifier.width(4.dp))
                    Text(formatRating(item.rating), style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun Services(servers: List<ServerConfig>, state: DashboardUiState, compact: Boolean, onNavigate: (Destination) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.services))
        val columns = if (compact) 3 else 2
        servers.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { s ->
                    val status = state.status[s.id]
                    val target = if (status?.isFailure == true) Destination.SETTINGS else s.serverType.destination
                    ServiceTile(s, status, s.id in state.trying, if (compact) null else tileText(s, status, state), target?.let { { onNavigate(it) } }, Modifier.weight(1f))
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private val ServerType.destination: Destination?
    get() = when (this) {
        ServerType.SONARR -> Destination.SERIES
        ServerType.RADARR -> Destination.MOVIES
        ServerType.QBITTORRENT, ServerType.SABNZBD -> Destination.DOWNLOADS
        ServerType.JACKETT, ServerType.PROWLARR -> Destination.SEARCH
        ServerType.SEERR -> Destination.REQUESTS
        ServerType.BAZARR -> Destination.SUBTITLES
        ServerType.UNRAID -> Destination.UNRAID
        ServerType.IMMICH -> Destination.PHOTOS
        ServerType.PAPERLESS -> Destination.DOCUMENTS
        ServerType.LIDARR -> Destination.MUSIC
        ServerType.HOME_ASSISTANT -> Destination.SMART_HOME
        ServerType.UPTIME_KUMA -> Destination.MONITORS
        ServerType.ADGUARD, ServerType.PIHOLE -> Destination.DNS
        ServerType.EMBY, ServerType.JELLYFIN -> null
    }

@Composable
private fun ServiceTile(
    s: ServerConfig,
    status: Result<ServiceInfo>?,
    trying: Boolean,
    /** Null for a small tile, which only has the name and the state. */
    text: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier,
) {
    val color = when {
        status == null || (trying && status.isFailure) -> MaterialTheme.colorScheme.outline
        status.isSuccess -> StatusColors.ok
        else -> MaterialTheme.colorScheme.error
    }
    Surface(
        onClick = onClick ?: {},
        modifier = modifier,
        enabled = onClick != null,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (text != null) {
                    AppIcon(s.serverType.icon, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    s.displayName,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.size(8.dp).background(color, CircleShape))
            }
            if (text == null) return@Column
            Spacer(Modifier.height(6.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = if (status?.isFailure == true && !trying) color else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What matters most about a service at a glance; its version when there is nothing better. */
@Composable
private fun tileText(s: ServerConfig, status: Result<ServiceInfo>?, state: DashboardUiState): String {
    val passing = status == null || status.exceptionOrNull().isPassing
    if (status?.isSuccess != true && !(passing && s.id in state.kept)) {
        return when {
            passing && s.id in state.trying && status != null -> stringResource(R.string.trying_again)
            // The reason is above the tiles then, once for all.
            passing && state.unreachable.size > 1 -> stringResource(R.string.not_reachable)
            else -> statusText(status)
        }
    }
    val waiting = state.waiting[s.id] ?: 0
    // What was known before has no version; the reason is above the tiles.
    val missing = status?.isSuccess != true && state.unreachable.size > 1
    val plain = if (missing) stringResource(R.string.not_reachable) else statusText(status)
    return when (s.serverType) {
        ServerType.SEERR -> pluralStringResource(R.plurals.requests_waiting, waiting, waiting)
        ServerType.BAZARR -> pluralStringResource(R.plurals.subtitles_missing, waiting, waiting)
        ServerType.IMMICH -> state.photos[s.id]?.let { stringResource(R.string.photo_count, formatCount(it.images)) }
            ?: plain
        ServerType.PAPERLESS -> state.documents[s.id]?.let { stats ->
            val total = pluralStringResource(R.plurals.document_count, stats.total, formatCount(stats.total))
            val inbox = stats.inbox ?: 0
            if (inbox > 0) "$total · ${stringResource(R.string.in_inbox, formatCount(inbox))}" else total
        } ?: plain
        ServerType.UPTIME_KUMA -> state.monitors[s.id]?.let { monitorSummary(it) } ?: plain
        ServerType.ADGUARD, ServerType.PIHOLE -> state.dns[s.id]?.let {
            if (it.enabled) stringResource(R.string.share_blocked, "%.0f%%".format(it.share * 100)) else stringResource(R.string.blocking_is_off)
        } ?: plain
        ServerType.SABNZBD -> "↓ ${formatSpeed(state.downSpeeds[s.id] ?: 0)}"
        ServerType.EMBY, ServerType.JELLYFIN -> {
            val playing = state.playing[s.id].orEmpty().size
            if (playing > 0) pluralStringResource(R.plurals.playing, playing, playing) else plain
        }
        else -> plain
    }
}

/** One explanation for servers that are all missing for the same reason. */
@Composable
private fun Unreachable(servers: List<ServerConfig>, onRetry: () -> Unit, onDiagnose: () -> Unit) {
    val phone by PhoneNetwork.state.collectAsStateWithLifecycle()
    val home = servers.all { s -> s.addresses.all { a -> Http.parseUrl(a.url)?.let { PhoneNetwork.isHomeAddress(it.host) } == true } }
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.errorContainer) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
            Text(pluralStringResource(R.plurals.servers_unreachable, servers.size, servers.size), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(
                    when {
                        !phone.online -> R.string.unreachable_offline
                        home && phone.wifi == null -> R.string.unreachable_away
                        home -> R.string.unreachable_home
                        else -> R.string.unreachable_vpn
                    },
                ),
                Modifier.padding(top = 4.dp, end = 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.align(Alignment.End)) {
                TextButton(onDiagnose) { Text(stringResource(R.string.check_connection)) }
                TextButton(onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}

@Composable
private fun Problems(count: Int, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_error, null)
            Spacer(Modifier.width(12.dp))
            Text(pluralStringResource(R.plurals.downloads_stuck, count, count), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.show), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun NowPlaying(sessions: List<PlayingSession>, onControl: (PlayingSession, Boolean) -> Unit) {
    var stopping by remember { mutableStateOf<PlayingSession?>(null) }
    stopping?.let { s ->
        ConfirmDialog(
            stringResource(R.string.stop_playing_title), listOf(s.title, s.user, s.device).filter { it.isNotBlank() }.joinToString(" · "), stringResource(R.string.stop),
            { stopping = null },
        ) { onControl(s, true) }
    }
    Column {
        SectionHeader(stringResource(R.string.now_playing))
        Group {
            sessions.forEachIndexed { i, s ->
                if (i > 0) GroupDivider()
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(
                        if (s.paused) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                        stringResource(if (s.paused) R.string.paused else R.string.now_playing),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(s.detail, s.user, s.device).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth().padding(top = 8.dp), drawStopIndicator = {})
                    }
                    if (s.controllable) {
                        ActionIcon(
                            if (s.paused) R.drawable.ic_play_arrow else R.drawable.ic_pause,
                            stringResource(if (s.paused) R.string.resume_playing else R.string.pause_playing),
                            { onControl(s, false) },
                        )
                        ActionIcon(R.drawable.ic_close, stringResource(R.string.stop_playing), { stopping = s })
                    }
                }
            }
        }
    }
}

@Composable
fun statusText(status: Result<ServiceInfo>?): String {
    if (status == null) return stringResource(R.string.checking)
    status.exceptionOrNull()?.let { return it.toUiText().text() }
    return when (val info = status.getOrThrow()) {
        ServiceInfo.Online -> stringResource(R.string.online)
        is ServiceInfo.Version -> "v${info.version}"
        is ServiceInfo.Transfer -> "↓ ${formatSpeed(info.speeds.down)}  ↑ ${formatSpeed(info.speeds.up ?: 0)}"
        is ServiceInfo.ArrayState -> arrayState(info.state)
    }
}

@Composable
private fun arrayState(state: String) = when (state.uppercase()) {
    "STARTED" -> stringResource(R.string.array_started)
    "STOPPED" -> stringResource(R.string.array_stopped)
    "" -> stringResource(R.string.online)
    else -> state
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun GroupDivider() =
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun ActiveDownloads(jobs: List<DownloadJob>, onSeeAll: () -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.active_downloads), action = stringResource(R.string.see_all), onAction = onSeeAll)
        Group {
            jobs.take(3).forEachIndexed { i, t ->
                if (i > 0) GroupDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(t.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator({ t.progress }, Modifier.fillMaxWidth(), drawStopIndicator = {})
                    Spacer(Modifier.height(6.dp))
                    Row {
                        Text(
                            "${(t.progress * 100).toInt()}%",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "↓ ${formatSpeed(t.downSpeed)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Recent(items: List<RecentItem>, onOpen: (RecentItem) -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.recently_added))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { "${it.server.id}/${it.item.id}" }) { r ->
                Column(Modifier.width(104.dp).clip(MaterialTheme.shapes.small).clickable { onOpen(r) }) {
                    Poster(r.item.poster, r.item.title, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                    Text(
                        r.item.title,
                        Modifier.padding(horizontal = 2.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Upcoming(episodes: List<ArrEpisode>) {
    Column {
        SectionHeader(stringResource(R.string.upcoming))
        Group {
            episodes.forEachIndexed { i, ep ->
                if (i > 0) GroupDivider()
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            ep.seriesTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOf("S%02dE%02d".format(ep.season, ep.episode), ep.title)
                                .filter { it.isNotBlank() }.joinToString("  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    if (ep.hasFile) {
                        AppIcon(
                            R.drawable.ic_check_circle,
                            stringResource(R.string.downloaded),
                            Modifier.padding(end = 6.dp).size(18.dp),
                            StatusColors.ok,
                        )
                    }
                    Text(
                        dayLabel(ep.airDate),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun LatestPhotos(photos: List<Pair<ServerConfig, Photo>>, onSeeAll: () -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.latest_photos), action = stringResource(R.string.see_all), onAction = onSeeAll)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(photos, key = { (s, p) -> "${s.id}/${p.id}" }) { (server, photo) ->
                AsyncImage(
                    ImmichImage(server, photo.id, PhotoSize.THUMBNAIL),
                    photoLabel(photo),
                    Modifier.size(104.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onSeeAll),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

@Composable
private fun LoadCard(name: String, load: UnraidLoad, onClick: () -> Unit) {
    Group {
        Column(Modifier.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                load.cpuPercent?.let { Reading(R.string.processor, "${it.toInt()}%", it / 100, Modifier.weight(1f)) }
                load.memoryPercent?.let { Reading(R.string.memory, "${it.toInt()}%", it / 100, Modifier.weight(1f)) }
                load.hottestCelsius?.let { Reading(R.string.temperature, "${it.toInt()} °C", it / 100, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Reading(label: Int, value: String, fraction: Float, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator({ fraction.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(vertical = 6.dp), drawStopIndicator = {})
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun StorageCard(name: String, storage: UnraidStorage, onClick: () -> Unit) {
    val nearlyFull = storage.usedFraction > 0.9f
    Group {
        Column(Modifier.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text("${(storage.usedFraction * 100).toInt()}%", style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                { storage.usedFraction },
                Modifier.fillMaxWidth(),
                color = if (nearlyFull) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(
                    R.string.storage_usage,
                    formatBytes(storage.usedBytes, decimal = true),
                    formatBytes(storage.totalBytes, decimal = true),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun History(entries: List<ArrHistoryEntry>) {
    Column {
        SectionHeader(stringResource(R.string.history))
        Group {
            entries.forEachIndexed { i, h ->
                if (i > 0) GroupDivider()
                HistoryRow(h, Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
    }
}

@Composable
fun HistoryRow(h: ArrHistoryEntry, modifier: Modifier = Modifier) {
    val (icon, tint, label) = when (h.event) {
        "grabbed" -> Triple(R.drawable.ic_download, MaterialTheme.colorScheme.tertiary, R.string.event_grabbed)
        "downloadFolderImported", "seriesFolderImported", "movieFolderImported" ->
            Triple(R.drawable.ic_check_circle, StatusColors.ok, R.string.event_imported)
        "downloadFailed" -> Triple(R.drawable.ic_error, MaterialTheme.colorScheme.error, R.string.event_failed)
        "episodeFileDeleted", "movieFileDeleted" ->
            Triple(R.drawable.ic_delete, MaterialTheme.colorScheme.onSurfaceVariant, R.string.event_deleted)
        else -> Triple(R.drawable.ic_history, MaterialTheme.colorScheme.onSurfaceVariant, R.string.event_other)
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(icon, null, Modifier.size(20.dp), tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(h.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(stringResource(label), h.quality, relativeTime(h.instant))
                    .filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
