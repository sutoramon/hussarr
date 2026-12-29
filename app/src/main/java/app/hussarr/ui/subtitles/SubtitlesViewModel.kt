package app.hussarr.ui.subtitles

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.BazarrClient
import app.hussarr.net.MissingSubtitles
import app.hussarr.net.SubtitleLanguage
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SubtitlesUiState(
    val servers: List<ServerConfig> = emptyList(),
    val server: ServerConfig? = null,
    val loading: Boolean = false,
    /** Null until the first successful load. */
    val missing: List<MissingSubtitles>? = null,
    /** Searches that are running. */
    val busy: Set<Pair<MissingSubtitles, SubtitleLanguage>> = emptySet(),
    val error: UiText? = null,
    val message: UiText? = null,
)

class SubtitlesViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val selection = ServerSelection(app, ServerType.BAZARR)
    private var job: Job? = null

    private val _state = MutableStateFlow(SubtitlesUiState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.servers.collect { all ->
                val servers = all.filter { it.serverType == ServerType.BAZARR }
                _state.update { it.copy(servers = servers) }
                val pick = selection.pick(servers)
                if (pick != _state.value.server) show(pick)
            }
        }
    }

    fun selectServer(server: ServerConfig) {
        selection.remember(server)
        show(server)
    }

    private fun show(server: ServerConfig?) {
        _state.update { it.copy(server = server, missing = null, error = null) }
        refresh()
    }

    fun refresh() {
        job?.cancel()
        val server = _state.value.server ?: return
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            apiCall { BazarrClient(server).missing() }
                .onSuccess { list -> _state.update { it.copy(loading = false, missing = list, error = null) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.toUiText()) } }
        }
    }

    fun download(item: MissingSubtitles, language: SubtitleLanguage) {
        val server = _state.value.server ?: return
        val key = item to language
        _state.update { it.copy(busy = it.busy + key) }
        viewModelScope.launch {
            val result = apiCall {
                val client = BazarrClient(server)
                client.download(item, language)
                // The call succeeds even when no provider has the subtitles; the list tells.
                client.missing()
            }
            _state.update { it.copy(busy = it.busy - key) }
            result.onSuccess { list ->
                val still = list.firstOrNull { it.id == item.id && it.seriesId == item.seriesId }?.languages.orEmpty()
                val found = language !in still
                _state.update {
                    it.copy(missing = list, message = UiText(if (found) R.string.subtitles_found else R.string.subtitles_not_found))
                }
            }.onFailure { e -> _state.update { it.copy(message = e.toUiText()) } }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
}
