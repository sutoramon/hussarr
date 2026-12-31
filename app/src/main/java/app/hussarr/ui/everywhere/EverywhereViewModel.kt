package app.hussarr.ui.everywhere

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrItem
import app.hussarr.net.Artist
import app.hussarr.net.HaEntity
import app.hussarr.net.HomeAssistantClient
import app.hussarr.net.ImmichClient
import app.hussarr.net.MusicClient
import app.hussarr.net.PaperDocument
import app.hussarr.net.PaperFilter
import app.hussarr.net.PaperlessClient
import app.hussarr.net.Photo
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PlexClient
import app.hussarr.net.PlexItem
import app.hussarr.net.ProxmoxClient
import app.hussarr.net.ProxmoxGuest
import app.hussarr.net.apiCall
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One thing that was found, and where. */
sealed interface Hit {
    val server: ServerConfig

    /** A series or a movie. */
    data class Title(override val server: ServerConfig, val item: ArrItem) : Hit
    data class Music(override val server: ServerConfig, val artist: Artist) : Hit
    data class Plex(override val server: ServerConfig, val item: PlexItem) : Hit
    data class Document(override val server: ServerConfig, val document: PaperDocument) : Hit
    /** Opens the photo search with the same [text]. */
    data class Picture(override val server: ServerConfig, val photo: Photo, val text: String) : Hit
    data class Guest(override val server: ServerConfig, val guest: ProxmoxGuest) : Hit
    data class Device(override val server: ServerConfig, val entity: HaEntity) : Hit
}

data class EverywhereUiState(
    val text: String = "",
    /** Types that can be searched, of the servers there are. */
    val types: Set<ServerType> = emptySet(),
    val hits: List<Hit> = emptyList(),
    /** Servers that have not answered yet. */
    val waiting: Int = 0,
    val failed: List<ServerConfig> = emptyList(),
    /** What [hits] were found for. */
    val shownFor: String = "",
)

/** Whether all words are in it, without regard to accents and case. */
internal fun matches(text: String, words: List<String>): Boolean = plain(text).let { t -> words.all { it in t } }

internal fun plain(text: String): String = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

class EverywhereViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(EverywhereUiState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    /** Libraries are searched on the phone, so one load is enough for every letter that follows. */
    private val lists = mutableMapOf<ServerConfig, List<Hit>>()

    init {
        viewModelScope.launch {
            ServerRepository.from(app).servers.collect { all -> _state.update { it.copy(types = all.map { s -> s.serverType }.filter { t -> t in TYPES }.toSet()) } }
        }
    }

    fun search(text: String) {
        job?.cancel()
        _state.update { it.copy(text = text, waiting = 0) }
        val query = text.trim()
        if (query.length < 2) return _state.update { it.copy(hits = emptyList(), failed = emptyList(), shownFor = "") }
        job = viewModelScope.launch {
            delay(350)
            val servers = ServerRepository.from(getApplication()).servers.first().filter { it.serverType in TYPES }
            _state.update { it.copy(waiting = servers.size) }
            // What was found for the last text stays until the first answer.
            var fresh = false
            servers.forEach { s ->
                launch {
                    val result = async { find(s, query) }.await()
                    _state.update { old ->
                        val base = if (fresh) old else old.copy(hits = emptyList(), failed = emptyList())
                        fresh = true
                        base.copy(
                            hits = base.hits + result.getOrDefault(emptyList()), waiting = base.waiting - 1, shownFor = query,
                            failed = if (result.isFailure) base.failed + s else base.failed,
                        )
                    }
                }
            }
        }
    }

    private suspend fun find(s: ServerConfig, query: String): Result<List<Hit>> {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        return when (s.serverType) {
            ServerType.PAPERLESS -> apiCall { PaperlessClient(s).search(PaperFilter(text = query)).documents.take(MOST).map { Hit.Document(s, it) } }
            ServerType.PLEX -> apiCall { PlexClient(s).search(query).take(MOST).map { Hit.Plex(s, it) } }
            ServerType.IMMICH -> apiCall { ImmichClient(s).search(PhotoFilter(text = query), size = MOST).photos.map { Hit.Picture(s, it, query) } }
            else -> {
                val known = lists[s]?.let { Result.success(it) } ?: apiCall {
                    when (s.serverType) {
                        ServerType.LIDARR -> MusicClient(s).artists().map { Hit.Music(s, it) }
                        ServerType.PROXMOX -> ProxmoxClient(s).cluster().guests.map { Hit.Guest(s, it) }
                        ServerType.HOME_ASSISTANT -> HomeAssistantClient(s).entities().map { Hit.Device(s, it) }
                        else -> ArrClient(s).list().map { Hit.Title(s, it) }
                    }
                }.onSuccess { lists[s] = it }
                known.map { list -> list.filter { matches(it.words, words) }.sortedBy { !plain(it.words).startsWith(words.first()) }.take(MOST) }
            }
        }
    }

    private val Hit.words: String
        get() = when (this) {
            is Hit.Title -> "${item.title} ${item.about.originalTitle}"
            is Hit.Music -> artist.name
            is Hit.Guest -> "${guest.name} ${guest.number}"
            is Hit.Device -> "${entity.name} ${entity.area}"
            else -> ""
        }

    private companion object {
        const val MOST = 12
        val TYPES = setOf(
            ServerType.SONARR, ServerType.RADARR, ServerType.LIDARR, ServerType.PAPERLESS, ServerType.IMMICH, ServerType.HOME_ASSISTANT, ServerType.PLEX,
            ServerType.PROXMOX,
        )
    }
}
