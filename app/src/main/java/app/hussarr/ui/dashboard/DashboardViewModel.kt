package app.hussarr.ui.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.CardKind
import app.hussarr.data.CardStore
import app.hussarr.data.FavoriteStore
import app.hussarr.data.HomeCard
import app.hussarr.data.HomeLayout
import app.hussarr.data.HomeSection
import app.hussarr.data.ProblemStore
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.data.SettingsStore
import app.hussarr.data.WakeDevice
import app.hussarr.demo.DemoServer
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrEpisode
import app.hussarr.net.ArrHistoryEntry
import app.hussarr.net.ArrItem
import app.hussarr.net.BazarrClient
import app.hussarr.net.ContainerAction
import app.hussarr.net.DnsFilterClient
import app.hussarr.net.DnsStatus
import app.hussarr.net.DownloadClient
import app.hussarr.net.DownloadJob
import app.hussarr.net.HaEntity
import app.hussarr.net.HaPoint
import app.hussarr.net.HealthClient
import app.hussarr.net.HealthIssue
import app.hussarr.net.HomeAssistantClient
import app.hussarr.net.ImmichClient
import app.hussarr.net.KumaClient
import app.hussarr.net.MediaServerClient
import app.hussarr.net.Monitor
import app.hussarr.net.PaperStats
import app.hussarr.net.PaperlessClient
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.Photo
import app.hussarr.net.PhotoCounts
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PlayingSession
import app.hussarr.net.PlexClient
import app.hussarr.net.ProxmoxClient
import app.hussarr.net.ProxmoxCluster
import app.hussarr.net.QueueEntry
import app.hussarr.net.QueueState
import app.hussarr.net.SeerrClient
import app.hussarr.net.ServiceInfo
import app.hussarr.net.Snapshot
import app.hussarr.net.UnraidClient
import app.hussarr.net.UnraidContainer
import app.hussarr.net.UnraidLoad
import app.hussarr.net.UnraidNotice
import app.hussarr.net.UnraidStorage
import app.hussarr.net.apiCall
import app.hussarr.net.probe
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import app.hussarr.ui.problems.Fix
import app.hussarr.ui.problems.Problem
import app.hussarr.ui.problems.ProblemsUiState
import app.hussarr.ui.problems.SeenProblem
import app.hussarr.ui.problems.findProblems
import app.hussarr.ui.settings.wakeUp
import app.hussarr.ui.smarthome.CardData
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RecentItem(val server: ServerConfig, val item: ArrItem)

data class DashboardUiState(
    /** Null until the database has answered. */
    val servers: List<ServerConfig>? = null,
    val status: Map<Long, Result<ServiceInfo>> = emptyMap(),
    val refreshing: Boolean = false,
    val message: UiText? = null,
    /** Servers that are still being looked for; their failures are not final. */
    val trying: Set<Long> = emptySet(),
    /** Servers whose data is from an earlier time, and which. */
    val kept: Map<Long, Long> = emptyMap(),
    // Keyed by server id, so each server fills in its own part as it answers.
    val libraries: Map<Long, List<RecentItem>> = emptyMap(),
    val calendars: Map<Long, List<ArrEpisode>> = emptyMap(),
    val histories: Map<Long, List<ArrHistoryEntry>> = emptyMap(),
    val jobs: Map<Long, List<DownloadJob>> = emptyMap(),
    val downSpeeds: Map<Long, Long> = emptyMap(),
    val playing: Map<Long, List<PlayingSession>> = emptyMap(),
    val photos: Map<Long, PhotoCounts> = emptyMap(),
    val documents: Map<Long, PaperStats> = emptyMap(),
    /** What is stuck in the queues of Sonarr, Radarr and Lidarr. */
    val problems: Map<Long, List<QueueEntry>> = emptyMap(),
    /** Requests or missing subtitles waiting for the user. */
    val waiting: Map<Long, Int> = emptyMap(),
    val storage: Map<Long, UnraidStorage> = emptyMap(),
    /** Warnings of Unraid that nobody has read yet. */
    val notices: Map<Long, List<UnraidNotice>> = emptyMap(),
    val containers: Map<Long, List<UnraidContainer>> = emptyMap(),
    /** What services find wrong with themselves. */
    val health: Map<Long, List<HealthIssue>> = emptyMap(),
    val monitors: Map<Long, List<Monitor>> = emptyMap(),
    val clusters: Map<Long, ProxmoxCluster> = emptyMap(),
    val dns: Map<Long, DnsStatus> = emptyMap(),
    /** The favorites of the smart home. */
    val devices: Map<Long, List<HaEntity>> = emptyMap(),
    /** Cards of the smart home that are to be seen here too, with what they need. */
    val cards: Map<Long, Pair<List<HomeCard>, CardData>> = emptyMap(),
    val loads: Map<Long, UnraidLoad> = emptyMap(),
    val newPhotos: Map<Long, List<Pair<ServerConfig, Photo>>> = emptyMap(),
) {
    val recent: List<RecentItem>
        get() = libraries.values.flatten().sortedByDescending { it.item.added }.take(RECENT)
    val upcoming: List<ArrEpisode>
        get() = calendars.values.flatten().sortedWith(compareBy({ it.airDate }, { it.seriesTitle })).take(8)
    val history: List<ArrHistoryEntry>
        get() = histories.values.flatten().sortedByDescending { it.instant }.take(5)
    val active: List<DownloadJob>
        get() = jobs.values.flatten().filter { !it.finished && !it.stopped }.sortedByDescending { it.downSpeed }

    val latestPhotos: List<Pair<ServerConfig, Photo>>
        get() = newPhotos.values.flatten().sortedByDescending { it.second.takenAt }.take(RECENT)

    val isDemo: Boolean get() = servers.orEmpty().any { it.isDemo }

    /** Those that can't be reached, once that is certain. */
    val unreachable: List<ServerConfig>
        get() = servers.orEmpty().filter { it.id !in trying && status[it.id]?.exceptionOrNull().isPassing }

    val nowPlaying: List<PlayingSession> get() = playing.values.flatten()

    companion object {
        const val RECENT = 12
    }
}

class DashboardViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val store = SettingsStore.get(app)
    private val favorites = FavoriteStore.get(app)
    private val cards = CardStore.get(app)
    private var job: Job? = null

    private val _state = MutableStateFlow(DashboardUiState())
    val state = _state.asStateFlow()
    val settings = store.settings

    private val notes = ProblemStore.get(app)
    private val busy = MutableStateFlow(emptySet<String>())
    private var lastFound: List<Problem> = emptyList()
    private var lastServers: Set<Long> = emptySet()

    /** What needs attention, without what the user has hidden. */
    val problems: StateFlow<ProblemsUiState> = combine(_state, PhoneNetwork.state, notes.notes, busy) { state, phone, notes, busy ->
        val now = System.currentTimeMillis()
        val servers = state.servers?.map { it.id }.orEmpty().toSet()
        val checking = state.servers == null || state.refreshing || state.trying.isNotEmpty() || servers.any { it !in state.status }
        val found = findProblems(state, phone)
        // While the servers are asked again, what was wrong stays on the page instead of coming and going.
        val all = if (checking && servers == lastServers) (found + lastFound).distinctBy { it.key } else found
        if (!checking || servers != lastServers) lastFound = found
        lastServers = servers
        val (hidden, open) = all.map { p -> SeenProblem(p, notes.seen[p.key] ?: now, notes.hidden[p.key]?.takeIf { it > now }) }
            .sortedWith(compareBy<SeenProblem> { !it.problem.serious }.thenByDescending { it.since }).partition { it.hiddenUntil != null }
        ProblemsUiState(open, hidden, checking, state.status.count { it.value.isSuccess }, busy)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ProblemsUiState())

    /** When each server last answered. */
    private val seen = mutableMapOf<Long, Long>()

    init {
        viewModelScope.launch {
            // Only after all had their chance, or a slow answer would look like a solved problem.
            problems.filter { !it.checking }.collect { p ->
                val present = (p.open + p.hidden).map { it.problem.key }.toSet()
                val silent = _state.value.status.filterValues { it.isFailure }.keys
                notes.update { it.after(present, silent, System.currentTimeMillis()) }
            }
        }
        viewModelScope.launch {
            repo.servers.collect { list ->
                val before = _state.value.servers.orEmpty()
                _state.value = DashboardUiState(servers = list)
                withContext(Dispatchers.IO) {
                    Snapshot.forgetAllBut(list.map { it.id }.toSet())
                    cards.keepOnly(list.map { it.id }.toSet())
                    // What was kept may be from another server when its address was changed.
                    list.filter { s -> before.any { it.id == s.id && it != s } }.forEach { Snapshot.forget(it.id) }
                }
                refresh()
            }
        }
    }

    fun refresh() {
        val servers = _state.value.servers.orEmpty()
        job?.cancel()
        if (servers.isEmpty()) return
        job = viewModelScope.launch {
            _state.update { it.copy(refreshing = true, trying = servers.map { s -> s.id }.toSet()) }
            // What is known from the last time bridges the wait for the first answers.
            if (_state.value.status.isEmpty()) servers.forEach { s -> launch { showKept(s) } }
            coroutineScope { servers.forEach { s -> launch { check(s) } } }
            _state.update { it.copy(refreshing = false) }
            // Wi-Fi or a VPN may need a moment after the phone wakes up, so nothing is final yet.
            for (wait in RETRY_MILLIS) {
                val missing = servers.filter { _state.value.status[it.id]?.exceptionOrNull().isPassing }
                if (missing.isEmpty()) break
                delay(wait)
                coroutineScope { missing.forEach { s -> launch { check(s) } } }
            }
            _state.update { it.copy(trying = emptySet()) }
        }
    }

    /** While the page is on screen: looks again after a pause, after a change of the network, and as long as something is missing. */
    suspend fun watch() = coroutineScope {
        val oldest = _state.value.servers.orEmpty().minOfOrNull { seen[it.id] ?: 0 }
        if (oldest != null && System.currentTimeMillis() - oldest > OLD_MILLIS && job?.isActive != true) refresh()
        launch {
            PhoneNetwork.changes.drop(1).collectLatest {
                // Several networks can come and go within a second.
                delay(SETTLE_MILLIS)
                refresh()
            }
        }
        while (true) {
            delay(LOOK_AGAIN_MILLIS)
            if (job?.isActive == true) continue
            val missing = _state.value.servers.orEmpty().filter { _state.value.status[it.id]?.exceptionOrNull().isPassing }
            missing.forEach { s -> launch { check(s) } }
        }
    }

    private suspend fun check(s: ServerConfig) {
        val result = probe(s)
        if (result.isSuccess) seen[s.id] = System.currentTimeMillis()
        _state.update {
            it.copy(
                status = it.status + (s.id to result),
                trying = if (result.exceptionOrNull().isPassing) it.trying else it.trying - s.id,
                kept = if (result.isSuccess) it.kept - s.id else it.kept,
            )
        }
        if (result.isSuccess) loadDetails(s) { call -> if (s.isDemo) call() else Snapshot.record(s.id, call) }
    }

    private suspend fun showKept(s: ServerConfig) {
        if (s.isDemo) return
        val time = withContext(Dispatchers.IO) { Snapshot.time(s.id) } ?: return
        _state.update { if (s.id in it.status) it else it.copy(kept = it.kept + (s.id to time)) }
        loadDetails(s, kept = true) { call -> Snapshot.replay(s.id, call) }
    }

    fun hide(seen: SeenProblem, until: Long?) =
        notes.update { it.copy(hidden = if (until == null) it.hidden - seen.problem.key else it.hidden + (seen.problem.key to until)) }

    /** Does something about a problem, then looks whether it helped. */
    fun fix(problem: Problem, fix: Fix) {
        if (problem.key in busy.value) return
        busy.update { it + problem.key }
        viewModelScope.launch {
            apiCall {
                when (fix) {
                    is Fix.StartContainer -> UnraidClient(fix.unraid).run(ContainerAction.START, fix.container.id)
                    is Fix.Archive -> UnraidClient(fix.unraid).run { fix.notices.forEach(::archive) }
                    else -> Unit
                }
            }.onSuccess {
                // A service needs a moment until it answers.
                if (fix is Fix.StartContainer) delay(STARTING_MILLIS)
                refresh()
                job?.join()
            }.onFailure { e -> _state.update { it.copy(message = e.toUiText()) } }
            busy.update { it - problem.key }
        }
    }

    /** The player reports back a moment later. */
    fun control(session: PlayingSession, stop: Boolean) {
        val server = _state.value.run { servers.orEmpty().firstOrNull { session in playing[it.id].orEmpty() } } ?: return
        viewModelScope.launch {
            val plex = if (server.serverType == ServerType.PLEX) PlexClient(server) else null
            val client = MediaServerClient(server)
            val reason = getApplication<Application>().getString(R.string.plex_stop_reason)
            val result = apiCall { if (plex != null) plex.stop(session.id, reason) else if (stop) client.stop(session.id) else client.setPaused(session.id, !session.paused) }
            result.onFailure { e -> _state.update { it.copy(message = e.toUiText()) } }
            delay(1_500)
            apiCall { if (plex != null) plex.playing().orEmpty() else client.playing() }.onSuccess { list -> _state.update { it.copy(playing = it.playing + (server.id to list)) } }
        }
    }

    private suspend fun loadDevices(s: ServerConfig) {
        val client = HomeAssistantClient(s)
        val wanted = favorites.of(s).take(MOST_DEVICES)
        val shown = cards.of(s.id).cards.filter { it.onHome && it.complete }
        if (shown.isEmpty()) {
            // One that was removed from Home Assistant is left out.
            val found = wanted.map { id -> viewModelScope.async { apiCall { client.entity(id) } } }.awaitAll().mapNotNull { it.getOrNull() }
            _state.update { it.copy(devices = it.devices + (s.id to found), cards = it.cards - s.id) }
            return
        }
        // Without an answer nothing of it is shown: the state of a lamp from some time ago is of no use.
        val all = apiCall { client.entities() }.getOrDefault(emptyList()).associateBy { it.id }
        fun show(charts: Map<Pair<String, Int>, List<HaPoint>>) = _state.update {
            if (all.isEmpty()) return@update it.copy(devices = it.devices - s.id, cards = it.cards - s.id)
            it.copy(devices = it.devices + (s.id to wanted.mapNotNull(all::get)), cards = it.cards + (s.id to (shown to CardData(all, charts))))
        }
        show(_state.value.cards[s.id]?.second?.charts.orEmpty())
        if (all.isEmpty()) return
        val charts = shown.filter { it.kind == CardKind.CHART }.map { it.entities.first() to it.hours }.distinct()
        if (charts.isNotEmpty()) {
            show(charts.map { c -> viewModelScope.async { c to apiCall { client.history(c.first, c.second) }.getOrDefault(emptyList()) } }.awaitAll().toMap())
        }
    }

    fun control(server: ServerConfig, call: HomeAssistantClient.() -> Unit) {
        viewModelScope.launch {
            apiCall { HomeAssistantClient(server).call() }.onFailure { e -> _state.update { it.copy(message = e.toUiText()) } }
            delay(700)
            loadDevices(server)
        }
    }

    fun toggleFavorite(server: ServerConfig, device: HaEntity) {
        favorites.toggle(server, device.id)
        viewModelScope.launch { loadDevices(server) }
    }

    fun wake(device: WakeDevice) {
        viewModelScope.launch {
            val message = wakeUp(device)
            _state.update { it.copy(message = message) }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    fun changeLayout(change: (HomeLayout) -> HomeLayout) = store.update { it.copy(home = change(it.home)) }

    fun startDemo() {
        // Real pages, because a bookmark leaves the app and its invented data.
        if (settings.value.bookmarks.isEmpty()) store.update { it.copy(bookmarks = DemoServer.bookmarks) }
        viewModelScope.launch { repo.startDemo() }
    }

    fun endDemo() {
        store.update { it.copy(bookmarks = it.bookmarks - DemoServer.bookmarks.toSet()) }
        viewModelScope.launch { repo.endDemo() }
    }

    /** Failures are not reported here: the server's own tile already shows them. */
    private suspend fun loadDetails(s: ServerConfig, kept: Boolean = false, through: (() -> Any?) -> Any?) {
        // Answers of the server itself are never replaced by older ones.
        fun update(change: (DashboardUiState) -> DashboardUiState) = _state.update { if (kept && it.status[s.id]?.isSuccess == true) it else change(it) }
        @Suppress("UNCHECKED_CAST")
        suspend fun <T> load(call: () -> T): Result<T> = apiCall { through(call) as T }
        when (s.serverType) {
            ServerType.SONARR, ServerType.RADARR -> coroutineScope {
                val client = ArrClient(s)
                launch {
                    load { client.list() }.onSuccess { list ->
                        val newest = list.sortedByDescending { it.added }.take(DashboardUiState.RECENT)
                        update { st -> st.copy(libraries = st.libraries + (s.id to newest.map { RecentItem(s, it) })) }
                    }
                }
                launch {
                    load { client.history(limit = 5) }.onSuccess { list ->
                        update { it.copy(histories = it.histories + (s.id to list)) }
                    }
                }
                launch {
                    load { client.queue().filter { it.state == QueueState.PROBLEM } }.onSuccess { list ->
                        update { it.copy(problems = it.problems + (s.id to list)) }
                    }
                }
                launch { loadHealth(s, ::update) { call -> load(call) } }
                if (s.serverType == ServerType.SONARR) {
                    launch {
                        val today = LocalDate.now()
                        load { client.calendar(today, today.plusDays(7)) }.onSuccess { list ->
                            update { it.copy(calendars = it.calendars + (s.id to list)) }
                        }
                    }
                }
            }
            ServerType.QBITTORRENT, ServerType.SABNZBD -> load { DownloadClient.of(s).downloads() }.onSuccess { d ->
                update { it.copy(jobs = it.jobs + (s.id to d.jobs), downSpeeds = it.downSpeeds + (s.id to d.speeds.down)) }
            }
            ServerType.EMBY, ServerType.JELLYFIN -> load { MediaServerClient(s).playing() }.onSuccess { list ->
                update { it.copy(playing = it.playing + (s.id to list)) }
            }
            ServerType.PLEX -> load { PlexClient(s).playing().orEmpty() }.onSuccess { list -> update { it.copy(playing = it.playing + (s.id to list)) } }
            ServerType.IMMICH -> coroutineScope {
                val client = ImmichClient(s)
                launch {
                    load { client.counts() }.onSuccess { counts -> update { it.copy(photos = it.photos + (s.id to counts)) } }
                }
                // Photos are not kept on the phone, not even which ones there are.
                if (!kept && settings.value.home.shows(HomeSection.PHOTOS)) {
                    launch {
                        apiCall { client.search(PhotoFilter(), size = DashboardUiState.RECENT).photos }.onSuccess { list ->
                            update { st -> st.copy(newPhotos = st.newPhotos + (s.id to list.map { s to it })) }
                        }
                    }
                }
            }
            ServerType.PAPERLESS -> load { PaperlessClient(s).stats() }.onSuccess { stats ->
                update { it.copy(documents = it.documents + (s.id to stats)) }
            }
            ServerType.SEERR -> load { SeerrClient(s).pending().size }.onSuccess { count ->
                update { it.copy(waiting = it.waiting + (s.id to count)) }
            }
            ServerType.BAZARR -> load { BazarrClient(s).missing().size }.onSuccess { count ->
                update { it.copy(waiting = it.waiting + (s.id to count)) }
            }
            ServerType.UNRAID -> coroutineScope {
                val client = UnraidClient(s)
                launch {
                    load { client.storage() }.onSuccess { storage -> update { it.copy(storage = it.storage + (s.id to storage)) } }
                }
                // A key without the right to read these is no problem; then there is nothing to tell.
                launch { load { client.notices() }.onSuccess { list -> update { it.copy(notices = it.notices + (s.id to list)) } } }
                launch { load { client.containers() }.onSuccess { list -> update { it.copy(containers = it.containers + (s.id to list)) } } }
                if (settings.value.home.shows(HomeSection.SYSTEM)) {
                    launch { load { client.load() }.onSuccess { load -> update { it.copy(loads = it.loads + (s.id to load)) } } }
                }
            }
            ServerType.LIDARR -> {
                load { ArrClient(s).queue().filter { it.state == QueueState.PROBLEM } }.onSuccess { list ->
                    update { it.copy(problems = it.problems + (s.id to list)) }
                }
                loadHealth(s, ::update) { call -> load(call) }
            }
            // The state of a lamp from some time ago is of no use.
            ServerType.HOME_ASSISTANT -> if (!kept && settings.value.home.shows(HomeSection.SMART_HOME)) loadDevices(s)
            ServerType.UPTIME_KUMA -> load { KumaClient(s).monitors() }.onSuccess { list -> update { it.copy(monitors = it.monitors + (s.id to list)) } }
            ServerType.PROXMOX -> load { ProxmoxClient(s).cluster() }.onSuccess { c -> update { it.copy(clusters = it.clusters + (s.id to c)) } }
            ServerType.ADGUARD, ServerType.PIHOLE -> load { DnsFilterClient.of(s).status(details = false) }.onSuccess { d -> update { it.copy(dns = it.dns + (s.id to d)) } }
            ServerType.PROWLARR -> loadHealth(s, ::update) { call -> load(call) }
            ServerType.JACKETT -> Unit
        }
    }

    private suspend fun loadHealth(
        s: ServerConfig, update: ((DashboardUiState) -> DashboardUiState) -> Unit, load: suspend (() -> List<HealthIssue>) -> Result<List<HealthIssue>>,
    ) {
        load { HealthClient(s).issues() }.onSuccess { list -> update { it.copy(health = it.health + (s.id to list)) } }
    }

    private companion object {
        val RETRY_MILLIS = longArrayOf(1_500, 4_000, 8_000)
        const val SETTLE_MILLIS = 1_000L
        const val STARTING_MILLIS = 6_000L
        const val MOST_DEVICES = 12
        const val LOOK_AGAIN_MILLIS = 30_000L
        /** After that, coming back to the page loads it again. */
        const val OLD_MILLIS = 60_000L
    }
}

/** No answer at all, which can be different in a moment; an answer with an error can't. */
val Throwable?.isPassing: Boolean get() = this is ApiException.Timeout || this is ApiException.Unreachable
