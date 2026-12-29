package app.hussarr.ui.search

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.R
import app.hussarr.data.ServerType
import app.hussarr.net.DownloadClient
import app.hussarr.net.IndexerClient
import app.hussarr.net.ProwlarrClient
import app.hussarr.net.SearchResult
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    /** Null until the database has answered. */
    val servers: List<ServerConfig>? = null,
    val server: ServerConfig? = null,
    val query: String = "",
    val loading: Boolean = false,
    /** Null until something has been searched for. */
    val results: List<SearchResult>? = null,
    val error: UiText? = null,
    /** Download clients a result can be sent to. */
    val clients: List<ServerConfig> = emptyList(),
    /** Results that are being sent, and that were accepted, by guid. */
    val sending: Set<String> = emptySet(),
    val sent: Set<String> = emptySet(),
    val message: UiText? = null,
) {
    fun canSend(result: SearchResult): Boolean =
        clients.any { it.accepts(result) } || server?.serverType == ServerType.PROWLARR
}

private fun ServerConfig.accepts(result: SearchResult) =
    serverType == if (result.usenet) ServerType.SABNZBD else ServerType.QBITTORRENT

class SearchViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val selection = ServerSelection(app, "SEARCH")
    private val clientSelection = ServerSelection(app, "DOWNLOADS")
    private var job: Job? = null

    private val _state = MutableStateFlow(SearchUiState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.servers.collect { all ->
                val servers = all.filter { it.serverType in IndexerClient.TYPES }
                _state.update { it.copy(servers = servers, server = selection.pick(servers), clients = all.filter { c -> c.serverType in DownloadClient.TYPES }) }
            }
        }
    }

    fun selectServer(server: ServerConfig) {
        selection.remember(server)
        _state.update { it.copy(server = server) }
        if (_state.value.results != null) search()
    }

    fun setQuery(query: String) = _state.update { it.copy(query = query) }

    fun search() {
        val server = _state.value.server ?: return
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, results = null) }
            val result = apiCall { IndexerClient.of(server).search(query) }
            _state.update {
                it.copy(loading = false, results = result.getOrNull(), error = result.exceptionOrNull()?.toUiText())
            }
        }
    }

    /** Prefers the user's own download client; without one Prowlarr can use the client set up there. */
    fun send(result: SearchResult) {
        val s = _state.value
        val server = s.server ?: return
        val fitting = s.clients.filter { it.accepts(result) }
        val client = clientSelection.pick(fitting)
        _state.update { it.copy(sending = it.sending + result.guid) }
        viewModelScope.launch {
            val outcome = apiCall {
                if (client != null) DownloadClient.of(client).add(result.link) else ProwlarrClient(server).grab(result)
            }
            _state.update {
                it.copy(
                    sending = it.sending - result.guid,
                    sent = if (outcome.isSuccess) it.sent + result.guid else it.sent,
                    message = outcome.fold(
                        { UiText(R.string.sent_to, client?.displayName ?: server.displayName) },
                        Throwable::toUiText,
                    ),
                )
            }
        }
    }

    fun showMessage(message: UiText) = _state.update { it.copy(message = message) }
    fun messageShown() = _state.update { it.copy(message = null) }
}
