package app.hussarr.ui.common

import android.app.Application
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.apiCall
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A page about one server at a time, whose content [value] is loaded as a whole. */
data class PageState<T : Any>(
    val servers: List<ServerConfig> = emptyList(),
    val server: ServerConfig? = null,
    val loading: Boolean = false,
    /** Null until the first successful load; it stays while a later one fails. */
    val value: T? = null,
    val error: UiText? = null,
    val message: UiText? = null,
    /** What an action is running for. */
    val busy: Set<String> = emptySet(),
)

abstract class ServerPageViewModel<T : Any>(app: Application, types: Set<ServerType>) : AndroidViewModel(app) {
    private val selection = ServerSelection(app, types.first())
    private var job: Job? = null
    private val _state = MutableStateFlow(PageState<T>())
    val state = _state.asStateFlow()

    /** Runs on a background thread. */
    protected abstract fun load(server: ServerConfig): T

    init {
        viewModelScope.launch {
            ServerRepository.from(app).servers.collect { all ->
                val servers = all.filter { it.serverType in types }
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

    protected open fun show(server: ServerConfig?) {
        _state.update { PageState(servers = it.servers, server = server) }
        refresh()
    }

    fun refresh() {
        val server = _state.value.server ?: return
        job?.cancel()
        _state.update { it.copy(loading = true) }
        job = viewModelScope.launch { reload(server) }
    }

    private suspend fun reload(server: ServerConfig) {
        val result = apiCall { load(server) }
        _state.update { s ->
            if (s.server != server) return@update s
            result.fold({ s.copy(loading = false, value = it, error = null) }, { s.copy(loading = false, error = it.toUiText()) })
        }
    }

    /** Loads again and again while the page is on screen. */
    suspend fun poll(seconds: Long) {
        state.map { it.server }.distinctUntilChanged().collectLatest { server ->
            if (server == null) return@collectLatest
            while (true) {
                delay(seconds * 1000)
                if (_state.value.busy.isEmpty()) reload(server)
            }
        }
    }

    /** Does something on the server, and loads the page again once the server had a moment for it. */
    protected fun act(key: String, done: UiText? = null, settle: Long = 700, call: (ServerConfig) -> Unit) {
        val server = _state.value.server ?: return
        _state.update { it.copy(busy = it.busy + key) }
        viewModelScope.launch {
            val result = apiCall { call(server) }
            _state.update { it.copy(message = result.fold({ done }, Throwable::toUiText) ?: it.message) }
            if (result.isSuccess) {
                delay(settle)
                reload(server)
            }
            _state.update { it.copy(busy = it.busy - key) }
        }
    }

    protected fun change(edit: (T) -> T) = _state.update { s -> if (s.value == null) s else s.copy(value = edit(s.value)) }

    protected fun tell(message: UiText) = _state.update { it.copy(message = message) }

    fun messageShown() = _state.update { it.copy(message = null) }
}

data class PageActions(
    val onMenu: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun PollWhileShown(vm: ServerPageViewModel<*>, seconds: Long) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.poll(seconds) } }
}

/** The frame of such a page: the server to choose, and what to show before there is anything. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T : Any> ServerPage(
    title: String,
    state: PageState<T>,
    actions: PageActions,
    buttons: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (T) -> Unit,
) {
    AppScaffold(
        title,
        actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        subtitle = { ServerPicker(state.servers, state.server, actions.onSelectServer) },
        actions = buttons,
        floatingActionButton = floatingActionButton,
    ) { padding ->
        when {
            state.value == null && state.error != null -> EmptyState(
                R.drawable.ic_error, stringResource(R.string.load_failed), Modifier.padding(padding), state.error.text(), stringResource(R.string.retry), actions.onRefresh,
            )
            state.value == null -> Loading(stringResource(R.string.loading), Modifier.padding(padding))
            else -> PullToRefreshBox(state.loading, actions.onRefresh, Modifier.padding(padding).fillMaxSize()) { content(state.value) }
        }
    }
}
