package app.hussarr.ui.downloads

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.DownloadClient
import app.hussarr.net.DownloadJob
import app.hussarr.net.QueueEntry
import app.hussarr.net.QueueState
import app.hussarr.net.SpeedLimits
import app.hussarr.net.Speeds
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.pickedFile
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DownloadsFilter { ALL, DOWNLOADING, FINISHED, STOPPED }

data class QueueItem(val server: ServerConfig, val entry: QueueEntry)

data class DownloadsUiState(
    /** Download clients; null until the database has answered. */
    val servers: List<ServerConfig>? = null,
    val server: ServerConfig? = null,
    /** Null until the first successful load. */
    val jobs: List<DownloadJob>? = null,
    val speeds: Speeds? = null,
    val filter: DownloadsFilter = DownloadsFilter.ALL,
    val error: UiText? = null,
    /** Sonarr and Radarr servers, whose queues are shown together. */
    val managers: List<ServerConfig> = emptyList(),
    val queue: List<QueueItem>? = null,
    val queueError: UiText? = null,
    val message: UiText? = null,
    /** Of the chosen client; empty until they are asked for. */
    val categories: List<String> = emptyList(),
    val limits: SpeedLimits? = null,
    val adding: NewDownload? = null,
) {
    val shown: List<DownloadJob>
        get() = jobs.orEmpty().filter {
            when (filter) {
                DownloadsFilter.ALL -> true
                DownloadsFilter.DOWNLOADING -> !it.finished && !it.stopped
                DownloadsFilter.FINISHED -> it.finished
                DownloadsFilter.STOPPED -> it.stopped
            }
        }.sortedWith(compareBy({ it.finished }, { it.name.lowercase() }))
    val problems: Int get() = queue.orEmpty().count { it.entry.state == QueueState.PROBLEM }
}

class DownloadsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val selection = ServerSelection(app, "DOWNLOADS")

    private val _state = MutableStateFlow(DownloadsUiState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.servers.collect { all ->
                val servers = all.filter { it.serverType in DownloadClient.TYPES }
                val managers = all.filter { it.serverType == ServerType.SONARR || it.serverType == ServerType.RADARR }
                _state.update { it.copy(servers = servers, managers = managers) }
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
        _state.update { it.copy(server = server, jobs = null, speeds = null, error = null, categories = emptyList(), limits = null) }
        if (server == null) return
        viewModelScope.launch {
            // Both are extras: without them their buttons are missing.
            val client = DownloadClient.of(server)
            launch { apiCall { client.categories() }.onSuccess { list -> _state.update { if (it.server == server) it.copy(categories = list) else it } } }
            launch { apiCall { client.limits() }.onSuccess { l -> _state.update { if (it.server == server) it.copy(limits = l) else it } } }
        }
    }

    fun setLimits(limits: SpeedLimits) {
        act(R.string.limit_changed) { setLimits(limits) }
        _state.update { it.copy(limits = limits) }
    }

    fun setCategory(job: DownloadJob, category: String) = act(R.string.category_changed) { setCategory(job.id, category) }

    /** The content of a shared file, until it is sent. */
    private var content: ByteArray? = null

    fun startAdding(link: String = "") {
        content = null
        _state.update { it.copy(adding = NewDownload(link)) }
    }

    fun startAdding(file: Uri) {
        viewModelScope.launch {
            apiCall {
                val picked = pickedFile(getApplication(), file)
                if (picked.size > MAX_FILE) throw ApiException.Rejected()
                picked.name to picked.open().use { it.readBytes() }
            }.onSuccess { (name, bytes) ->
                content = bytes
                _state.update { it.copy(adding = NewDownload(file = name)) }
            }.onFailure { _state.update { it.copy(message = UiText(R.string.file_unreadable)) } }
        }
    }

    fun cancelAdding() {
        content = null
        _state.update { it.copy(adding = null) }
    }

    fun add(new: NewDownload) {
        val file = content
        cancelAdding()
        act(R.string.download_added) { if (file != null) addFile(new.file.orEmpty(), file, new.category) else add(new.link, new.category) }
    }

    /** Runs only while the screen collects it; restarts when the servers change. */
    suspend fun poll() {
        state.map { it.server to it.managers }.distinctUntilChanged().collectLatest { (server, managers) ->
            coroutineScope {
                if (server != null) launch { every(3_000) { load(server) } }
                if (managers.isNotEmpty()) launch { every(6_000) { loadQueue(managers) } }
            }
        }
    }

    private suspend fun every(millis: Long, work: suspend () -> Unit) {
        while (true) {
            work()
            delay(millis)
        }
    }

    fun refresh() {
        val s = _state.value
        viewModelScope.launch { s.server?.let { load(it) } }
        viewModelScope.launch { loadQueue(s.managers) }
    }

    private suspend fun load(server: ServerConfig) {
        val result = apiCall { DownloadClient.of(server).downloads() }
        _state.update { s ->
            if (s.server != server) return@update s
            result.fold(
                { s.copy(jobs = it.jobs, speeds = it.speeds, error = null) },
                { s.copy(error = it.toUiText()) },
            )
        }
    }

    private suspend fun loadQueue(managers: List<ServerConfig>) = coroutineScope {
        if (managers.isEmpty()) return@coroutineScope
        val results = managers.map { m -> async { apiCall { ArrClient(m).queue() }.map { list -> list.map { QueueItem(m, it) } } } }.awaitAll()
        val items = results.flatMap { it.getOrDefault(emptyList()) }
            .sortedWith(compareBy({ it.entry.state != QueueState.PROBLEM }, { it.entry.title.lowercase() }))
        _state.update { s ->
            if (s.managers != managers) return@update s
            s.copy(
                // Nothing answered: leave the last known queue on screen.
                queue = if (results.all { it.isFailure }) s.queue else items,
                queueError = results.firstNotNullOfOrNull { it.exceptionOrNull() }?.toUiText(),
            )
        }
    }

    fun setFilter(filter: DownloadsFilter) = _state.update { it.copy(filter = filter) }

    fun stop(job: DownloadJob) = act(R.string.job_stopped) { stop(job.id) }
    fun start(job: DownloadJob) = act(R.string.job_started) { start(job.id) }
    fun delete(job: DownloadJob, files: Boolean) = act(R.string.job_deleted) { delete(job.id, files) }

    private fun act(done: Int, call: DownloadClient.() -> Unit) {
        val server = _state.value.server ?: return
        viewModelScope.launch {
            val result = apiCall { DownloadClient.of(server).call() }
            _state.update { it.copy(message = result.fold({ UiText(done) }, Throwable::toUiText)) }
            // The clients apply a change a moment after they answer.
            delay(300)
            load(server)
        }
    }

    fun removeFromQueue(item: QueueItem, blocklist: Boolean) {
        viewModelScope.launch {
            val result = apiCall { ArrClient(item.server).removeFromQueue(item.entry.id, blocklist) }
            _state.update { it.copy(message = result.fold({ UiText(R.string.queue_removed) }, Throwable::toUiText)) }
            loadQueue(_state.value.managers)
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private companion object {
        /** Torrent and NZB files are small; anything larger is something else. */
        const val MAX_FILE = 20L * 1024 * 1024
    }
}
