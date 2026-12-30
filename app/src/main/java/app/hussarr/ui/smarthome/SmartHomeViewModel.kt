package app.hussarr.ui.smarthome

import android.app.Application
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.CardIcon
import app.hussarr.data.CardKind
import app.hussarr.data.CardPage
import app.hussarr.data.CardPages
import app.hussarr.data.CardSize
import app.hussarr.data.CardColor
import app.hussarr.data.CardStore
import app.hussarr.data.FavoriteStore
import app.hussarr.data.HomeCard
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.HaControl
import app.hussarr.net.HaEntity
import app.hussarr.net.HaPoint
import app.hussarr.net.HaSocket
import app.hussarr.net.HomeAssistantClient
import app.hussarr.net.apiCall
import app.hussarr.ui.common.ServerPageViewModel
import app.hussarr.ui.common.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** What is open on top of the page. */
data class SmartHomeView(
    val draft: CardDraft? = null,
    /** The entity whose past is shown. */
    val details: String? = null,
    val charts: Map<Pair<String, Int>, List<HaPoint>> = emptyMap(),
)

class SmartHomeViewModel(app: Application) : ServerPageViewModel<List<HaEntity>>(app, setOf(ServerType.HOME_ASSISTANT)) {
    private val store = FavoriteStore.get(app)
    private val cardStore = CardStore.get(app)
    val favorites = store.all
    val cards = cardStore.all
    private val _view = MutableStateFlow(SmartHomeView())
    val view = _view.asStateFlow()
    private val chartTimes = ConcurrentHashMap<Pair<String, Int>, Long>()

    fun favoritesOf(server: ServerConfig?): List<String> = server?.let(store::of).orEmpty()

    override fun load(server: ServerConfig) = HomeAssistantClient(server).entities()

    override fun show(server: ServerConfig?) {
        // Also called while the class above is being built.
        @Suppress("UNNECESSARY_SAFE_CALL")
        _view?.value = SmartHomeView()
        @Suppress("UNNECESSARY_SAFE_CALL")
        chartTimes?.clear()
        super.show(server)
    }

    /** Takes over changes as they happen, for as long as the page is on screen. */
    suspend fun live() {
        state.map { it.server }.distinctUntilChanged().collectLatest { server ->
            if (server == null || server.isDemo) return@collectLatest
            var pause = 5_000L
            while (true) {
                try {
                    follow(server) { pause = 5_000L }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The page still loads every now and then without it.
                }
                delay(pause)
                pause = (pause * 2).coerceAtMost(60_000)
            }
        }
    }

    private suspend fun follow(server: ServerConfig, onNews: () -> Unit) = coroutineScope {
        val news = ConcurrentHashMap<String, HaEntity>()
        val writer = launch {
            // A busy home has many changes a second; the screen needs fewer.
            while (true) {
                delay(250)
                if (news.isEmpty() || state.value.server != server) continue
                val batch = news.keys.mapNotNull { id -> news.remove(id) }.associateBy { it.id }
                change { list -> list.map { old -> batch[old.id]?.let(old::withStateOf) ?: old } }
            }
        }
        try {
            HaSocket(server).changes().collect {
                onNews()
                news[it.id] = it
            }
        } finally {
            writer.cancel()
        }
    }

    private fun on(e: HaEntity, done: UiText? = null, call: HomeAssistantClient.() -> Unit) = act(e.id, done) { HomeAssistantClient(it).call() }

    private fun show(id: String, edit: (HaEntity) -> HaEntity) = change { list -> list.map { if (it.id == id) edit(it) else it } }

    fun set(e: HaEntity, on: Boolean) {
        // Shown at once; the answer of the server corrects it if need be.
        if (e.control == HaControl.SWITCH) show(e.id) { it.copy(state = if (on) "on" else "off") }
        on(e) { setOn(e, on) }
    }

    fun stop(e: HaEntity) = on(e) { stop(e) }
    fun press(e: HaEntity) = on(e, UiText(R.string.started_entity, e.name)) { press(e) }

    fun setBrightness(e: HaEntity, percent: Int) {
        show(e.id) { it.copy(brightness = percent) }
        on(e) { setBrightness(e, percent) }
    }

    fun setTarget(e: HaEntity, degrees: Double) {
        show(e.id) { it.copy(target = degrees) }
        on(e) { setTarget(e, degrees) }
    }

    fun toggleFavorite(e: HaEntity) {
        state.value.server?.let { store.toggle(it, e.id) }
    }

    fun showDetails(e: HaEntity?) = _view.update { it.copy(details = e?.id) }

    /** What is not there yet or has become old. */
    fun loadCharts(wanted: Set<Pair<String, Int>>) {
        val server = state.value.server ?: return
        val now = System.currentTimeMillis()
        wanted.filter { now - (chartTimes[it] ?: 0) > CHART_MILLIS }.forEach { key ->
            chartTimes[key] = now
            viewModelScope.launch {
                val points = apiCall { HomeAssistantClient(server).history(key.first, key.second) }
                if (state.value.server != server) return@launch
                // Without the history integration there is none.
                if (points.isFailure) chartTimes.remove(key)
                _view.update { v -> v.copy(charts = v.charts + (key to (points.getOrNull() ?: v.charts[key].orEmpty()))) }
            }
        }
    }

    // --- cards

    fun setPages(pages: CardPages) {
        state.value.server?.let { cardStore.set(it.id, pages) }
    }

    fun setDraft(draft: CardDraft?) = _view.update { it.copy(draft = draft) }

    fun saveDraft() {
        val server = state.value.server ?: return
        val draft = _view.value.draft ?: return
        cardStore.set(server.id, cardStore.of(server.id).put(draft.page, draft.card))
        setDraft(null)
    }

    fun startWithRooms(page: String, lights: String) = setPages(suggest(state.value.value.orEmpty(), page, lights))

    private companion object {
        const val CHART_MILLIS = 5 * 60_000L
    }
}

/** A first page: all lights together, thermostats, the first temperature as a chart, and every room. */
internal fun suggest(entities: List<HaEntity>, page: String, lights: String): CardPages {
    val main = entities.filter { !it.minor && it.available }
    val lamps = main.filter { it.domain == "light" }
    val cards = buildList {
        if (lamps.size > 1) add(HomeCard(kind = CardKind.GROUP, entities = lamps.map { it.id }, title = lights, icon = CardIcon.LIGHT, color = CardColor.YELLOW))
        main.filter { it.control == HaControl.CLIMATE }.take(3).forEach { add(HomeCard(kind = CardKind.CLIMATE, entities = listOf(it.id))) }
        main.filter { it.area.isNotBlank() }.groupBy { it.area }.values.firstNotNullOfOrNull(::bestThermometer)?.let { add(HomeCard(kind = CardKind.CHART, entities = listOf(it.id), size = CardSize.WIDE, color = CardColor.BLUE)) }
        main.map { it.area }.filter { it.isNotBlank() }.distinct().sortedBy { it.lowercase() }.forEach { add(HomeCard(kind = CardKind.ROOM, room = it)) }
    }
    return CardPages(listOf(CardPage(page, cards)))
}
