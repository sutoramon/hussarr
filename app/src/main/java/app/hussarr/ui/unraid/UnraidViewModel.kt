package app.hussarr.ui.unraid

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.ContainerAction
import app.hussarr.net.ParityAction
import app.hussarr.net.UnraidArray
import app.hussarr.net.UnraidClient
import app.hussarr.net.UnraidContainer
import app.hussarr.net.UnraidLoad
import app.hussarr.net.UnraidNotice
import app.hussarr.net.UnraidShare
import app.hussarr.net.UnraidSystem
import app.hussarr.net.UnraidUps
import app.hussarr.net.UnraidVm
import app.hussarr.net.VmAction
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerSelection
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class UnraidTab { OVERVIEW, STORAGE, DOCKER, VMS }

/** One part of the page. The last good value stays while an error is shown. */
data class Part<T : Any>(val value: T? = null, val error: UiText? = null)

data class ContainerLog(val container: UnraidContainer, val lines: List<String>? = null, val error: UiText? = null)

data class UnraidUiState(
    val servers: List<ServerConfig> = emptyList(),
    val server: ServerConfig? = null,
    val tab: UnraidTab = UnraidTab.OVERVIEW,
    val system: Part<UnraidSystem> = Part(),
    val load: Part<UnraidLoad> = Part(),
    /** Recent loads, oldest first, for the small charts. */
    val trend: List<UnraidLoad> = emptyList(),
    val array: Part<UnraidArray> = Part(),
    val shares: Part<List<UnraidShare>> = Part(),
    val containers: Part<List<UnraidContainer>> = Part(),
    val vms: Part<List<UnraidVm>> = Part(),
    val notices: Part<List<UnraidNotice>> = Part(),
    val ups: Part<List<UnraidUps>> = Part(),
    /** Ids of the containers and VMs an action is running for; also [ARRAY] and [ALL]. */
    val busy: Set<String> = emptySet(),
    val log: ContainerLog? = null,
    val message: UiText? = null,
) {
    companion object {
        const val ARRAY = "array"
        const val ALL = "all containers"
    }
}

class UnraidViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val selection = ServerSelection(app, ServerType.UNRAID)

    private val _state = MutableStateFlow(UnraidUiState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.servers.collect { all ->
                val servers = all.filter { it.serverType == ServerType.UNRAID }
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

    private fun show(server: ServerConfig?) =
        _state.update { UnraidUiState(servers = it.servers, server = server, tab = it.tab) }

    fun setTab(tab: UnraidTab) = _state.update { it.copy(tab = tab) }

    /** Runs only while the screen collects it, and asks only for what the open tab shows. */
    suspend fun poll() {
        state.map { it.server to it.tab }.distinctUntilChanged().collectLatest { (server, tab) ->
            if (server == null) return@collectLatest
            val client = UnraidClient(server)
            coroutineScope {
                when (tab) {
                    UnraidTab.OVERVIEW -> {
                        launch { load(server, { client.system() }) { s, p -> s.copy(system = p(s.system)) } }
                        launch { every(4) { loadMetrics(server, client) } }
                        launch { every(15) { loadArray(server) } }
                        launch { every(30) { load(server, { client.notices() }) { s, p -> s.copy(notices = p(s.notices)) } } }
                        launch { every(30) { load(server, { client.ups() }) { s, p -> s.copy(ups = p(s.ups)) } } }
                    }
                    UnraidTab.STORAGE -> {
                        launch { every(10) { loadArray(server) } }
                        launch { every(60) { load(server, { client.shares() }) { s, p -> s.copy(shares = p(s.shares)) } } }
                    }
                    UnraidTab.DOCKER -> launch { every(10) { loadContainers(server) } }
                    UnraidTab.VMS -> launch { every(10) { loadVms(server) } }
                }
            }
        }
    }

    private suspend fun every(seconds: Long, work: suspend () -> Unit) {
        while (true) {
            work()
            delay(seconds * 1000)
        }
    }

    private suspend fun <T : Any> load(
        server: ServerConfig,
        call: () -> T,
        store: (UnraidUiState, (Part<T>) -> Part<T>) -> UnraidUiState,
    ) {
        val result = apiCall(call)
        _state.update { s ->
            if (s.server != server) return@update s
            store(s) { old -> result.fold({ Part(it) }, { Part(old.value, it.toUiText()) }) }
        }
    }

    private suspend fun loadMetrics(server: ServerConfig, client: UnraidClient) {
        load(server, { client.load() }) { s, p ->
            val next = p(s.load)
            s.copy(load = next, trend = if (next.error == null) (s.trend + listOfNotNull(next.value)).takeLast(TREND) else s.trend)
        }
    }

    private suspend fun loadArray(server: ServerConfig) =
        load(server, { UnraidClient(server).array() }) { s, p -> s.copy(array = p(s.array)) }

    private suspend fun loadContainers(server: ServerConfig) =
        load(server, { UnraidClient(server).containers() }) { s, p -> s.copy(containers = p(s.containers)) }

    private suspend fun loadVms(server: ServerConfig) =
        load(server, { UnraidClient(server).vms() }) { s, p -> s.copy(vms = p(s.vms)) }

    fun run(action: ContainerAction, container: UnraidContainer) =
        act(container.id, UiText(action.done, container.name), { run(action, container.id) }) { loadContainers(it) }

    fun updateAll() = act(UnraidUiState.ALL, UiText(R.string.containers_updated), { updateAllContainers() }) { loadContainers(it) }

    fun run(action: VmAction, vm: UnraidVm) = act(vm.id, UiText(action.done, vm.name), { run(action, vm.id) }) { loadVms(it) }

    fun run(action: ParityAction) = act(UnraidUiState.ARRAY, UiText(action.done), { run(action) }) { loadArray(it) }

    fun setArrayStarted(started: Boolean) =
        act(UnraidUiState.ARRAY, UiText(if (started) R.string.array_started else R.string.array_stopped), { setArrayStarted(started) }) { loadArray(it) }

    fun archive(notice: UnraidNotice) = act(notice.id, null, { archive(notice) }) { reloadNotices(it) }

    fun archiveAll() = act("notices", null, { archiveAll() }) { reloadNotices(it) }

    private suspend fun reloadNotices(server: ServerConfig) =
        load(server, { UnraidClient(server).notices() }) { s, p -> s.copy(notices = p(s.notices)) }

    private fun act(key: String, done: UiText?, call: UnraidClient.() -> Unit, reload: suspend (ServerConfig) -> Unit) {
        val server = _state.value.server ?: return
        _state.update { it.copy(busy = it.busy + key) }
        viewModelScope.launch {
            val result = apiCall { UnraidClient(server).call() }
            _state.update { it.copy(message = result.fold({ done }, Throwable::toUiText) ?: it.message) }
            reload(server)
            _state.update { it.copy(busy = it.busy - key) }
        }
    }

    fun openLog(container: UnraidContainer) {
        _state.update { it.copy(log = ContainerLog(container)) }
        val server = _state.value.server ?: return
        viewModelScope.launch {
            val result = apiCall { UnraidClient(server).containerLog(container.id) }
            _state.update { s ->
                if (s.log?.container?.id != container.id) return@update s
                s.copy(log = ContainerLog(container, result.getOrNull(), result.exceptionOrNull()?.toUiText()))
            }
        }
    }

    fun closeLog() = _state.update { it.copy(log = null) }

    fun messageShown() = _state.update { it.copy(message = null) }

    private companion object {
        const val TREND = 45
    }
}

private val ContainerAction.done: Int
    get() = when (this) {
        ContainerAction.START -> R.string.done_started
        ContainerAction.STOP -> R.string.done_stopped
        ContainerAction.RESTART -> R.string.done_restarted
        ContainerAction.PAUSE -> R.string.done_paused
        ContainerAction.RESUME -> R.string.done_resumed
        ContainerAction.UPDATE -> R.string.done_updated
    }

private val VmAction.done: Int
    get() = when (this) {
        VmAction.START -> R.string.done_started
        VmAction.STOP, VmAction.FORCE_STOP -> R.string.done_stopped
        VmAction.REBOOT -> R.string.done_restarted
        VmAction.PAUSE -> R.string.done_paused
        VmAction.RESUME -> R.string.done_resumed
    }

private val ParityAction.done: Int
    get() = when (this) {
        ParityAction.CHECK, ParityAction.CORRECT -> R.string.parity_started
        ParityAction.PAUSE -> R.string.parity_paused
        ParityAction.RESUME -> R.string.parity_resumed
        ParityAction.CANCEL -> R.string.parity_cancelled
    }
