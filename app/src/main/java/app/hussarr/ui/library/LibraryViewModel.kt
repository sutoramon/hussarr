package app.hussarr.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrHistoryEntry
import app.hussarr.net.ArrItem
import app.hussarr.net.ArrOption
import app.hussarr.net.CastMember
import app.hussarr.net.MediaFile
import app.hussarr.net.ArrRelease
import app.hussarr.net.SeasonEpisode
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Asks a library screen to show one item, for example from the dashboard. */
data class OpenRequest(val type: ServerType, val serverId: Long, val itemId: Long)

enum class LibraryFilter { ALL, MONITORED, MISSING, UNMONITORED }

enum class LibrarySort { TITLE, ADDED, RATING, YEAR, SIZE }

/** What the detail page loads on top of the library entry. Each part is null until it arrives. */
data class ItemExtras(
    val cast: List<CastMember>? = null,
    val history: List<ArrHistoryEntry>? = null,
    val profiles: List<ArrOption>? = null,
)

/** What releases are wanted for: a whole season, one episode, or the movie when both are null. */
data class ReleaseTarget(val season: Int? = null, val episodeId: Long? = null)

data class SeasonEpisodes(val season: Int, val list: List<SeasonEpisode>? = null, val error: UiText? = null)

data class ReleaseSearch(
    val target: ReleaseTarget,
    val loading: Boolean = true,
    val results: List<ArrRelease> = emptyList(),
    val error: UiText? = null,
    /** Guids that are being sent, and that the server accepted. */
    val grabbing: Set<String> = emptySet(),
    val grabbed: Set<String> = emptySet(),
)

data class LibraryUiState(
    val type: ServerType,
    /** Null until the database has answered. */
    val servers: List<ServerConfig>? = null,
    val server: ServerConfig? = null,
    val loading: Boolean = false,
    val items: List<ArrItem> = emptyList(),
    val error: UiText? = null,
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val sort: LibrarySort = LibrarySort.TITLE,
    val genre: String? = null,
    /** Rows with details instead of the poster grid. */
    val asList: Boolean = false,
    val extras: ItemExtras = ItemExtras(),
    val selectedId: Long? = null,
    val releases: ReleaseSearch? = null,
    /** The season that is unfolded. */
    val episodes: SeasonEpisodes? = null,
    val showHistory: Boolean = false,
    val history: List<ArrHistoryEntry>? = null,
    val historyError: UiText? = null,
    val message: UiText? = null,
) {
    val selected: ArrItem? get() = items.firstOrNull { it.id == selectedId }
}

/** Filter, search and order of the grid. */
fun List<ArrItem>.arranged(
    query: String,
    filter: LibraryFilter,
    sort: LibrarySort,
    genre: String? = null,
): List<ArrItem> {
    val visible = filter { item ->
        item.title.contains(query.trim(), ignoreCase = true) && (genre == null || genre in item.about.genres) && when (filter) {
            LibraryFilter.ALL -> true
            LibraryFilter.MONITORED -> item.monitored
            LibraryFilter.MISSING -> item.monitored && item.missing
            LibraryFilter.UNMONITORED -> !item.monitored
        }
    }
    return when (sort) {
        LibrarySort.TITLE -> visible.sortedBy { it.sortTitle }
        LibrarySort.ADDED -> visible.sortedByDescending { it.added }
        LibrarySort.RATING -> visible.sortedByDescending { it.rating }
        LibrarySort.YEAR -> visible.sortedByDescending { it.year }
        LibrarySort.SIZE -> visible.sortedByDescending { it.sizeOnDisk }
    }
}

/** Other titles of the same movie collection, oldest first. */
fun List<ArrItem>.sameCollection(item: ArrItem): List<ArrItem> =
    if (item.about.collection.isBlank()) emptyList() else filter { it.id != item.id && it.about.collection == item.about.collection }.sortedBy { it.year }

/** Titles from the user's own library that share the most genres, best rated first. */
fun List<ArrItem>.similarTo(item: ArrItem, limit: Int = 12): List<ArrItem> {
    val genres = item.about.genres.toSet()
    val needed = minOf(2, genres.size)
    if (needed == 0) return emptyList()
    return filter { it.id != item.id && (it.about.collection.isBlank() || it.about.collection != item.about.collection) }
        .map { it to it.about.genres.count(genres::contains) }
        .filter { it.second >= needed }
        .sortedWith(compareByDescending<Pair<ArrItem, Int>> { it.second }.thenByDescending { it.first.rating })
        .take(limit)
        .map { it.first }
}

class LibraryViewModel(app: Application, private val type: ServerType) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val selection = ServerSelection(app, type)
    private var listJob: Job? = null
    private var releaseJob: Job? = null
    private var historyJob: Job? = null
    private var episodesJob: Job? = null
    private var extrasJob: Job? = null
    private val prefs = app.getSharedPreferences("library", android.content.Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(LibraryUiState(type, asList = prefs.getBoolean("asList", false)))
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.servers.collect { all ->
                val servers = all.filter { it.serverType == type }
                _state.update { it.copy(servers = servers) }
                val pick = selection.pick(servers)
                if (pick != _state.value.server) show(pick)
            }
        }
    }

    fun selectServer(server: ServerConfig) {
        selection.remember(server)
        if (server != _state.value.server) show(server)
    }

    private fun show(server: ServerConfig?) {
        releaseJob?.cancel()
        historyJob?.cancel()
        _state.update {
            it.copy(
                server = server, items = emptyList(), error = null, genre = null,
                selectedId = null, releases = null, episodes = null, showHistory = false, history = null,
            )
        }
        refresh()
    }

    fun refresh() {
        listJob?.cancel()
        val server = _state.value.server ?: return _state.update { it.copy(loading = false) }
        listJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            apiCall { ArrClient(server).list() }
                .onSuccess { list -> _state.update { it.copy(loading = false, items = list, error = null) } }
                // Whatever is already on screen stays there.
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.toUiText()) } }
        }
    }

    fun open(request: OpenRequest) {
        viewModelScope.launch {
            // The list of servers may still be on its way from the database.
            state.first { it.servers != null }
            _state.value.servers?.firstOrNull { it.id == request.serverId }?.let(::selectServer)
            openItem(request.itemId)
        }
    }

    /** Shows a title that was just added; it appears as soon as the list is back. */
    fun openAdded(id: Long) {
        openItem(id)
        refresh()
    }

    fun openItem(id: Long) {
        releaseJob?.cancel()
        _state.update { it.copy(selectedId = id, releases = null, episodes = null, showHistory = false, extras = ItemExtras()) }
        loadExtras(id)
    }

    /** Failures stay quiet: the page is useful without these. */
    private fun loadExtras(id: Long) {
        extrasJob?.cancel()
        val server = _state.value.server ?: return
        val client = ArrClient(server)
        extrasJob = viewModelScope.launch {
            launch { apiCall { client.cast(id) }.onSuccess { v -> _state.update { it.copy(extras = it.extras.copy(cast = v)) } } }
            launch { apiCall { client.historyOf(id) }.onSuccess { v -> _state.update { it.copy(extras = it.extras.copy(history = v)) } } }
            launch { apiCall { client.qualityProfiles() }.onSuccess { v -> _state.update { it.copy(extras = it.extras.copy(profiles = v)) } } }
        }
    }

    fun closeItem() {
        extrasJob?.cancel()
        releaseJob?.cancel()
        _state.update { it.copy(selectedId = null, releases = null, episodes = null) }
    }

    fun setQuery(query: String) = _state.update { it.copy(query = query) }
    fun setFilter(filter: LibraryFilter) = _state.update { it.copy(filter = filter) }
    fun setSort(sort: LibrarySort) = _state.update { it.copy(sort = sort) }
    fun setGenre(genre: String?) = _state.update { it.copy(genre = genre) }

    fun setAsList(asList: Boolean) {
        prefs.edit().putBoolean("asList", asList).apply()
        _state.update { it.copy(asList = asList) }
    }

    fun rescan() = change(R.string.rescan_started) { rescan(it) }

    fun setProfile(profile: ArrOption) = change(R.string.profile_changed, { id ->
        updateItem(id) { it.copy(about = it.about.copy(profileId = profile.id)) }
    }) { setProfile(it, profile.id) }

    fun deleteFile(file: MediaFile) = change(R.string.file_deleted, { id ->
        _state.value.episodes?.season?.let { season ->
            updateEpisodes(season) { if (it.file?.id == file.id) it.copy(file = null, hasFile = false) else it }
        }
        if (type == ServerType.RADARR) updateItem(id) { it.copy(file = null, files = 0, sizeOnDisk = 0) }
        refresh()
    }) { deleteFile(file.id) }

    fun deleteTitle(deleteFiles: Boolean) = change(R.string.title_deleted, { id ->
        _state.update { s -> s.copy(items = s.items.filter { it.id != id }) }
        closeItem()
    }) { deleteTitle(it, deleteFiles) }

    fun automaticSearch() = change(R.string.search_started) { automaticSearch(it) }

    fun searchEpisode(episode: SeasonEpisode) = change(R.string.search_started) { searchEpisode(episode.id) }

    fun setMonitored(monitored: Boolean) = change(monitorMessage(monitored), { id ->
        updateItem(id) { it.copy(monitored = monitored) }
    }) { setMonitored(it, monitored) }

    fun setSeasonMonitored(season: Int, monitored: Boolean) = change(monitorMessage(monitored), { id ->
        updateItem(id) { item ->
            item.copy(seasons = item.seasons.map { if (it.number == season) it.copy(monitored = monitored) else it })
        }
        // The server applies it to every episode of the season.
        updateEpisodes(season) { it.copy(monitored = monitored) }
    }) { setSeasonMonitored(it, season, monitored) }

    fun setEpisodeMonitored(episode: SeasonEpisode, monitored: Boolean) = change(monitorMessage(monitored), {
        _state.value.episodes?.season?.let { season ->
            updateEpisodes(season) { if (it.id == episode.id) it.copy(monitored = monitored) else it }
        }
    }) { setEpisodeMonitored(episode.id, monitored) }

    private fun monitorMessage(monitored: Boolean) = if (monitored) R.string.now_monitored else R.string.now_unmonitored

    /** Sends a change for the open item and shows its outcome; [onDone] mirrors it on screen. */
    private fun change(message: Int, onDone: (Long) -> Unit = {}, call: ArrClient.(Long) -> Unit) {
        val server = _state.value.server ?: return
        val id = _state.value.selectedId ?: return
        viewModelScope.launch {
            val result = apiCall { ArrClient(server).call(id) }
            if (result.isSuccess) onDone(id)
            _state.update { it.copy(message = result.fold({ UiText(message) }, Throwable::toUiText)) }
        }
    }

    private fun updateItem(id: Long, edit: (ArrItem) -> ArrItem) =
        _state.update { s -> s.copy(items = s.items.map { if (it.id == id) edit(it) else it }) }

    private fun updateEpisodes(season: Int, edit: (SeasonEpisode) -> SeasonEpisode) = _state.update { s ->
        s.copy(episodes = s.episodes?.let { if (it.season == season) it.copy(list = it.list?.map(edit)) else it })
    }

    fun toggleSeason(season: Int) {
        val server = _state.value.server ?: return
        val id = _state.value.selectedId ?: return
        episodesJob?.cancel()
        if (_state.value.episodes?.season == season) return _state.update { it.copy(episodes = null) }
        _state.update { it.copy(episodes = SeasonEpisodes(season)) }
        episodesJob = viewModelScope.launch {
            val result = apiCall { ArrClient(server).episodes(id, season) }
            _state.update {
                it.copy(episodes = SeasonEpisodes(season, result.getOrDefault(emptyList()), result.exceptionOrNull()?.toUiText()))
            }
        }
    }

    fun findReleases(target: ReleaseTarget) {
        val server = _state.value.server ?: return
        val id = _state.value.selectedId ?: return
        releaseJob?.cancel()
        releaseJob = viewModelScope.launch {
            _state.update { it.copy(releases = ReleaseSearch(target)) }
            val result = apiCall {
                ArrClient(server).run {
                    when {
                        target.episodeId != null -> episodeReleases(target.episodeId)
                        target.season != null -> seasonReleases(id, target.season)
                        else -> movieReleases(id)
                    }
                }
            }
            _state.update {
                it.copy(
                    releases = ReleaseSearch(
                        target = target,
                        loading = false,
                        results = result.getOrDefault(emptyList()),
                        error = result.exceptionOrNull()?.toUiText(),
                    ),
                )
            }
        }
    }

    fun grab(release: ArrRelease) {
        val server = _state.value.server ?: return
        updateReleases { it.copy(grabbing = it.grabbing + release.guid) }
        viewModelScope.launch {
            val result = apiCall { ArrClient(server).grab(release) }
            updateReleases {
                it.copy(
                    grabbing = it.grabbing - release.guid,
                    grabbed = if (result.isSuccess) it.grabbed + release.guid else it.grabbed,
                )
            }
            _state.update { it.copy(message = result.fold({ UiText(R.string.grab_sent) }, Throwable::toUiText)) }
        }
    }

    private fun updateReleases(change: (ReleaseSearch) -> ReleaseSearch) =
        _state.update { it.copy(releases = it.releases?.let(change)) }

    fun openHistory() {
        val server = _state.value.server ?: return
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            _state.update { it.copy(showHistory = true, history = null, historyError = null) }
            val result = apiCall { ArrClient(server).history() }
            _state.update {
                it.copy(history = result.getOrDefault(emptyList()), historyError = result.exceptionOrNull()?.toUiText())
            }
        }
    }

    fun closeHistory() = _state.update { it.copy(showHistory = false) }

    fun messageShown() = _state.update { it.copy(message = null) }
}
