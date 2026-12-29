package app.hussarr.ui.documents

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.LabelKind
import app.hussarr.net.PaperDocument
import app.hussarr.net.PaperFile
import app.hussarr.net.PaperFilter
import app.hussarr.net.PaperLabel
import app.hussarr.net.PaperlessClient
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The document that is being read. [file] is null while it loads. */
data class OpenDocument(val document: PaperDocument, val file: PaperFile? = null, val error: UiText? = null)

data class DocumentsUiState(
    val servers: List<ServerConfig> = emptyList(),
    val server: ServerConfig? = null,
    val filter: PaperFilter = PaperFilter(),
    val loading: Boolean = false,
    /** Null until the first successful load. */
    val documents: List<PaperDocument>? = null,
    val total: Int = 0,
    val next: Int? = null,
    val loadingMore: Boolean = false,
    val labels: Map<LabelKind, List<PaperLabel>> = emptyMap(),
    val opened: OpenDocument? = null,
    val error: UiText? = null,
) {
    fun label(kind: LabelKind, id: Long?): PaperLabel? = if (id == null) null else labels[kind]?.firstOrNull { it.id == id }
}

class DocumentsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val selection = ServerSelection(app, ServerType.PAPERLESS)
    private var listJob: Job? = null
    private var moreJob: Job? = null
    private var labelJob: Job? = null
    private var fileJob: Job? = null

    private val _state = MutableStateFlow(DocumentsUiState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.servers.collect { all ->
                val servers = all.filter { it.serverType == ServerType.PAPERLESS }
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
        listOf(listJob, moreJob, labelJob, fileJob).forEach { it?.cancel() }
        _state.update { DocumentsUiState(servers = it.servers, server = server) }
        refresh()
    }

    fun refresh() {
        load()
        val server = _state.value.server ?: return
        labelJob?.cancel()
        labelJob = viewModelScope.launch {
            LabelKind.entries.forEach { kind ->
                launch {
                    // Without them the list has fewer details, which is no reason for a message.
                    apiCall { PaperlessClient(server).labels(kind) }.onSuccess { list ->
                        _state.update { it.copy(labels = it.labels + (kind to list)) }
                    }
                }
            }
        }
    }

    fun search(filter: PaperFilter) {
        val before = _state.value.filter
        if (filter == before) return
        _state.update { it.copy(filter = filter) }
        // While someone types, only the last text is looked for.
        load(if (filter.text != before.text) TYPING_MILLIS else 0)
    }

    private fun load(wait: Long = 0) {
        listJob?.cancel()
        moreJob?.cancel()
        val server = _state.value.server ?: return
        val filter = _state.value.filter
        _state.update { it.copy(loading = true, loadingMore = false) }
        listJob = viewModelScope.launch {
            delay(wait)
            apiCall { PaperlessClient(server).search(filter) }
                .onSuccess { p -> _state.update { it.copy(loading = false, documents = p.documents, total = p.total, next = p.next, error = null) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.toUiText()) } }
        }
    }

    fun more() {
        val s = _state.value
        val next = s.next ?: return
        val server = s.server ?: return
        if (s.loading || s.loadingMore) return
        _state.update { it.copy(loadingMore = true) }
        moreJob = viewModelScope.launch {
            apiCall { PaperlessClient(server).search(s.filter, next) }
                .onSuccess { p ->
                    _state.update {
                        // A document that arrived meanwhile moves the others on to the next page.
                        it.copy(documents = (it.documents.orEmpty() + p.documents).distinctBy { d -> d.id }, next = p.next, loadingMore = false)
                    }
                }
                // Pulling down starts again; until then the list ends here.
                .onFailure { e -> _state.update { it.copy(loadingMore = false, next = null, error = e.toUiText()) } }
        }
    }

    fun open(document: PaperDocument) {
        val server = _state.value.server ?: return
        fileJob?.cancel()
        _state.update { it.copy(opened = OpenDocument(document)) }
        fileJob = viewModelScope.launch {
            val result = apiCall { PaperlessClient(server).file(document.id) }
            _state.update { it.copy(opened = OpenDocument(document, result.getOrNull(), result.exceptionOrNull()?.toUiText())) }
        }
    }

    fun close() {
        fileJob?.cancel()
        _state.update { it.copy(opened = null) }
    }

    private companion object {
        const val TYPING_MILLIS = 400L
    }
}
