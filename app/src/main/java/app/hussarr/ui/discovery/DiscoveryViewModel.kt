package app.hussarr.ui.discovery

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.demo.DemoServer
import app.hussarr.net.ContainerPlace
import app.hussarr.net.FoundService
import app.hussarr.net.Http
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.SearchReport
import app.hussarr.net.ServiceFinder
import app.hussarr.net.UnraidClient
import app.hussarr.net.apiCall
import app.hussarr.ui.settings.AddressTest
import app.hussarr.ui.settings.TestState
import app.hussarr.ui.settings.testOne
import javax.net.SocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoveryUiState(
    /** Invented services are found anywhere. */
    val demo: Boolean = false,
    /** Typed by the user, for servers that are not in the same network as the phone. */
    val address: String = "",
    val addressWrong: Boolean = false,
    /** From 0 to 1 while searching. */
    val progress: Float? = null,
    /** At least one search has ended or was stopped. */
    val searched: Boolean = false,
    val found: List<FoundService> = emptyList(),
    val known: Set<FoundService> = emptySet(),
    /** What the user does not want; everything else gets set up. */
    val skipped: Set<FoundService> = emptySet(),
    /** Of a kind that the app already has at another address. */
    val doubles: Set<FoundService> = emptySet(),
    val report: SearchReport? = null,
    /** How many containers Unraid told about; -1 when it did not answer, null when there is none to ask. */
    val containers: Int? = null,
    val setup: Setup? = null,
) {
    val new: List<FoundService> get() = found.filter { it !in known }
    val chosen: List<FoundService> get() = found.filter { it !in known && it !in skipped }
}

/** One service after the other. */
data class Setup(
    val queue: List<FoundService>,
    val position: Int,
    val draft: ServerConfig,
    val test: TestState = TestState.Idle,
    val saved: List<ServerConfig> = emptyList(),
) {
    val finished: Boolean get() = position >= queue.size
}

/** A host alone, or with port and scheme; null when it is no address at all. */
internal fun hostOf(text: String): Pair<String, String?>? {
    val typed = text.trim().trimEnd('/')
    if (typed.isEmpty()) return null
    val url = Http.parseUrl(if ("://" in typed) typed else "http://$typed") ?: return null
    val exact = "://" in typed || Regex(":\\d+").containsMatchIn(typed)
    return url.host to if (exact) url.toString().trimEnd('/') else null
}

class DiscoveryViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private val _state = MutableStateFlow(DiscoveryUiState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch { repo.servers.collect { list -> _state.update { it.copy(demo = list.any(ServerConfig::isDemo)) } } }
    }

    fun type(address: String) = _state.update { it.copy(address = address, addressWrong = false) }

    fun search() {
        val typed = _state.value.address
        val target = hostOf(typed)
        if (typed.isNotBlank() && target == null) return _state.update { it.copy(addressWrong = true) }
        job?.cancel()
        _state.update { it.copy(progress = 0f, found = emptyList(), known = emptySet(), skipped = emptySet(), report = null, containers = null) }
        job = viewModelScope.launch {
            val servers = repo.servers.first()
            if (servers.any { it.isDemo }) {
                demo(servers)
            } else {
                val phone = PhoneNetwork.state.value
                // Android's own choice first: beside a VPN, Wi-Fi may be closed to other apps, or the only way home.
                val finder = ServiceFinder(listOf<SocketFactory?>(null) + listOfNotNull(phone.wifi?.takeIf { !it.default }?.sockets))
                coroutineScope {
                    servers.filter { it.serverType == ServerType.UNRAID }.forEach { s -> launch(Dispatchers.IO) { containers(s, finder, servers) } }
                    target?.second?.let { exact -> launch(Dispatchers.IO) { finder.identify(exact)?.let { add(it, servers) } } }
                    val around = phone.home?.let { (own, prefix) -> ServiceFinder.neighbours(own, prefix) }.orEmpty()
                    val sure = if (target != null) listOf(target.first) else servers.mapNotNull { Http.parseUrl(it.baseUrl)?.host }.filter(PhoneNetwork::isHomeAddress).distinct()
                    finder.search(sure, if (target != null) emptyList() else around, { p -> _state.update { it.copy(progress = p) } }) { add(it, servers) }
                }
                _state.update { it.copy(report = finder.report) }
            }
            _state.update { it.copy(progress = null, searched = true) }
        }
    }

    /** Unraid knows where its containers are, also on unusual ports. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun containers(server: ServerConfig, finder: ServiceFinder, servers: List<ServerConfig>) = coroutineScope {
        var places: List<ContainerPlace>? = null
        repeat(3) { if (places == null) places = apiCall { UnraidClient(server).containerAddresses() }.getOrNull() }
        _state.update { it.copy(containers = places?.size ?: -1) }
        val pool = Dispatchers.IO.limitedParallelism(8)
        places.orEmpty().forEach { place ->
            launch(pool) {
                val type = ServiceFinder.typeOfImage(place.image)
                val found = place.addresses.take(8).firstNotNullOfOrNull { finder.identify(it, quiet = type == null) }
                    // The image says enough; signing in will show whether the address is right.
                    ?: type?.let { FoundService(it, place.addresses.first().trimEnd('/')) }
                if (found != null) add(found, servers)
            }
        }
    }

    private suspend fun demo(servers: List<ServerConfig>) {
        val finds = DemoServer.finds()
        finds.forEachIndexed { i, f ->
            delay(90)
            add(f, servers)
            _state.update { it.copy(progress = (i + 1f) / finds.size) }
        }
    }

    private fun add(service: FoundService, servers: List<ServerConfig>) = _state.update { s ->
        val found = ServiceFinder.withoutTwins(s.found + service).sortedWith(compareBy({ ServiceFinder.isKnown(it, servers) }, { it.type.displayName.lowercase() }, { it.url }))
        val known = found.filter { ServiceFinder.isKnown(it, servers) }.toSet()
        // Most likely the same server over another address, so it is not set up unless asked for.
        val another = service !in s.found && service !in known && servers.any { it.serverType == service.type }
        s.copy(found = found, known = known, skipped = if (another) s.skipped + service else s.skipped, doubles = if (another) s.doubles + service else s.doubles)
    }

    fun stop() {
        job?.cancel()
        _state.update { it.copy(progress = null, searched = true) }
    }

    fun toggle(service: FoundService) = _state.update { it.copy(skipped = if (service in it.skipped) it.skipped - service else it.skipped + service) }

    fun start() {
        stop()
        _state.update { s -> s.chosen.takeIf { it.isNotEmpty() }?.let { s.copy(setup = Setup(it, 0, draft(it, 0, s.known.toList()))) } ?: s }
    }

    /** A second one of its kind gets a name that tells them apart. */
    private fun draft(queue: List<FoundService>, i: Int, known: List<FoundService>): ServerConfig {
        val f = queue[i]
        val twin = (queue.take(i) + known).any { it.type == f.type }
        return ServerConfig(type = f.type.name, name = if (twin) "${f.type.displayName} ${Http.parseUrl(f.url)?.port ?: ""}".trim() else "", baseUrl = f.url)
    }

    fun change(draft: ServerConfig) = setup { it.copy(draft = draft, test = TestState.Idle) }

    /** Saves only what works. */
    fun connect() {
        val draft = _state.value.setup?.draft ?: return
        job?.cancel()
        job = viewModelScope.launch {
            setup { it.copy(test = TestState.Running) }
            val test = testOne(draft, alternative = false)
            if (test.result.isFailure) return@launch setup { it.copy(test = TestState.Done(listOf(test))) }
            val clean = draft.copy(apiKey = draft.apiKey.trim(), username = draft.username.trim())
            repo.save(clean)
            next(clean)
        }
    }

    fun trust(test: AddressTest) {
        setup { it.copy(draft = it.draft.copy(certFingerprint = test.certificate?.fingerprint.orEmpty())) }
        connect()
    }

    fun skip() {
        job?.cancel()
        next(null)
    }

    private fun next(saved: ServerConfig?) = _state.update { s ->
        val setup = s.setup ?: return@update s
        val i = setup.position + 1
        s.copy(
            setup = setup.copy(
                position = i,
                draft = if (i < setup.queue.size) draft(setup.queue, i, s.known.toList()) else setup.draft,
                test = TestState.Idle,
                saved = setup.saved + listOfNotNull(saved),
            ),
        )
    }

    /** Back to the list, or for another search. */
    fun leaveSetup() {
        job?.cancel()
        _state.update { s ->
            val new = s.setup?.saved.orEmpty()
            s.copy(setup = null, known = s.known + s.found.filter { ServiceFinder.isKnown(it, new) })
        }
    }

    fun again() {
        leaveSetup()
        search()
    }

    private fun setup(change: (Setup) -> Setup) = _state.update { s -> s.copy(setup = s.setup?.let(change)) }
}
