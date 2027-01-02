package app.hussarr.ui.requests

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.MediaDetails
import app.hussarr.net.MediaRequest
import app.hussarr.net.RequestState
import app.hussarr.net.SeerrClient
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RequestsUiState(
    val servers: List<ServerConfig> = emptyList(),
    val server: ServerConfig? = null,
    val loading: Boolean = false,
    /** Also those that are decided already. */
    val all: Boolean = false,
    /** Null until the first successful load. */
    val requests: List<MediaRequest>? = null,
    /** Arrives after the requests, by request id. */
    val details: Map<Long, MediaDetails> = emptyMap(),
    /** Requests a decision is being sent for. */
    val busy: Set<Long> = emptySet(),
    val error: UiText? = null,
    val message: UiText? = null,
)

class RequestsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val selection = ServerSelection(app, ServerType.SEERR)
    private var job: Job? = null

    private val _state = MutableStateFlow(RequestsUiState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.servers.collect { all ->
                val servers = all.filter { it.serverType == ServerType.SEERR }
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
        _state.update { it.copy(server = server, requests = null, details = emptyMap(), error = null) }
        refresh()
    }

    fun refresh() {
        job?.cancel()
        val server = _state.value.server ?: return
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val client = SeerrClient(server)
            apiCall { if (_state.value.all) client.all() else client.pending() }
                .onSuccess { list ->
                    _state.update { it.copy(loading = false, requests = list, error = null) }
                    list.filter { it.id !in _state.value.details }.forEach { request ->
                        launch {
                            apiCall { client.details(request) }.onSuccess { d ->
                                _state.update { it.copy(details = it.details + (request.id to d)) }
                            }
                        }
                    }
                }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.toUiText()) } }
        }
    }

    fun showAll(all: Boolean) {
        if (all == _state.value.all) return
        _state.update { it.copy(all = all, requests = null, error = null) }
        refresh()
    }

    fun decide(request: MediaRequest, approve: Boolean) {
        val server = _state.value.server ?: return
        _state.update { it.copy(busy = it.busy + request.id) }
        viewModelScope.launch {
            val result = apiCall { SeerrClient(server).decide(request, approve) }
            _state.update {
                it.copy(
                    busy = it.busy - request.id,
                    requests = when {
                        result.isFailure -> it.requests
                        it.all -> it.requests?.map { r -> if (r.id == request.id) r.copy(state = if (approve) RequestState.APPROVED else RequestState.DECLINED) else r }
                        else -> it.requests?.filter { r -> r.id != request.id }
                    },
                    message = result.fold(
                        { UiText(if (approve) R.string.request_approved else R.string.request_declined) },
                        Throwable::toUiText,
                    ),
                )
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
}
