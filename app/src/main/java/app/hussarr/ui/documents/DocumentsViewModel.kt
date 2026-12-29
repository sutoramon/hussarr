package app.hussarr.ui.documents

import android.app.Application
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.LabelKind
import app.hussarr.net.PaperDocument
import app.hussarr.net.PaperFile
import app.hussarr.net.PaperFilter
import app.hussarr.net.PaperLabel
import app.hussarr.net.PaperTask
import app.hussarr.net.PaperUpload
import app.hussarr.net.PaperlessClient
import app.hussarr.net.apiCall
import app.hussarr.ui.common.PickedFile
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.pickedFile
import app.hussarr.ui.common.toUiText
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The document that is being read. [file] is null while it loads. */
data class OpenDocument(val document: PaperDocument, val file: PaperFile? = null, val error: UiText? = null)

/** A file that is about to be sent. */
data class UploadForm(
    val file: PickedFile,
    val title: String,
    val correspondent: Long? = null,
    val type: Long? = null,
    val tags: Set<Long> = emptySet(),
    val sending: Boolean = false,
    val error: UiText? = null,
)

/** [document] as it is on the server, and as it shall be. */
data class EditForm(val document: PaperDocument, val changed: PaperDocument = document, val sending: Boolean = false, val error: UiText? = null)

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
    /** False when the user on the server may only look. */
    val canUpload: Boolean = false,
    val canChange: Boolean = false,
    val upload: UploadForm? = null,
    val edit: EditForm? = null,
    val scan: Scan? = null,
    val message: UiText? = null,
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
            launch {
                // Unknown counts as allowed: the answer to an upload is clear enough.
                apiCall { PaperlessClient(server).rights() }.onSuccess { can ->
                    _state.update { it.copy(canUpload = can?.add ?: true, canChange = can?.change ?: true) }
                }
            }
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

    fun startEdit(document: PaperDocument) = _state.update { it.copy(edit = EditForm(document)) }

    fun changeEdit(form: EditForm) = _state.update { if (it.edit?.sending == false) it.copy(edit = form.copy(error = null)) else it }

    fun cancelEdit() = _state.update { it.copy(edit = null) }

    fun saveEdit() {
        val server = _state.value.server ?: return
        val form = _state.value.edit?.takeIf { !it.sending } ?: return
        _state.update { it.copy(edit = form.copy(sending = true, error = null)) }
        viewModelScope.launch {
            val result = apiCall { PaperlessClient(server).change(form.document, form.changed) }
            if (_state.value.server != server) return@launch
            result
                .onSuccess { new ->
                    _state.update { s ->
                        s.copy(
                            edit = null,
                            message = UiText(R.string.document_changed),
                            documents = s.documents?.map { if (it.id == new.id) new else it },
                            opened = s.opened?.let { if (it.document.id == new.id) it.copy(document = new) else it },
                        )
                    }
                    // It may belong somewhere else now, or nowhere in this search.
                    load()
                }
                .onFailure { e -> _state.update { it.copy(edit = form.copy(error = e.toUiText())) } }
        }
    }

    // --- scanning

    /** The camera app has put its picture down. */
    fun photoTaken() {
        val before = _state.value.scan ?: Scan()
        _state.update { it.copy(scan = before.copy(working = true)) }
        viewModelScope.launch {
            val picture = withContext(Dispatchers.IO) { runCatching { takeScan(getApplication()) }.getOrNull() }
            _state.update {
                if (picture == null) {
                    it.copy(scan = before.takeIf { s -> s.pages.isNotEmpty() }, message = UiText(R.string.file_unreadable))
                } else {
                    it.copy(scan = before.copy(picture = picture, corners = WHOLE_PAGE, working = false))
                }
            }
        }
    }

    fun changeScan(scan: Scan) = _state.update { if (it.scan?.working == false) it.copy(scan = scan) else it }

    fun turnScan() = finishing { scan ->
        val picture = scan.picture ?: return@finishing scan
        // The corners turn with the picture: what was at the top left is at the top right then.
        val turned = scan.corners.map { Offset(1 - it.y, it.x) }
        scan.copy(picture = turnScan(picture), corners = listOf(turned[3], turned[0], turned[1], turned[2]))
    }

    private fun Scan.accepted(): Scan =
        if (picture == null) this else copy(pages = pages + finishScan(picture, corners, whiten), picture = null)

    /** [then] opens the camera again. */
    fun nextScan(then: () -> Unit) = finishing(then) { it.accepted() }

    fun finishScan() = finishing({
        val pages = _state.value.scan?.pages.orEmpty()
        if (pages.isNotEmpty()) {
            val pdf = jpegPdf(pages)
            val name = "Scan ${LocalDate.now()}"
            val file = PickedFile("$name.pdf", "application/pdf", pdf.size.toLong(), null, "") { pdf.inputStream() }
            _state.update { it.copy(scan = null, upload = UploadForm(file, name)) }
        }
    }) { it.accepted() }

    fun cancelScan() = _state.update { it.copy(scan = null) }

    private fun finishing(then: () -> Unit = {}, work: (Scan) -> Scan) {
        val scan = _state.value.scan?.takeIf { !it.working } ?: return
        _state.update { it.copy(scan = scan.copy(working = true)) }
        viewModelScope.launch {
            val done = withContext(Dispatchers.Default) { runCatching { work(scan) } }
            // Left in the meantime.
            if (_state.value.scan == null) return@launch
            _state.update { it.copy(scan = done.getOrDefault(scan), message = if (done.isFailure) UiText(R.string.file_unreadable) else it.message) }
            if (done.isSuccess) then()
        }
    }

    fun pick(uri: Uri) {
        viewModelScope.launch {
            apiCall { pickedFile(getApplication(), uri) }
                .onSuccess { f -> _state.update { it.copy(upload = UploadForm(f, f.name.substringBeforeLast('.').take(128))) } }
                .onFailure { _state.update { it.copy(message = UiText(R.string.file_unreadable)) } }
        }
    }

    /** A few phones have no app to choose files with. */
    fun noPicker() = _state.update { it.copy(message = UiText(R.string.no_file_picker)) }

    fun noCamera() = _state.update { it.copy(message = UiText(R.string.no_camera)) }

    fun changeUpload(form: UploadForm) = _state.update { if (it.upload?.sending == false) it.copy(upload = form.copy(error = null)) else it }

    /** Closes the form. What is being sent already goes on, and its result is told in a message. */
    fun cancelUpload() = _state.update { it.copy(upload = null) }

    fun upload() {
        val server = _state.value.server ?: return
        val form = _state.value.upload?.takeIf { !it.sending } ?: return
        _state.update { it.copy(upload = form.copy(sending = true, error = null)) }
        viewModelScope.launch {
            val document = PaperUpload(form.file.name, form.file.mime, form.file.size, form.title, form.correspondent, form.type, form.tags, form.file.open)
            apiCall { PaperlessClient(server).upload(document) }
                .onSuccess { task ->
                    _state.update { it.copy(upload = it.upload?.takeIf { u -> u.file !== form.file }, message = UiText(R.string.upload_sent)) }
                    follow(server, task)
                }
                .onFailure { e ->
                    _state.update {
                        if (it.upload?.file === form.file) it.copy(upload = form.copy(error = e.toUiText())) else it.copy(message = e.toUiText())
                    }
                }
        }
    }

    /** Paperless reads the text first, which can take a while, and may still refuse the document. */
    private suspend fun follow(server: ServerConfig, task: String) {
        repeat(FOLLOW_TIMES) {
            delay(FOLLOW_MILLIS)
            // Bad reception for a moment is no reason to stop looking.
            val result = apiCall { PaperlessClient(server).task(task) }.getOrElse { PaperTask.Running }
            if (result == PaperTask.Running) return@repeat
            if (result is PaperTask.Failed) {
                _state.update { it.copy(message = UiText(R.string.upload_failed, result.reason)) }
            } else if (_state.value.server == server) {
                if (result == PaperTask.Done) _state.update { it.copy(message = UiText(R.string.upload_done)) }
                load()
            }
            return
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private companion object {
        const val FOLLOW_MILLIS = 3_000L
        const val FOLLOW_TIMES = 100
        const val TYPING_MILLIS = 400L
    }
}
