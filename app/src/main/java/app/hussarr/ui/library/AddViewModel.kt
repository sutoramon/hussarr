package app.hussarr.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.data.ServerConfig
import app.hussarr.net.ArrCandidate
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrFolder
import app.hussarr.net.ArrOption
import app.hussarr.net.MonitorChoice
import app.hussarr.net.apiCall
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The choices for the title that is about to be added. */
data class AddForm(
    val candidate: ArrCandidate,
    /** Null while loading. */
    val profiles: List<ArrOption>? = null,
    val folders: List<ArrFolder> = emptyList(),
    val profile: ArrOption? = null,
    val folder: ArrFolder? = null,
    val monitor: MonitorChoice = MonitorChoice.ALL,
    val search: Boolean = true,
    val sending: Boolean = false,
    val error: UiText? = null,
) {
    val ready: Boolean get() = profile != null && folder != null && !sending
}

data class AddUiState(
    val server: ServerConfig? = null,
    val query: String = "",
    val loading: Boolean = false,
    /** Null until something has been searched for. */
    val results: List<ArrCandidate>? = null,
    val error: UiText? = null,
    val form: AddForm? = null,
    /** Library id of the title that was just added. */
    val added: Long? = null,
)

class AddViewModel(app: Application) : AndroidViewModel(app) {
    private var job: Job? = null

    private val _state = MutableStateFlow(AddUiState())
    val state = _state.asStateFlow()

    fun start(server: ServerConfig) {
        if (_state.value.server != server) _state.value = AddUiState(server)
    }

    fun reset() {
        job?.cancel()
        _state.value = AddUiState()
    }

    fun setQuery(query: String) = _state.update { it.copy(query = query) }

    fun search() {
        val server = _state.value.server ?: return
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, results = null, error = null) }
            val result = apiCall { ArrClient(server).lookup(query) }
            _state.update { it.copy(loading = false, results = result.getOrNull(), error = result.exceptionOrNull()?.toUiText()) }
        }
    }

    fun choose(candidate: ArrCandidate) {
        val server = _state.value.server ?: return
        _state.update { it.copy(form = AddForm(candidate)) }
        viewModelScope.launch {
            val result = apiCall { ArrClient(server).run { qualityProfiles() to rootFolders() } }
            change { form ->
                result.fold(
                    { (profiles, folders) ->
                        form.copy(profiles = profiles, folders = folders, profile = profiles.firstOrNull(), folder = folders.firstOrNull())
                    },
                    { form.copy(profiles = emptyList(), error = it.toUiText()) },
                )
            }
        }
    }

    fun change(edit: (AddForm) -> AddForm) = _state.update { it.copy(form = it.form?.let(edit)) }

    fun closeForm() = _state.update { it.copy(form = null) }

    fun add() {
        val server = _state.value.server ?: return
        val form = _state.value.form?.takeIf { it.ready } ?: return
        change { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            apiCall { ArrClient(server).add(form.candidate, form.profile!!.id, form.folder!!.path, form.monitor, form.search) }
                .onSuccess { id -> _state.update { it.copy(added = id) } }
                .onFailure { e -> change { it.copy(sending = false, error = e.toUiText()) } }
        }
    }
}
