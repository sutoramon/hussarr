package app.hussarr.ui.photos

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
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
import app.hussarr.net.PhotoPlace
import app.hussarr.net.PhotoRights
import app.hussarr.net.PhotoSize
import app.hussarr.net.PhotoSuggestion
import app.hussarr.net.PhotoUpload
import app.hussarr.net.PhotoUploaded
import app.hussarr.net.SharedLink
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.pickedFile
import app.hussarr.ui.common.toUiText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class PhotosTab { TIMELINE, ALBUMS, PEOPLE, SERVER }

data class ImmichServerInfo(
    val version: String? = null,
    val latest: String = "",
    val counts: PhotoCounts? = null,
    val storage: ImmichStorage? = null,
    /** Null when the key does not belong to an administrator. */
    val users: List<ImmichUser>? = null,
    val queues: List<ImmichQueue>? = null,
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

/** Photos on their way to the server. */
data class UploadProgress(val done: Int, val total: Int)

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
    val can: PhotoRights = PhotoRights(),
    /** Photos that are marked for a change, by id. */
    val selected: Map<String, Photo> = emptyMap(),
    /** A change is being made. */
    val working: Boolean = false,
    val upload: UploadProgress? = null,
    /** Found for the text in the dialog for places; null while there is none. */
    val places: List<PhotoPlace>? = null,
    /** Null until loaded. */
    val links: List<SharedLink>? = null,
    /** Just made, to be handed to another app. */
    val newLink: String? = null,
    val message: UiText? = null,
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
    private var placesJob: Job? = null
    private var uploadJob: Job? = null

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
        if (server != null) {
            viewModelScope.launch {
                // Without an answer nothing can be changed, only looked at.
                apiCall { ImmichClient(server).rights() }.onSuccess { can -> _state.update { if (it.server == server) it.copy(can = can) else it } }
            }
        }
    }

    fun setTab(tab: PhotosTab) {
        _state.update { it.copy(tab = tab, selected = emptyMap()) }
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

    /** [fresh] also loads the photos of months again whose number is the same. */
    private suspend fun loadMonths(server: ServerConfig, source: PhotoSource, fresh: Boolean = false) {
        val result = apiCall { ImmichClient(server).months(source.scope) }
        changeTimeline(server, source) { old ->
            result.fold(
                { months ->
                    // Months of the same size are most likely unchanged; the others load again.
                    val same = if (fresh) emptySet() else old.months.orEmpty().toSet().intersect(months.toSet()).map { it.key }.toSet()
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
                change { copy(missingPermissions = ImmichClient.missing(it)) }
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
            val result = slots.withPermit { apiCall { ImmichClient(server).photos(month, source.scope) } }
            loading.remove(source to month.key)
            changeTimeline(server, source) { t ->
                result.fold(
                    { t.copy(photos = t.photos + (month.key to it)) },
                    { e -> t.copy(failed = t.failed + month.key, error = e.toUiText()) },
                )
            }
        }
    }

    private fun changeTimeline(server: ServerConfig, source: PhotoSource, edit: (Timeline) -> Timeline) = _state.update { s ->
        when {
            s.server != server -> s
            source == PhotoSource.Library -> s.copy(timeline = edit(s.timeline))
            s.opened?.source == source -> s.copy(opened = edit(s.opened))
            else -> s
        }
    }

    fun openAlbum(album: PhotoAlbum) = open(PhotoSource.Album(album))

    fun closeAll() {
        closeViewer()
        close()
    }

    fun openArchive() = open(PhotoSource.Archive)

    fun openTrash() = open(PhotoSource.Trash)

    private fun open(source: PhotoSource) {
        _state.update { it.copy(opened = Timeline(source)) }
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
        _state.update { it.copy(opened = null, refreshing = false, selected = emptyMap()) }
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

    // --- changes

    fun toggle(photo: Photo) = _state.update { s ->
        s.copy(selected = if (photo.id in s.selected) s.selected - photo.id else s.selected + (photo.id to photo))
    }

    /** A whole day or month: marks it, or lets it go when all of it is marked. */
    fun toggleAll(photos: List<Photo>) = _state.update { s ->
        s.copy(selected = if (photos.all { it.id in s.selected }) s.selected - photos.map { it.id }.toSet() else s.selected + photos.associateBy { it.id })
    }

    fun clearSelection() = _state.update { it.copy(selected = emptyMap()) }

    fun messageShown() = _state.update { it.copy(message = null) }

    /** Runs a change on the server, and shows it here once the server has made it. */
    private fun <T> edit(call: (ImmichClient) -> T, then: suspend (ServerConfig, T) -> Unit) {
        val server = _state.value.server ?: return
        if (_state.value.working) return
        _state.update { it.copy(working = true) }
        viewModelScope.launch {
            val result = apiCall { call(ImmichClient(server)) }
            _state.update { it.copy(working = false) }
            // Another server may be on screen by now.
            if (_state.value.server != server) return@launch
            result.fold({ then(server, it) }, { e -> _state.update { it.copy(message = e.toUiText()) } })
        }
    }

    /** Changes every page that has these photos; the selection has served its purpose. */
    private fun finish(message: UiText?, pages: (Timeline) -> Timeline = { it }) = _state.update { s ->
        val changed = s.copy(timeline = pages(s.timeline), opened = s.opened?.let(pages), selected = emptyMap(), message = message ?: s.message)
        val total = changed.current.total
        changed.copy(viewing = changed.viewing?.takeIf { total > 0 }?.coerceAtMost(total - 1))
    }

    fun favorite(photos: List<Photo>, on: Boolean) {
        val ids = photos.map { it.id }
        edit({ it.setFavorite(ids, on) }) { _, _ -> finish(null) { t -> t.change(ids.toSet()) { it.copy(favorite = on) } } }
    }

    fun archive(photos: List<Photo>, on: Boolean) {
        val ids = photos.map { it.id }
        edit({ it.setArchived(ids, on) }) { server, _ ->
            finish(UiText(if (on) R.string.archived else R.string.unarchived, ids.size)) { t ->
                // An album keeps its archived photos.
                val leaves = if (on) t.source == PhotoSource.Library || t.source is PhotoSource.Search else t.source == PhotoSource.Archive
                if (leaves) t.without(ids.toSet()) else t
            }
            loadMonths(server, PhotoSource.Library)
        }
    }

    fun trash(photos: List<Photo>) {
        val ids = photos.map { it.id }
        edit({ it.moveToTrash(ids) }) { server, _ ->
            finish(UiText(R.string.trashed, ids.size)) { it.without(ids.toSet()) }
            _state.update { s ->
                s.copy(memories = s.memories.map { m -> m.copy(photos = m.photos.filter { it.id !in ids }) }.filter { it.photos.isNotEmpty() })
            }
            loadMonths(server, PhotoSource.Library)
            loadAlbums(server)
        }
    }

    fun restore(photos: List<Photo>) {
        val ids = photos.map { it.id }
        edit({ it.restore(ids) }) { server, _ ->
            finish(UiText(R.string.restored, ids.size)) { t -> if (t.source == PhotoSource.Trash) t.without(ids.toSet()) else t }
            loadMonths(server, PhotoSource.Library)
            loadAlbums(server)
        }
    }

    /** For the list to choose from. */
    fun needAlbums() {
        val server = _state.value.server ?: return
        if (_state.value.albums == null) viewModelScope.launch { loadAlbums(server) }
    }

    fun addToAlbum(photos: List<Photo>, album: PhotoAlbum) {
        val ids = photos.map { it.id }
        edit({ it.addToAlbum(album.id, ids) }) { server, refused ->
            finish(if (refused == 0) UiText(R.string.added_to_album, album.name) else UiText(R.string.not_all_changed, refused))
            loadAlbums(server)
        }
    }

    fun createAlbum(name: String, photos: List<Photo>) = edit({ it.createAlbum(name, photos.map { p -> p.id }) }) { server, _ ->
        finish(UiText(R.string.album_created, name))
        loadAlbums(server)
    }

    fun removeFromAlbum(photos: List<Photo>, album: PhotoAlbum) {
        val ids = photos.map { it.id }
        edit({ it.removeFromAlbum(album.id, ids) }) { server, refused ->
            val source = PhotoSource.Album(album)
            if (refused == 0) {
                finish(UiText(R.string.removed_from_album, ids.size)) { t -> if (t.source == source) t.without(ids.toSet()) else t }
            } else {
                finish(UiText(R.string.not_all_changed, refused))
                loadMonths(server, source, fresh = true)
            }
            loadAlbums(server)
        }
    }

    fun renameAlbum(album: PhotoAlbum, name: String) = edit({ it.renameAlbum(album.id, name) }) { server, _ ->
        _state.update { s ->
            val opened = s.opened?.takeIf { (it.source as? PhotoSource.Album)?.album?.id == album.id }
            if (opened == null) s else s.copy(opened = opened.copy(source = PhotoSource.Album(album.copy(name = name.trim()))))
        }
        loadAlbums(server)
    }

    fun deleteAlbum(album: PhotoAlbum) = edit({ it.deleteAlbum(album.id) }) { server, _ ->
        _state.update { s ->
            val open = (s.opened?.source as? PhotoSource.Album)?.album?.id == album.id
            s.copy(opened = if (open) null else s.opened, albums = s.albums?.filter { it.id != album.id }, message = UiText(R.string.album_deleted, album.name))
        }
        loadAlbums(server)
    }

    /** [days] is how long the link works, or null for ever. */
    fun share(photos: List<Photo>, album: PhotoAlbum?, days: Int?, download: Boolean) {
        val expires = days?.let { Instant.now().plus(it.toLong(), ChronoUnit.DAYS) }
        edit({ it.share(photos.map { p -> p.id }, album?.id, expires, download) }) { _, link ->
            finish(null)
            _state.update { it.copy(newLink = link.url, links = it.links?.let { list -> listOf(link) + list }) }
        }
    }

    fun linkTaken() = _state.update { it.copy(newLink = null) }

    fun loadLinks() {
        val server = _state.value.server ?: return
        viewModelScope.launch {
            apiCall { ImmichClient(server).links() }
                .onSuccess { list -> _state.update { if (it.server == server) it.copy(links = list) else it } }
                .onFailure { e -> _state.update { it.copy(links = it.links.orEmpty(), message = e.toUiText()) } }
        }
    }

    fun deleteLink(link: SharedLink) = edit({ it.deleteLink(link.id) }) { _, _ ->
        _state.update { it.copy(links = it.links?.filter { l -> l.id != link.id }, message = UiText(R.string.link_deleted)) }
    }

    fun renamePerson(person: PhotoPerson, name: String) = edit({ it.renamePerson(person.id, name) }) { server, _ ->
        showPerson(person.copy(name = name.trim()))
        loadPeople(server)
    }

    /** [other] becomes part of [person]. */
    fun mergePeople(person: PhotoPerson, other: PhotoPerson) = edit({ it.mergePeople(person.id, other.id) }) { server, _ ->
        // Immich takes over the name when there is none yet.
        showPerson(person.copy(name = person.name.ifBlank { other.name }))
        _state.update { it.copy(message = UiText(R.string.people_merged)) }
        loadPeople(server)
    }

    private fun showPerson(person: PhotoPerson) {
        val filter = (_state.value.opened?.source as? PhotoSource.Search)?.filter ?: return
        if (filter.person?.id == person.id) search(filter.copy(person = person), now = true)
    }

    fun describe(photo: Photo, text: String) = edit({ it.setDescription(photo.id, text) }) { _, _ ->
        _state.update { s -> s.copy(details = s.details.mapValues { (id, d) -> if (id == photo.id) d.copy(description = text.trim()) else d }) }
    }

    fun setDate(photo: Photo, at: LocalDateTime) {
        val zone = _state.value.details[photo.id]?.zone ?: ZoneId.systemDefault()
        edit({ it.setDate(photo.id, at, zone) }) { server, _ ->
            finish(UiText(R.string.date_changed)) { t -> t.change(setOf(photo.id)) { it.copy(takenAt = at) } }
            // The photo moves to its new month when Immich has sorted it in.
            delay(SETTLE_MILLIS)
            loadMonths(server, PhotoSource.Library, fresh = true)
        }
    }

    fun setPlace(photos: List<Photo>, place: PhotoPlace) {
        val ids = photos.map { it.id }.toSet()
        edit({ it.setPlace(ids.toList(), place) }) { _, _ ->
            finish(UiText(R.string.place_changed)) { t -> t.change(ids) { it.copy(place = place.name) } }
            _state.update { s -> s.copy(details = s.details.mapValues { (id, d) -> if (id in ids) d.copy(place = place.name) else d }, places = null) }
        }
    }

    /** Called for every letter, so it waits until the typing stops. */
    fun findPlaces(text: String) {
        val server = _state.value.server ?: return
        placesJob?.cancel()
        if (text.trim().length < 2) return _state.update { it.copy(places = null) }
        placesJob = viewModelScope.launch {
            delay(TYPING_PAUSE)
            val found = apiCall { ImmichClient(server).places(text) }
            _state.update { it.copy(places = found.getOrDefault(emptyList())) }
        }
    }

    /** A few phones have no app to choose files with. */
    fun noPicker() = _state.update { it.copy(message = UiText(R.string.no_file_picker)) }

    fun upload(files: List<Uri>) {
        val server = _state.value.server ?: return
        if (files.isEmpty() || _state.value.upload != null) return
        val album = (_state.value.opened?.source as? PhotoSource.Album)?.album
        _state.update { it.copy(upload = UploadProgress(0, files.size)) }
        uploadJob = viewModelScope.launch {
            val client = ImmichClient(server)
            val sent = mutableListOf<PhotoUploaded>()
            var error: UiText? = null
            var failed = 0
            files.forEachIndexed { i, uri ->
                apiCall {
                    val f = pickedFile(getApplication(), uri)
                    client.upload(PhotoUpload(f.name, f.mime, f.size, f.sha1, f.time ?: Instant.now(), f.open))
                }.onSuccess { sent += it }.onFailure { failed++; error = it.toUiText() }
                _state.update { it.copy(upload = UploadProgress(i + 1, files.size)) }
            }
            if (album != null && sent.isNotEmpty()) {
                apiCall { client.addToAlbum(album.id, sent.map { it.id }) }.onFailure { error = it.toUiText() }
            }
            val known = sent.count { it.duplicate }
            _state.update {
                it.copy(
                    upload = null,
                    message = if (failed == files.size) error else UiText(R.string.upload_result, sent.size - known, known, failed),
                )
            }
            val new = sent.lastOrNull { !it.duplicate } ?: return@launch
            // Immich needs a moment for the small pictures; without them the new places would stay empty.
            for (attempt in 1..THUMBNAIL_TRIES) {
                if (apiCall { client.image(new.id, PhotoSize.THUMBNAIL) }.isSuccess) break
                delay(SETTLE_MILLIS)
            }
            if (album != null) loadMonths(server, PhotoSource.Album(album))
            loadMonths(server, PhotoSource.Library)
            loadAlbums(server)
        }
    }

    /** The file that is on its way still arrives. */
    fun cancelUpload() {
        uploadJob?.cancel()
        _state.update { it.copy(upload = null) }
        val server = _state.value.server ?: return
        viewModelScope.launch { loadMonths(server, PhotoSource.Library) }
    }

    private companion object {
        const val TYPING_PAUSE = 500L
        const val SETTLE_MILLIS = 3_000L
        const val THUMBNAIL_TRIES = 10
    }
}
