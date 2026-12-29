package app.hussarr.ui.music

import android.app.Application
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.Album
import app.hussarr.net.AlbumChoice
import app.hussarr.net.ArrFolder
import app.hussarr.net.ArrOption
import app.hussarr.net.Artist
import app.hussarr.net.ArtistCandidate
import app.hussarr.net.MusicClient
import app.hussarr.net.MusicOptions
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerPageViewModel
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What was chosen for an artist that is about to be added. */
data class ArtistForm(
    val candidate: ArtistCandidate,
    val options: MusicOptions? = null,
    val quality: ArrOption? = null,
    val metadata: ArrOption? = null,
    val folder: ArrFolder? = null,
    val albums: AlbumChoice = AlbumChoice.ALL,
    val search: Boolean = true,
    val sending: Boolean = false,
    val error: UiText? = null,
) {
    val ready: Boolean get() = quality != null && metadata != null && folder != null && !sending
}

data class ArtistSearch(val text: String = "", val loading: Boolean = false, val found: List<ArtistCandidate>? = null, val error: UiText? = null, val form: ArtistForm? = null)

/** What is open on top of the list of artists. */
data class MusicPages(
    val artist: Long? = null,
    /** Of the open artist; null while they load. */
    val albums: List<Album>? = null,
    val albumsError: UiText? = null,
    val adding: ArtistSearch? = null,
)

class MusicViewModel(app: Application) : ServerPageViewModel<List<Artist>>(app, setOf(ServerType.LIDARR)) {
    private val _pages = MutableStateFlow(MusicPages())
    val pages = _pages.asStateFlow()
    private var albumJob: Job? = null
    private var searchJob: Job? = null
    private val client get() = state.value.server?.let(::MusicClient)

    override fun load(server: ServerConfig) = MusicClient(server).artists().sortedBy { it.sortName }

    override fun show(server: ServerConfig?) {
        _pages.value = MusicPages()
        super.show(server)
    }

    fun open(artist: Long) {
        _pages.update { MusicPages(artist) }
        loadAlbums(artist)
    }

    /** From the search over all services. */
    fun open(server: Long, artist: Long) {
        state.value.servers.firstOrNull { it.id == server }?.let { if (it != state.value.server) selectServer(it) }
        open(artist)
    }

    fun close() {
        albumJob?.cancel()
        _pages.update { it.copy(artist = null, albums = null, albumsError = null) }
    }

    fun loadAlbums(artist: Long) {
        val client = client ?: return
        albumJob?.cancel()
        albumJob = viewModelScope.launch {
            apiCall { client.albums(artist) }
                .onSuccess { list -> _pages.update { it.copy(albums = list, albumsError = null) } }
                .onFailure { e -> _pages.update { it.copy(albumsError = e.toUiText()) } }
        }
    }

    fun setMonitored(artist: Artist, on: Boolean) {
        change { list -> list.map { if (it.id == artist.id) it.copy(monitored = on) else it } }
        act("artist") { MusicClient(it).setMonitored(artist.id, on) }
    }

    fun setMonitored(album: Album, on: Boolean) {
        _pages.update { p -> p.copy(albums = p.albums?.map { if (it.id == album.id) it.copy(monitored = on) else it }) }
        act("album${album.id}") { MusicClient(it).setAlbumMonitored(album.id, on) }
    }

    fun search(artist: Artist) = act("search", UiText(R.string.searching_for, artist.name)) { MusicClient(it).search(artist.id) }
    fun search(album: Album) = act("search", UiText(R.string.searching_for, album.title)) { MusicClient(it).searchAlbum(album.id) }

    fun delete(artist: Artist, files: Boolean) {
        close()
        act("delete", UiText(R.string.artist_deleted, artist.name)) { MusicClient(it).delete(artist.id, files) }
    }

    // --- adding

    fun startAdding() = _pages.update { it.copy(adding = ArtistSearch()) }

    /** Back from the form to the results, and from there to the list. */
    fun cancelAdding() {
        searchJob?.cancel()
        _pages.update { it.copy(adding = it.adding?.takeIf { a -> a.form != null }?.copy(form = null)) }
    }

    fun find(text: String) {
        val client = client ?: return
        searchJob?.cancel()
        _pages.update { it.copy(adding = ArtistSearch(text, loading = text.length > 1, found = it.adding?.found?.takeIf { text.length > 1 })) }
        if (text.length < 2) return
        searchJob = viewModelScope.launch {
            delay(600)
            val result = apiCall { client.lookup(text.trim()) }
            _pages.update { it.copy(adding = it.adding?.copy(loading = false, found = result.getOrNull(), error = result.exceptionOrNull()?.toUiText())) }
        }
    }

    fun choose(candidate: ArtistCandidate) {
        if (candidate.libraryId != null) {
            _pages.update { it.copy(adding = null) }
            return open(candidate.libraryId)
        }
        val client = client ?: return
        setForm(ArtistForm(candidate))
        viewModelScope.launch {
            val result = apiCall { client.options() }
            _pages.value.adding?.form?.let { f ->
                val o = result.getOrNull()
                setForm(f.copy(options = o, quality = o?.quality?.firstOrNull(), metadata = o?.metadata?.firstOrNull(), folder = o?.folders?.firstOrNull(), error = result.exceptionOrNull()?.toUiText()))
            }
        }
    }

    fun setForm(form: ArtistForm) = _pages.update { it.copy(adding = it.adding?.copy(form = form)) }

    fun add() {
        val client = client ?: return
        val form = _pages.value.adding?.form?.takeIf { it.ready } ?: return
        setForm(form.copy(sending = true, error = null))
        viewModelScope.launch {
            apiCall { client.add(form.candidate, form.quality!!.id, form.metadata!!.id, form.folder!!.path, form.albums, form.search) }
                .onSuccess {
                    _pages.update { it.copy(adding = null) }
                    tell(UiText(R.string.artist_added, form.candidate.artist.name))
                    refresh()
                }
                .onFailure { e -> setForm(form.copy(error = e.toUiText())) }
        }
    }
}
