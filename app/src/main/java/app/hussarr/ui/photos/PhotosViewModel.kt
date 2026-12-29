package app.hussarr.ui.photos

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.data.AppSettings
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.data.SettingsStore
import app.hussarr.net.ImmichClient
import app.hussarr.net.ImmichQueue
import app.hussarr.net.ImmichStorage
import app.hussarr.net.ImmichUser
import app.hussarr.net.Photo
import app.hussarr.net.PhotoAlbum
import app.hussarr.net.PhotoCounts
import app.hussarr.net.PhotoDetails
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PhotoMemory
import app.hussarr.net.PhotoMonth
import app.hussarr.net.PhotoPerson
import app.hussarr.net.PhotoSuggestion
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate

enum class PhotosTab { TIMELINE, ALBUMS, PEOPLE, SERVER }

/** Where the photos of a page come from. */
sealed interface PhotoSource {
    data object Library : PhotoSource
    data class Album(val album: PhotoAlbum) : PhotoSource
    data class Memory(val memory: PhotoMemory) : PhotoSource
    data class Search(val filter: PhotoFilter) : PhotoSource
}

/**
 * The photos of one page, by month. For the library and albums only the size of every month is known
 * at first, and photos arrive month by month; so a position in the whole list is valid before its
 * photo is. Search results grow at the end instead, while [next] is set.
 */
data class Timeline(
    val source: PhotoSource = PhotoSource.Library,
    /** Null until loaded. A single month without a key means that the order is not by date. */
    val months: List<PhotoMonth>? = null,
    val photos: Map<String, List<Photo>> = emptyMap(),
    val failed: Set<String> = emptySet(),
    val error: UiText? = null,
    val next: String? = null,
    /** All results of a search, when the server counts them. */
    val matches: Int? = null,
) {
    val total: Int by lazy { months.orEmpty().sumOf { it.count } }

    /** Index of the first photo of each month within the whole list. */
    private val starts: List<Int> by lazy { months.orEmpty().runningFold(0) { sum, m -> sum + m.count } }

    fun monthAt(index: Int): PhotoMonth? {
        val months = months ?: return null
        val found = starts.binarySearch(index)
        return months.getOrNull(if (found >= 0) found else -found - 2)
    }

    fun photoAt(index: Int): Photo? {
        val month = monthAt(index) ?: return null
        return photos[month.key]?.getOrNull(index - startOf(month))
    }

    fun startOf(month: PhotoMonth): Int = starts[months!!.indexOf(month)]

    companion object {
        /** A page whose photos are all known. */
        fun of(source: PhotoSource, photos: List<Photo>, byDate: Boolean, next: String? = null, matches: Int? = null): Timeline {
            val groups = photos.groupBy { p ->
                if (byDate) p.takenAt?.toLocalDate()?.withDayOfMonth(1)?.toString() ?: LocalDate.ofEpochDay(0).toString() else ""
            }
            return Timeline(source, groups.map { (key, list) -> PhotoMonth(key, list.size) }, groups, next = next, matches = matches)
        }
    }
}

data class ImmichServerInfo(
    val version: String? = null,
    val latest: String = "",
    val counts: PhotoCounts? = null,
    val storage: ImmichStorage? = null,
    /** Null when the key does not belong to an administrator. */
    val users: List<ImmichUser>? = null,
    val queues: List<ImmichQueue>? = null,
    val keyCanWrite: Boolean = false,
    /** What the key lacks for all features to work. */
    val missingPermissions: List<String> = emptyList(),
    val loaded: Boolean = false,
    val error: UiText? = null,
)

/** Values to choose from in the filters. */
data class FilterChoices(
    val people: List<PhotoPerson> = emptyList(),
    val countries: List<String> = emptyList(),
    /** Of the country that is chosen. */
    val cities: List<String> = emptyList(),
    val cameras: List<String> = emptyList(),
)

data class PhotosUiState(
    val servers: List<ServerConfig> = emptyList(),
    val server: ServerConfig? = null,
    val tab: PhotosTab = PhotosTab.TIMELINE,
    val timeline: Timeline = Timeline(),
    val memories: List<PhotoMemory> = emptyList(),
    /** Null until loaded. */
    val albums: List<PhotoAlbum>? = null,
    val albumsError: UiText? = null,
    val people: List<PhotoPerson>? = null,
    val peopleError: UiText? = null,
    /** An album, a memory or a search that is open on top of the tabs. */
    val opened: Timeline? = null,
    val choices: FilterChoices = FilterChoices(),
    val info: ImmichServerInfo = ImmichServerInfo(),
    val refreshing: Boolean = false,
    /** Position of the photo that is open, in [current]. */
    val viewing: Int? = null,
    val details: Map<String, PhotoDetails> = emptyMap(),
) {
    val current: Timeline get() = opened ?: timeline
}

class PhotosViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val selection = ServerSelection(app, ServerType.IMMICH)
    private val store = SettingsStore.get(app)
    private val loading = mutableSetOf<Pair<PhotoSource, String>>()
    private val slots = Semaphore(3)
    private var job: Job? = null
    private var searchJob: Job? = null
    private var citiesJob: Job? = null

    private val _state = MutableStateFlow(PhotosUiState())
    val state = _state.asStateFlow()
    val settings = store.settings

    init {
        viewModelScope.launch {
            repo.servers.collect { all ->
                val servers = all.filter { it.serverType == ServerType.IMMICH }
                _state.update { it.copy(servers = servers) }
                val pick = selection.pick(servers)
                if (pick != _state.value.server) show(pick)
            }
        }
    }

    fun changeSettings(change: (AppSettings) -> AppSettings) = store.update(change)

    fun selectServer(server: ServerConfig) {
        selection.remember(server)
        show(server)
    }

    private fun show(server: ServerConfig?) {
        loading.clear()
        searchJob?.cancel()
        _state.update { PhotosUiState(servers = it.servers, server = server, tab = it.tab) }
        refresh()
    }

    fun setTab(tab: PhotosTab) {
        _state.update { it.copy(tab = tab) }
        val s = _state.value
        val missing = when (tab) {
            PhotosTab.TIMELINE -> s.timeline.months == null
            PhotosTab.ALBUMS -> s.albums == null
            PhotosTab.PEOPLE -> s.people == null
            PhotosTab.SERVER -> !s.info.loaded
        }
        if (missing) refresh()
    }

    /** Reloads what is on screen. */
    fun refresh() {
        val s = _state.value
        val server = s.server ?: return
        val opened = s.opened?.source
        if (opened is PhotoSource.Search) return search(opened.filter, now = true)
        if (opened is PhotoSource.Memory) return
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            when {
                opened != null -> loadMonths(server, opened)
                s.tab == PhotosTab.TIMELINE -> coroutineScope {
                    launch { loadMemories(server) }
                    loadMonths(server, PhotoSource.Library)
                }
                s.tab == PhotosTab.ALBUMS -> loadAlbums(server)
                s.tab == PhotosTab.PEOPLE -> loadPeople(server)
                else -> loadInfo(server)
            }
            _state.update { it.copy(refreshing = false) }
        }
    }

    private suspend fun loadMonths(server: ServerConfig, source: PhotoSource) {
        val result = apiCall { ImmichClient(server).months(source.albumId) }
        changeTimeline(server, source) { old ->
            result.fold(
                { months ->
                    // Months of the same size are most likely unchanged; the others load again.
                    val same = old.months.orEmpty().toSet().intersect(months.toSet()).map { it.key }.toSet()
                    old.copy(months = months, photos = old.photos.filterKeys { it in same }, failed = emptySet(), error = null)
                },
                { old.copy(error = it.toUiText()) },
            )
        }
    }

    /** An extra: without the permission for it, or without memories, the row is just not there. */
    private suspend fun loadMemories(server: ServerConfig) {
        apiCall { ImmichClient(server).memories(LocalDate.now()) }.onSuccess { list ->
            _state.update { if (it.server == server) it.copy(memories = list) else it }
        }
    }

    private suspend fun loadAlbums(server: ServerConfig) {
        val result = apiCall { ImmichClient(server).albums() }
        _state.update { s ->
            if (s.server != server) return@update s
            // Albums that are already on screen stay there when a reload fails.
            s.copy(albums = result.getOrNull() ?: s.albums, albumsError = result.exceptionOrNull()?.toUiText())
        }
    }

    private suspend fun loadPeople(server: ServerConfig) {
        val result = apiCall { ImmichClient(server).people() }
        _state.update { s ->
            if (s.server != server) return@update s
            s.copy(
                people = result.getOrNull() ?: s.people,
                peopleError = result.exceptionOrNull()?.toUiText(),
                choices = s.choices.copy(people = result.getOrNull()?.filter { it.name.isNotBlank() } ?: s.choices.people),
            )
        }
    }

    /** Each part on its own: what the key may not see is simply left out. */
    private suspend fun loadInfo(server: ServerConfig) = coroutineScope {
        val client = ImmichClient(server)
        fun change(edit: ImmichServerInfo.() -> ImmichServerInfo) =
            _state.update { if (it.server == server) it.copy(info = it.info.edit()) else it }

        val version = apiCall { client.version() }
        change { copy(version = version.getOrNull() ?: this.version, error = version.exceptionOrNull()?.toUiText(), loaded = true) }
        if (version.isFailure) return@coroutineScope
        launch {
            apiCall { client.permissions() }.onSuccess {
                change { copy(keyCanWrite = ImmichClient.canWrite(it), missingPermissions = ImmichClient.missing(it)) }
            }
        }
        launch { apiCall { client.latestVersion() }.onSuccess { change { copy(latest = it) } } }
        launch { apiCall { client.counts() }.onSuccess { change { copy(counts = it) } } }
        launch { apiCall { client.storage() }.onSuccess { change { copy(storage = it) } } }
        launch { apiCall { client.users() }.onSuccess { change { copy(users = it) } } }
        launch { apiCall { client.queues() }.onSuccess { change { copy(queues = it) } } }
    }

    /** Called for every month that comes into view; loads each one once. */
    fun need(month: PhotoMonth) {
        val s = _state.value
        val server = s.server ?: return
        val source = s.current.source
        if (month.key in s.current.photos || month.key in s.current.failed || !loading.add(source to month.key)) return
        viewModelScope.launch {
            val result = slots.withPermit { apiCall { ImmichClient(server).photos(month, source.albumId) } }
            loading.remove(source to month.key)
            changeTimeline(server, source) { t ->
                result.fold(
                    { t.copy(photos = t.photos + (month.key to it)) },
                    { e -> t.copy(failed = t.failed + month.key, error = e.toUiText()) },
                )
            }
        }
    }

    private val PhotoSource.albumId: String? get() = (this as? PhotoSource.Album)?.album?.id

    private fun changeTimeline(server: ServerConfig, source: PhotoSource, edit: (Timeline) -> Timeline) = _state.update { s ->
        when {
            s.server != server -> s
            source == PhotoSource.Library -> s.copy(timeline = edit(s.timeline))
            s.opened?.source == source -> s.copy(opened = edit(s.opened))
            else -> s
        }
    }

    fun openAlbum(album: PhotoAlbum) {
        _state.update { it.copy(opened = Timeline(PhotoSource.Album(album))) }
        refresh()
    }

    fun openMemory(memory: PhotoMemory) =
        _state.update { it.copy(opened = Timeline.of(PhotoSource.Memory(memory), memory.photos, byDate = true)) }

    fun openSearch(filter: PhotoFilter = PhotoFilter()) {
        search(filter, now = true)
        loadChoices()
    }

    fun close() {
        searchJob?.cancel()
        _state.update { it.copy(opened = null, refreshing = false) }
    }

    /** Called for every change of the search page; waits a moment while the user is typing. */
    fun search(filter: PhotoFilter, now: Boolean = false) {
        val server = _state.value.server ?: return
        val source = PhotoSource.Search(filter)
        val before = (_state.value.opened?.source as? PhotoSource.Search)?.filter
        searchJob?.cancel()
        // The old results stay until the new ones are there.
        _state.update { s ->
            val old = s.opened?.takeIf { it.source is PhotoSource.Search && !filter.isEmpty } ?: Timeline(source)
            s.copy(opened = old.copy(source = source, next = null, matches = null, error = null), refreshing = !filter.isEmpty)
        }
        if (filter.country != null && filter.country != before?.country) loadCities(server, filter.country)
        if (filter.isEmpty) return
        searchJob = viewModelScope.launch {
            if (!now) delay(TYPING_PAUSE)
            val client = ImmichClient(server)
            val result = apiCall { client.search(filter) }
            changeTimeline(server, source) { old ->
                result.fold(
                    { Timeline.of(source, it.photos, !filter.byRelevance, it.next) },
                    { old.copy(months = null, photos = emptyMap(), error = it.toUiText()) },
                )
            }
            _state.update { it.copy(refreshing = false) }
            if (result.isSuccess) {
                apiCall { client.count(filter) }.onSuccess { count -> changeTimeline(server, source) { it.copy(matches = count) } }
            }
        }
    }

    /** The next page of search results, when the end of the list comes into view. */
    fun more() {
        val s = _state.value
        val server = s.server ?: return
        val source = s.opened?.source as? PhotoSource.Search ?: return
        val cursor = s.opened.next ?: return
        if (!loading.add(source to cursor)) return
        viewModelScope.launch {
            val result = apiCall { ImmichClient(server).search(source.filter, cursor) }
            loading.remove(source to cursor)
            changeTimeline(server, source) { t ->
                // A newer search with the same filter starts over.
                if (t.next != cursor) return@changeTimeline t
                result.fold(
                    { page ->
                        val known = t.photos.values.flatten()
                        val ids = known.mapTo(HashSet()) { it.id }
                        Timeline.of(source, known + page.photos.filter { it.id !in ids }, !source.filter.byRelevance, page.next, t.matches)
                    },
                    { t.copy(next = null, error = it.toUiText()) },
                )
            }
        }
    }

    private fun loadChoices() {
        val server = _state.value.server ?: return
        val client = ImmichClient(server)
        fun change(edit: FilterChoices.() -> FilterChoices) =
            _state.update { if (it.server == server) it.copy(choices = it.choices.edit()) else it }
        if (_state.value.people == null) viewModelScope.launch { loadPeople(server) }
        if (_state.value.choices.countries.isEmpty()) {
            viewModelScope.launch { apiCall { client.suggestions(PhotoSuggestion.COUNTRY) }.onSuccess { change { copy(countries = it) } } }
            viewModelScope.launch { apiCall { client.suggestions(PhotoSuggestion.CAMERA) }.onSuccess { change { copy(cameras = it) } } }
        }
    }

    private fun loadCities(server: ServerConfig, country: String) {
        citiesJob?.cancel()
        _state.update { it.copy(choices = it.choices.copy(cities = emptyList())) }
        citiesJob = viewModelScope.launch {
            apiCall { ImmichClient(server).suggestions(PhotoSuggestion.CITY, country) }.onSuccess { list ->
                _state.update { if (it.server == server) it.copy(choices = it.choices.copy(cities = list)) else it }
            }
        }
    }

    fun view(index: Int) = _state.update { it.copy(viewing = index) }

    fun closeViewer() = _state.update { it.copy(viewing = null) }

    fun loadDetails(photo: Photo) {
        val server = _state.value.server ?: return
        if (photo.id in _state.value.details) return
        viewModelScope.launch {
            apiCall { ImmichClient(server).details(photo.id) }.onSuccess { d ->
                _state.update { it.copy(details = it.details + (photo.id to d)) }
            }
        }
    }

    private companion object {
        const val TYPING_PAUSE = 500L
    }
}
