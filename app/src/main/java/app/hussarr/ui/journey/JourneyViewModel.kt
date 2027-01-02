package app.hussarr.ui.journey

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrItem
import app.hussarr.net.BazarrClient
import app.hussarr.net.DownloadClient
import app.hussarr.net.HealthClient
import app.hussarr.net.InPlayer
import app.hussarr.net.MediaRequest
import app.hussarr.net.MissingSubtitles
import app.hussarr.net.PlayerLibrary
import app.hussarr.net.SeerrClient
import app.hussarr.net.Sought
import app.hussarr.net.apiCall
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class JourneyUiState(
    val target: JourneyTarget? = null,
    val loading: Boolean = false,
    val facts: JourneyFacts? = null,
    val journey: Journey? = null,
    val error: UiText? = null,
    val message: UiText? = null,
    /** What is being done at the moment. */
    val busy: StepFix? = null,
)

class JourneyViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServerRepository.from(app)
    private var job: Job? = null
    /** When the user sent a search, by movie or episode. */
    private val searched = mutableMapOf<Long, Long>()
    /** When Bazarr and the players were asked last. */
    private var slowAsked = 0L
    private val _state = MutableStateFlow(JourneyUiState())
    val state = _state.asStateFlow()

    fun open(target: JourneyTarget) {
        if (target == _state.value.target) return
        job?.cancel()
        searched.clear()
        _state.value = JourneyUiState(target)
        refresh()
    }

    /** Forgets the title, so that it is asked for again the next time. */
    fun close() {
        job?.cancel()
        _state.value = JourneyUiState()
    }

    fun refresh() = load(quick = false)

    /** Keeps an eye on what moves, for as long as the page can be seen. */
    suspend fun watch() {
        while (true) {
            delay(WATCH_MILLIS)
            if (_state.value.run { facts != null && !loading && busy == null }) load(quick = true)
        }
    }

    private fun load(quick: Boolean) {
        val target = _state.value.target ?: return
        job?.cancel()
        job = viewModelScope.launch {
            if (!quick) _state.update { it.copy(loading = true) }
            val before = _state.value.facts
            val result = runCatching { gather(repo.servers.first(), target, before.takeIf { quick }) }
            result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
            _state.update { s ->
                result.fold(
                    { s.copy(loading = false, facts = it, journey = journeyOf(it), error = null) },
                    { s.copy(loading = false, error = if (quick) s.error else it.toUiText()) },
                )
            }
        }
    }

    /** [before] has the answers that seldom change; without it everything is asked. */
    private suspend fun gather(servers: List<ServerConfig>, target: JourneyTarget, before: JourneyFacts?): JourneyFacts = coroutineScope {
        fun of(vararg types: ServerType) = servers.filter { it.serverType in types }
        val seerr = when (target) {
            is JourneyTarget.Request -> servers.firstOrNull { it.id == target.serverId }
            is JourneyTarget.Title -> of(ServerType.SEERR).firstOrNull()
        }
        val requests = async { seerr?.let { s -> apiCall { SeerrClient(s).all() }.getOrNull() } }

        // Where it is in the library.
        var silent = emptyList<String>()
        val library: ServerConfig?
        val item: ArrItem?
        val asked = (target as? JourneyTarget.Request)?.request
        val details = if (asked != null && before == null) async { seerr?.let { s -> apiCall { SeerrClient(s).details(asked) }.getOrNull() } } else null
        if (target is JourneyTarget.Title) {
            library = servers.firstOrNull { it.id == target.serverId }
            item = library?.let { s -> apiCall { ArrClient(s).item(target.itemId) }.getOrThrow() }
        } else {
            val tv = asked!!.tv
            val id = if (!tv) asked.tmdbId else asked.tvdbId.takeIf { it > 0 } ?: details?.await()?.tvdbId ?: 0
            val answers = of(if (tv) ServerType.SONARR else ServerType.RADARR).map { s -> async { s to apiCall { if (id > 0) ArrClient(s).byDatabaseId(id) else null } } }.awaitAll()
            val found = answers.mapNotNull { (s, r) -> r.getOrNull()?.let { s to it } }
            val pick = found.firstOrNull { it.second.id == asked.libraryId } ?: found.firstOrNull()
            library = pick?.first
            item = pick?.second
            silent = answers.filter { it.second.isFailure }.map { it.first.displayName }
        }
        val tv = library?.let { it.serverType == ServerType.SONARR } ?: asked!!.tv
        val request = requests.await()?.let { list -> pick(list, asked, item, tv) } ?: asked
        val base = (before ?: JourneyFacts(tv, item?.title ?: details?.await()?.title.orEmpty(), item?.year?.takeIf { it > 0 }?.toString() ?: details?.await()?.year.orEmpty(), item?.poster ?: details?.await()?.poster.orEmpty()))
            .copy(seerr = seerr, request = request, library = library, item = item, silent = silent)
        if (library == null || item == null) return@coroutineScope base.copy(players = of(*PlayerLibrary.TYPES.toTypedArray()).map { PlayerFact(it, InPlayer(false)) })

        val client = ArrClient(library)
        val episodes = async { if (tv) apiCall { client.allEpisodes(item.id) }.getOrNull() else emptyList() }
        val queue = async { apiCall { client.queue() }.getOrNull()?.filter { it.mediaId == item.id } }
        val history = async { apiCall { client.historyOf(item.id) }.getOrNull()?.filter { it.mediaId == item.id } }
        val jobs = async {
            if (queue.await().isNullOrEmpty()) emptyMap() else of(*DownloadClient.TYPES.toTypedArray()).map { s -> async { apiCall { DownloadClient.of(s).downloads().jobs }.getOrDefault(emptyList()) } }
                .awaitAll().flatten().associateBy { it.id.lowercase() }
        }
        val indexers = async { before?.indexers ?: apiCall { HealthClient(library).issues() }.getOrNull()?.firstOrNull { it.source.startsWith("Indexer") }?.message.orEmpty() }
        val files = episodes.await()?.count { it.hasFile } ?: item.files
        // These take longer, so they are asked once a minute, and after a new file.
        val same = before != null && System.currentTimeMillis() < slowAsked + SLOW_MILLIS && files == (if (tv) before.episodes?.count { it.hasFile } else before.item?.files)
        if (!same) slowAsked = System.currentTimeMillis()
        val bazarr = of(ServerType.BAZARR).firstOrNull()
        val subtitles = async { if (same) before!!.subtitles else bazarr?.let { s -> apiCall { BazarrClient(s).missingOf(item.id, tv) }.getOrNull() } }
        val players = async { if (same) before!!.players else players(of(*PlayerLibrary.TYPES.toTypedArray()), item, tv) }
        base.copy(
            episodes = episodes.await(), queue = queue.await(), history = history.await(), jobs = jobs.await(), indexers = indexers.await(),
            searching = searched.filterValues { it > System.currentTimeMillis() - SEARCH_MILLIS }.keys.toSet(),
            bazarr = bazarr, subtitles = subtitles.await(), players = players.await(),
        )
    }

    private suspend fun CoroutineScope.players(servers: List<ServerConfig>, item: ArrItem, tv: Boolean): List<PlayerFact> {
        val sought = item.about.run { Sought(tv, item.title, originalTitle, item.year, imdbId, tmdbId, tvdbId) }
        return servers.map { s -> async { PlayerFact(s, apiCall { PlayerLibrary.of(s).look(sought) }.getOrNull()) } }.awaitAll()
    }

    /** The request that was opened as it is now, or the latest one for the title. */
    private fun pick(list: List<MediaRequest>, asked: MediaRequest?, item: ArrItem?, tv: Boolean): MediaRequest? =
        if (asked != null) {
            list.firstOrNull { it.id == asked.id }
        } else {
            list.firstOrNull { it.tv == tv && item != null && if (tv) it.tvdbId > 0 && it.tvdbId == item.about.tvdbId else it.tmdbId > 0 && it.tmdbId == item.about.tmdbId }
        }

    fun fix(fix: StepFix) {
        val facts = _state.value.facts ?: return
        if (_state.value.busy != null) return
        _state.update { it.copy(busy = fix) }
        viewModelScope.launch {
            val result = apiCall { run(fix, facts) }
            _state.update { it.copy(busy = null, message = result.fold({ text -> UiText(text) }, Throwable::toUiText)) }
            if (result.isSuccess) {
                if (fix is StepFix.Search) (fix.episode ?: facts.item?.id)?.let { searched[it] = System.currentTimeMillis() }
                // The services need a moment before they tell the new state.
                delay(SETTLE_MILLIS)
                refresh()
            }
        }
    }

    /** Runs on a background thread; returns what to tell the user. */
    private fun run(fix: StepFix, f: JourneyFacts): Int {
        fun client() = ArrClient(f.library!!)
        return when (fix) {
            StepFix.Approve -> R.string.request_approved.also { SeerrClient(f.seerr!!).decide(f.request!!, true) }
            StepFix.RetryRequest -> R.string.request_sent_again.also { SeerrClient(f.seerr!!).retry(f.request!!) }
            is StepFix.Monitor -> R.string.now_monitored.also {
                if (fix.episode == null) client().setMonitored(f.item!!.id, true) else client().setEpisodeMonitored(fix.episode, true)
            }
            is StepFix.Search -> R.string.search_started.also { if (fix.episode == null) client().automaticSearch(f.item!!.id) else client().searchEpisode(fix.episode) }
            is StepFix.Scan -> R.string.scan_started.also { PlayerLibrary.of(fix.player).scan() }
            is StepFix.Subtitles -> {
                val bazarr = BazarrClient(f.bazarr!!)
                val item = MissingSubtitles(fix.episode ?: f.item!!.id, f.item!!.id.takeIf { fix.episode != null }, "", "", fix.languages)
                fix.languages.forEach { bazarr.download(item, it) }
                val left = bazarr.missingOf(f.item.id, f.tv)[item.id].orEmpty()
                if (left.size < fix.languages.size) R.string.subtitles_found else R.string.subtitles_not_found
            }
            // These lead to other pages.
            StepFix.Queue, StepFix.Downloads -> R.string.raw
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private companion object {
        const val WATCH_MILLIS = 10_000L
        /** So long a search may take before it counts as having found nothing. */
        const val SEARCH_MILLIS = 90_000L
        const val SLOW_MILLIS = 60_000L
        const val SETTLE_MILLIS = 2_500L
    }
}
