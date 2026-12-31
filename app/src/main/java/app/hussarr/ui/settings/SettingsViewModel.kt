package app.hussarr.ui.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.background.WatchWorker
import app.hussarr.data.AppSettings
import app.hussarr.data.Backup
import app.hussarr.data.Bookmark
import app.hussarr.data.CardStore
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.data.SettingsStore
import app.hussarr.net.ApiException
import app.hussarr.net.Http
import app.hussarr.net.ServerCertificate
import app.hussarr.net.ServiceInfo
import app.hussarr.net.probe
import app.hussarr.ui.common.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Outcome of testing one of a server's addresses. */
data class AddressTest(
    val alternative: Boolean,
    val result: Result<ServiceInfo>,
    /** Set when the only problem is a certificate that the user can approve. */
    val certificate: ServerCertificate? = null,
)

sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Done(val tests: List<AddressTest>) : TestState
}

data class ServerForm(val draft: ServerConfig, val test: TestState = TestState.Idle) {
    val isNew: Boolean get() = draft.id == 0L
    val urlValid: Boolean get() = isValid(draft.baseUrl)
    val altUrlValid: Boolean get() = draft.altUrl.isBlank() || isValid(draft.altUrl)
    /** Empty rows are dropped when saving; half of one would be a surprise later. */
    val headersValid: Boolean get() = draft.headerRows.all { (name, value) -> (name.isBlank() && value.isBlank()) || ServerConfig.isHeader(name.trim(), value.trim()) }
    val valid: Boolean get() = urlValid && altUrlValid && headersValid

    private fun isValid(url: String) = Http.parseUrl(normalizeUrl(url, draft.serverType)) != null
}

data class SettingsUiState(
    /** Null until the database has answered. */
    val servers: List<ServerConfig>? = null,
    val form: ServerForm? = null,
    /** A backup is being written or read. */
    val busy: Boolean = false,
    val message: UiText? = null,
)

/** "192.168.1.5:8989" is what people type; the clients need a scheme. */
fun normalizeUrl(input: String, type: ServerType? = null): String {
    val url = input.trim().trimEnd('/')
    return if (url.isEmpty() || "://" in url) url else if (type == ServerType.PROXMOX) "https://$url" else "http://$url"
}

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val store = SettingsStore.get(app)
    private var testJob: Job? = null

    private val _state = MutableStateFlow(SettingsUiState())
    val state = _state.asStateFlow()
    val settings = store.settings

    init {
        viewModelScope.launch { repo.servers.collect { list -> _state.update { it.copy(servers = list) } } }
    }

    fun changeSettings(change: (AppSettings) -> AppSettings) {
        store.update(change)
        WatchWorker.sync(getApplication())
    }

    fun add() = openForm(ServerConfig(type = ServerType.SONARR.name, name = "", baseUrl = ""))
    fun edit(server: ServerConfig) = openForm(server)

    private fun openForm(server: ServerConfig) = _state.update { it.copy(form = ServerForm(server)) }

    fun closeForm() {
        testJob?.cancel()
        _state.update { it.copy(form = null) }
    }

    fun change(draft: ServerConfig) {
        testJob?.cancel()
        _state.update { s ->
            val previous = s.form?.draft ?: return@update s
            // An approved certificate belongs to one address only.
            val kept = draft.copy(
                certFingerprint = if (draft.baseUrl == previous.baseUrl) draft.certFingerprint else "",
                altCertFingerprint = if (draft.altUrl == previous.altUrl) draft.altCertFingerprint else "",
            )
            s.copy(form = ServerForm(kept))
        }
    }

    fun test() {
        val draft = _state.value.form?.draft?.ready() ?: return
        testJob?.cancel()
        testJob = viewModelScope.launch {
            setTest(TestState.Running)
            val tests = draft.addresses.mapIndexed { i, address ->
                // One address at a time: otherwise a working one would hide a wrong one.
                val single = draft.copy(baseUrl = address.url, certFingerprint = address.certFingerprint, altUrl = "")
                async { testOne(single, alternative = i > 0) }
            }.awaitAll()
            setTest(TestState.Done(tests))
        }
    }

    private suspend fun testOne(server: ServerConfig, alternative: Boolean): AddressTest {
        val result = probe(server)
        val certificate = if (result.exceptionOrNull() is ApiException.UntrustedCertificate) {
            withContext(Dispatchers.IO) { Http.fetchCertificate(server.baseUrl) }
        } else {
            null
        }
        return AddressTest(alternative, result, certificate)
    }

    fun trust(test: AddressTest) {
        val fingerprint = test.certificate?.fingerprint ?: return
        _state.update { s ->
            s.copy(
                form = s.form?.let {
                    it.copy(
                        draft = if (test.alternative) it.draft.copy(altCertFingerprint = fingerprint) else it.draft.copy(certFingerprint = fingerprint),
                    )
                },
            )
        }
        test()
    }

    private fun setTest(test: TestState) = _state.update { it.copy(form = it.form?.copy(test = test)) }

    fun save() {
        val form = _state.value.form?.takeIf { it.valid } ?: return
        closeForm()
        viewModelScope.launch {
            repo.save(form.draft.ready())
            _state.update { it.copy(message = UiText(R.string.server_saved)) }
        }
    }

    fun delete(server: ServerConfig) {
        closeForm()
        viewModelScope.launch {
            repo.delete(server)
            _state.update { it.copy(message = UiText(R.string.server_deleted)) }
        }
    }

    /** A few phones have no app to choose files with. */
    fun noPicker() = _state.update { it.copy(message = UiText(R.string.no_file_picker)) }

    fun export(target: Uri, password: String) = file(R.string.backup_failed) {
        val servers = repo.servers.first().filter { !it.isDemo }
        val text = Backup.write(servers, password, CardStore.get(getApplication()).all.value, store.settings.value.bookmarks)
        // "wt" truncates, in case an existing longer file was chosen.
        getApplication<Application>().contentResolver.openOutputStream(target, "wt")!!.use { it.write(text.toByteArray()) }
        UiText(R.string.backup_saved)
    }

    fun import(source: Uri, password: String) = file(R.string.backup_unreadable) {
        val text = getApplication<Application>().contentResolver.openInputStream(source)!!.use { it.readBytes().decodeToString() }
        val existing = repo.servers.first().map { it.type to it.baseUrl }.toSet()
        val entries = Backup.read(text, password)
        val new = entries.filter { (it.server.type to it.server.baseUrl) !in existing }
        val bookmarks = entries.flatMap { it.bookmarks }
        if (bookmarks.isNotEmpty()) store.update { it.copy(bookmarks = (it.bookmarks + bookmarks).distinctBy(Bookmark::url)) }
        new.forEach { entry ->
            val id = repo.save(entry.server)
            entry.cards?.let { CardStore.get(getApplication()).set(id, it) }
        }
        if (new.isEmpty() && bookmarks.isEmpty()) UiText(R.string.backup_nothing_new) else UiText(R.string.backup_restored, new.size)
    }

    private fun file(failure: Int, work: suspend () -> UiText) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val message = withContext(Dispatchers.IO) {
                try {
                    work()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Backup.WrongPassword) {
                    UiText(R.string.backup_wrong_password)
                } catch (_: Exception) {
                    UiText(failure)
                }
            }
            _state.update { it.copy(busy = false, message = message) }
        }
    }

    fun permissionDenied() = _state.update { it.copy(message = UiText(R.string.notify_denied)) }

    fun messageShown() = _state.update { it.copy(message = null) }

    /** These document their address with /api, which the clients add by themselves. */
    private fun ServerConfig.address(url: String) =
        normalizeUrl(url, serverType).let { if (serverType in setOf(ServerType.IMMICH, ServerType.PAPERLESS)) it.removeSuffix("/api") else it }

    /** Drops the credentials that the chosen type does not use. */
    private fun ServerConfig.ready() = copy(
        name = name.trim(),
        baseUrl = address(baseUrl),
        altUrl = address(altUrl),
        apiKey = if (serverType.needsApiKey) apiKey.trim() else "",
        username = if (serverType.needsApiKey) "" else username.trim(),
        password = if (serverType.needsApiKey) "" else password,
    ).withHeaders(extraHeaders.toList())
}
