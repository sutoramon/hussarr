package app.hussarr.ui.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.data.HomeLayout
import app.hussarr.data.HomeSection
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.data.SettingsStore
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrEpisode
import app.hussarr.net.ArrHistoryEntry
import app.hussarr.net.ArrItem
import app.hussarr.net.BazarrClient
import app.hussarr.net.DownloadClient
import app.hussarr.net.ImmichClient
import app.hussarr.net.MediaServerClient
import app.hussarr.net.PaperStats
import app.hussarr.net.PaperlessClient
import app.hussarr.net.Photo
import app.hussarr.net.PhotoCounts
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PlayingSession
import app.hussarr.net.QueueState
import app.hussarr.net.SeerrClient
import app.hussarr.widget.UpcomingWidget
import app.hussarr.widget.WidgetContent
import app.hussarr.net.DownloadJob
import app.hussarr.net.ServiceInfo
import app.hussarr.net.UnraidClient
import app.hussarr.net.UnraidLoad
import app.hussarr.net.UnraidStorage
import app.hussarr.net.apiCall
import app.hussarr.net.probe
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class RecentItem(val server: ServerConfig, val item: ArrItem)

data class DashboardUiState(
    /** Null until the database has answered. */
    val servers: List<ServerConfig>? = null,
    val status: Map<Long, Result<ServiceInfo>> = emptyMap(),
    val refreshing: Boolean = false,
    // Keyed by server id, so each server fills in its own part as it answers.
    val libraries: Map<Long, List<RecentItem>> = emptyMap(),
    val calendars: Map<Long, List<ArrEpisode>> = emptyMap(),
    val histories: Map<Long, List<ArrHistoryEntry>> = emptyMap(),
    val jobs: Map<Long, List<DownloadJob>> = emptyMap(),
    val downSpeeds: Map<Long, Long> = emptyMap(),
    val playing: Map<Long, List<PlayingSession>> = emptyMap(),
    val photos: Map<Long, PhotoCounts> = emptyMap(),
    val documents: Map<Long, PaperStats> = emptyMap(),
    /** Downloads that are stuck in Sonarr or Radarr. */
    val problems: Map<Long, Int> = emptyMap(),
    /** Requests or missing subtitles waiting for the user. */
    val waiting: Map<Long, Int> = emptyMap(),
    val storage: Map<Long, UnraidStorage> = emptyMap(),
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

    val nowPlaying: List<PlayingSession> get() = playing.values.flatten()
    val problemCount: Int get() = problems.values.sum()

    companion object {
        const val RECENT = 12
    }
}

class DashboardViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val store = SettingsStore.get(app)
    private var job: Job? = null

    private val _state = MutableStateFlow(DashboardUiState())
    val state = _state.asStateFlow()
    val settings = store.settings

    init {
        viewModelScope.launch {
            repo.servers.collect { list ->
                _state.value = DashboardUiState(servers = list)
                refresh()
            }
        }
    }

    fun refresh() {
        val servers = _state.value.servers.orEmpty()
        job?.cancel()
        if (servers.isEmpty()) return
        job = viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            coroutineScope {
                servers.forEach { s ->
                    launch {
                        val result = probe(s)
                        _state.update { it.copy(status = it.status + (s.id to result)) }
                    }
                    launch { loadDetails(s) }
                }
            }
            _state.update { it.copy(refreshing = false) }
            updateWidget()
        }
    }

    fun changeLayout(change: (HomeLayout) -> HomeLayout) = store.update { it.copy(home = change(it.home)) }

    fun startDemo() {
        viewModelScope.launch { repo.startDemo() }
    }

    fun endDemo() {
        viewModelScope.launch { repo.endDemo() }
    }

    /** What was just loaded is good enough for the home screen, too. */
    private fun updateWidget() {
        val app = getApplication<Application>()
        val s = _state.value
        if (s.isDemo) return
        if (s.calendars.isNotEmpty() && UpcomingWidget.exists(app)) {
            UpcomingWidget.show(app, WidgetContent.of(s.calendars.values.flatten(), s.downSpeeds.values.sum()))
        }
    }

    /** Failures are not reported here: the server's own tile already shows them. */
    private suspend fun loadDetails(s: ServerConfig) {
        when (s.serverType) {
            ServerType.SONARR, ServerType.RADARR -> coroutineScope {
                val client = ArrClient(s)
                launch {
                    apiCall { client.list() }.onSuccess { list ->
                        val newest = list.sortedByDescending { it.added }.take(DashboardUiState.RECENT)
                        _state.update { st -> st.copy(libraries = st.libraries + (s.id to newest.map { RecentItem(s, it) })) }
                    }
                }
                launch {
                    apiCall { client.history(limit = 5) }.onSuccess { list ->
                        _state.update { it.copy(histories = it.histories + (s.id to list)) }
                    }
                }
                launch {
                    apiCall { client.queue().count { it.state == QueueState.PROBLEM } }.onSuccess { count ->
                        _state.update { it.copy(problems = it.problems + (s.id to count)) }
                    }
                }
                if (s.serverType == ServerType.SONARR) {
                    launch {
                        val today = LocalDate.now()
                        apiCall { client.calendar(today, today.plusDays(7)) }.onSuccess { list ->
                            _state.update { it.copy(calendars = it.calendars + (s.id to list)) }
                        }
                    }
                }
            }
            ServerType.QBITTORRENT, ServerType.SABNZBD -> apiCall { DownloadClient.of(s).downloads() }.onSuccess { d ->
                _state.update { it.copy(jobs = it.jobs + (s.id to d.jobs), downSpeeds = it.downSpeeds + (s.id to d.speeds.down)) }
            }
            ServerType.EMBY, ServerType.JELLYFIN -> apiCall { MediaServerClient(s).playing() }.onSuccess { list ->
                _state.update { it.copy(playing = it.playing + (s.id to list)) }
            }
            ServerType.IMMICH -> coroutineScope {
                val client = ImmichClient(s)
                launch {
                    apiCall { client.counts() }.onSuccess { counts -> _state.update { it.copy(photos = it.photos + (s.id to counts)) } }
                }
                if (settings.value.home.shows(HomeSection.PHOTOS)) {
                    launch {
                        apiCall { client.search(PhotoFilter(), size = DashboardUiState.RECENT).photos }.onSuccess { list ->
                            _state.update { st -> st.copy(newPhotos = st.newPhotos + (s.id to list.map { s to it })) }
                        }
                    }
                }
            }
            ServerType.PAPERLESS -> apiCall { PaperlessClient(s).stats() }.onSuccess { stats ->
                _state.update { it.copy(documents = it.documents + (s.id to stats)) }
            }
            ServerType.SEERR -> apiCall { SeerrClient(s).pending().size }.onSuccess { count ->
                _state.update { it.copy(waiting = it.waiting + (s.id to count)) }
            }
            ServerType.BAZARR -> apiCall { BazarrClient(s).missing().size }.onSuccess { count ->
                _state.update { it.copy(waiting = it.waiting + (s.id to count)) }
            }
            ServerType.UNRAID -> coroutineScope {
                val client = UnraidClient(s)
                launch {
                    apiCall { client.storage() }.onSuccess { storage -> _state.update { it.copy(storage = it.storage + (s.id to storage)) } }
                }
                if (settings.value.home.shows(HomeSection.SYSTEM)) {
                    launch { apiCall { client.load() }.onSuccess { load -> _state.update { it.copy(loads = it.loads + (s.id to load)) } } }
                }
            }
            ServerType.JACKETT, ServerType.PROWLARR -> Unit
        }
    }
}
