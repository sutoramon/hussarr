package app.hussarr.ui.journey

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.ArrHistoryEntry
import app.hussarr.net.ArrItem
import app.hussarr.net.DownloadJob
import app.hussarr.net.InPlayer
import app.hussarr.net.JobState
import app.hussarr.net.MediaRequest
import app.hussarr.net.QueueEntry
import app.hussarr.net.QueueState
import app.hussarr.net.RequestState
import app.hussarr.net.SeasonEpisode
import app.hussarr.net.SubtitleLanguage
import app.hussarr.ui.common.UiText
import app.hussarr.ui.problems.stuckAdvice
import java.time.Instant
import java.time.LocalDate

/** What to follow: a title of the library, one of its episodes, or a request. */
sealed interface JourneyTarget {
    data class Title(val serverId: Long, val itemId: Long, val episodeId: Long = 0) : JourneyTarget
    data class Request(val serverId: Long, val request: MediaRequest) : JourneyTarget
}

/** The stations between wishing for something and watching it. */
enum class Stage(@StringRes val label: Int, @DrawableRes val icon: Int) {
    REQUEST(R.string.stage_request, R.drawable.ic_playlist_add),
    LIBRARY(R.string.stage_library, R.drawable.ic_bookmark),
    RELEASE(R.string.stage_release, R.drawable.ic_search),
    DOWNLOAD(R.string.stage_download, R.drawable.ic_download),
    IMPORT(R.string.stage_import, R.drawable.ic_archive),
    SUBTITLES(R.string.stage_subtitles, R.drawable.ic_subtitles),
    PLAYER(R.string.stage_player, R.drawable.ic_play_circle),
}

enum class Stand {
    DONE,
    /** Goes on by itself. */
    RUNNING,
    /** Nothing is wrong, but it takes time or a decision. */
    WAITING,
    /** Does not go on without the user. */
    STUCK,
    /** The service did not answer. */
    UNKNOWN,
    /** Not its turn yet. */
    LATER,
}

/** What can be done about a step at once. */
sealed interface StepFix {
    data object Approve : StepFix
    data object RetryRequest : StepFix
    /** [episode] is null for a movie or a whole series. */
    data class Monitor(val episode: Long?) : StepFix
    data class Search(val episode: Long?) : StepFix
    data object Queue : StepFix
    data object Downloads : StepFix
    data class Subtitles(val episode: Long?, val languages: List<SubtitleLanguage>) : StepFix
    data class Scan(val player: ServerConfig) : StepFix
}

data class Step(
    val stage: Stage,
    val stand: Stand,
    val text: UiText,
    val advice: UiText? = null,
    val fix: StepFix? = null,
    val progress: Float? = null,
    /** The name of the service, if it is not clear from the stage. */
    val service: String = "",
)

/** One of the players; [has] is null if it did not answer. */
data class PlayerFact(val server: ServerConfig, val has: InPlayer?)

/** All that the services said. Lists are null if theirs did not answer. */
data class JourneyFacts(
    val tv: Boolean,
    val title: String,
    val year: String = "",
    val poster: String = "",
    val seerr: ServerConfig? = null,
    val request: MediaRequest? = null,
    /** Sonarr or Radarr that has it. */
    val library: ServerConfig? = null,
    val item: ArrItem? = null,
    /** Names of those that did not answer, so that nobody can say it is in none of them. */
    val silent: List<String> = emptyList(),
    val episodes: List<SeasonEpisode>? = emptyList(),
    val queue: List<QueueEntry>? = emptyList(),
    val history: List<ArrHistoryEntry>? = emptyList(),
    /** By their id in small letters. */
    val jobs: Map<String, DownloadJob> = emptyMap(),
    /** What the library says about its indexers, if something is wrong with them. */
    val indexers: String = "",
    val bazarr: ServerConfig? = null,
    /** By movie or episode. */
    val subtitles: Map<Long, List<SubtitleLanguage>>? = null,
    val players: List<PlayerFact> = emptyList(),
    /** Movies and episodes that the user has just sent a search for. */
    val searching: Set<Long> = emptySet(),
)

/** A movie, or one episode. */
private data class Part(val episode: SeasonEpisode?, val item: ArrItem) {
    val id: Long get() = episode?.id ?: item.id
    val hasFile: Boolean get() = episode?.hasFile ?: !item.missing
    val monitored: Boolean get() = item.monitored && (episode?.monitored ?: true)
    /** Null for what is out. */
    fun comes(today: LocalDate): UiText? = when {
        episode != null && episode.airDate == null -> UiText(R.string.step_no_date)
        episode != null && episode.airDate!! > today -> UiText(R.string.step_comes, episode.airDate)
        episode == null && !item.released -> item.about.run { listOfNotNull(digitalRelease, physicalRelease).filter { it > today }.minOrNull() }
            ?.let { UiText(R.string.step_comes, it) } ?: UiText(R.string.step_not_out)
        else -> null
    }
}

data class EpisodeJourney(val episode: SeasonEpisode, val steps: List<Step>) {
    val name: String get() = "S%02dE%02d".format(episode.season, episode.number)
}

data class Journey(
    /** All of a movie; for a series only what comes before the episodes. */
    val steps: List<Step>,
    /** Those that are not simply there, the stuck ones first. */
    val episodes: List<EpisodeJourney> = emptyList(),
    /** How many can be watched, and how many there should be by now. */
    val ready: Int = 0,
    val expected: Int = 0,
) {
    /** The step that tells how things stand as a whole. */
    val decisive: Step? get() = (steps.decisive()?.let(::listOf).orEmpty() + episodes.mapNotNull { it.steps.decisive() }).minByOrNull { IMPORTANCE.indexOf(it.stand) }
}

private val IMPORTANCE = listOf(Stand.STUCK, Stand.RUNNING, Stand.WAITING, Stand.UNKNOWN)

/** Where it is now, or null if it can be watched. Missing subtitles keep nobody from watching. */
fun List<Step>.decisive(): Step? = filter { it.stand in IMPORTANCE && it.stage != Stage.SUBTITLES }.minByOrNull { IMPORTANCE.indexOf(it.stand) }

private fun at(time: String): Instant = runCatching { Instant.parse(time) }.getOrDefault(Instant.now())

/** Puts together what the services said. */
fun journeyOf(facts: JourneyFacts, today: LocalDate = LocalDate.now(), now: Instant = Instant.now()): Journey {
    val first = listOfNotNull(request(facts), library(facts, today))
    val item = facts.item ?: return Journey(first + later(facts))
    if (!facts.tv) return Journey(first + steps(facts, Part(null, item), today, now))
    val all = facts.episodes.orEmpty()
    val queued = facts.queue.orEmpty().map { it.episodeId }.toSet()
    val out = all.filter { it.hasFile || it.monitored && it.airDate != null && it.airDate <= today }
    val next = all.filter { it.monitored && !it.hasFile && it.airDate != null && it.airDate > today }.minByOrNull { it.airDate!! }
    val followed = (out + all.filter { it.id in queued } + listOfNotNull(next.takeIf { item.monitored })).distinct()
        .map { EpisodeJourney(it, steps(facts, Part(it, item), today, now)) }
    val open = followed.filter { e -> e.steps.any { it.stand !in setOf(Stand.DONE, Stand.LATER) } }
        .sortedWith(
            compareBy<EpisodeJourney> { e -> e.steps.decisive()?.let { IMPORTANCE.indexOf(it.stand) } ?: IMPORTANCE.size }
                .thenByDescending { it.episode.season }.thenByDescending { it.episode.number },
        )
    // What concerns all episodes is told once.
    val whole = listOfNotNull(facts.bazarr?.takeIf { facts.subtitles == null }?.let { Step(Stage.SUBTITLES, Stand.UNKNOWN, UiText(R.string.step_silent, it.displayName)) }) +
        facts.players.map { p ->
            val name = p.server.displayName
            when {
                p.has == null -> Step(Stage.PLAYER, Stand.UNKNOWN, UiText(R.string.step_silent, name), service = name)
                p.has.found -> Step(Stage.PLAYER, Stand.DONE, UiText(R.string.step_player, name), service = name)
                out.none { it.hasFile } -> Step(Stage.PLAYER, Stand.LATER, UiText(R.string.step_later), service = name)
                else -> missingIn(p.server)
            }
        }
    return Journey(first + whole, open, out.count { it.hasFile }, out.size)
}

private fun request(f: JourneyFacts): Step? {
    val r = f.request ?: return if (f.seerr != null && f.item == null) Step(Stage.REQUEST, Stand.UNKNOWN, UiText(R.string.step_silent, f.seerr.displayName)) else null
    val by = UiText(R.string.step_requested, r.user, at(r.created))
    return when (r.state) {
        RequestState.PENDING -> Step(Stage.REQUEST, if (f.item == null) Stand.STUCK else Stand.WAITING, by, UiText(R.string.step_pending), StepFix.Approve)
        RequestState.DECLINED -> Step(Stage.REQUEST, if (f.item == null) Stand.STUCK else Stand.DONE, by, UiText(R.string.step_declined))
        RequestState.FAILED -> Step(Stage.REQUEST, if (f.item == null) Stand.STUCK else Stand.DONE, by, if (f.item == null) UiText(R.string.step_request_failed) else null, StepFix.RetryRequest.takeIf { f.item == null })
        else -> Step(Stage.REQUEST, Stand.DONE, by)
    }
}

private fun library(f: JourneyFacts, today: LocalDate): Step {
    val kind = if (f.tv) "Sonarr" else "Radarr"
    val item = f.item ?: return when {
        f.request?.state in setOf(RequestState.PENDING, RequestState.DECLINED, RequestState.FAILED) -> Step(Stage.LIBRARY, Stand.LATER, UiText(R.string.step_library_later, kind))
        f.silent.isNotEmpty() -> Step(Stage.LIBRARY, Stand.UNKNOWN, UiText(R.string.step_silent, f.silent.joinToString()))
        else -> Step(Stage.LIBRARY, Stand.STUCK, UiText(R.string.step_library_none, kind), UiText(R.string.step_library_none_advice, kind))
    }
    val name = f.library?.displayName ?: kind
    val skipped = f.episodes.orEmpty().count { !it.monitored && !it.hasFile && it.season > 0 && it.airDate != null && it.airDate <= today }
    return when {
        f.tv && f.episodes == null -> Step(Stage.LIBRARY, Stand.UNKNOWN, UiText(R.string.step_silent, name))
        f.tv && !item.monitored -> Step(Stage.LIBRARY, if (item.missing) Stand.STUCK else Stand.DONE, UiText(R.string.step_library, name), UiText(R.string.step_unmonitored), StepFix.Monitor(null))
        skipped > 0 -> Step(Stage.LIBRARY, Stand.DONE, UiText(R.string.step_library, name), UiText(R.string.step_skipped, skipped))
        else -> Step(Stage.LIBRARY, Stand.DONE, UiText(R.string.step_library, name))
    }
}

private fun later(f: JourneyFacts): List<Step> = listOf(Stage.RELEASE, Stage.DOWNLOAD, Stage.IMPORT).map { Step(it, Stand.LATER, UiText(R.string.step_later)) } + players(f, null, null)

private fun steps(f: JourneyFacts, part: Part, today: LocalDate, now: Instant): List<Step> {
    val later = UiText(R.string.step_later)
    val episode = part.episode?.id
    val mine = { media: Long, ep: Long -> if (episode != null) ep == episode else media == part.item.id }
    // What is there already counts, not a better version on its way.
    val entry = f.queue.orEmpty().filter { !part.hasFile && mine(it.mediaId, it.episodeId) }.maxWithOrNull(compareBy({ it.state != QueueState.PROBLEM }, { it.progress }))
    val last = f.history.orEmpty().filter { mine(it.mediaId, it.episodeId) && it.event in EVENTS }.maxByOrNull { it.instant }
    val grabbed = f.history.orEmpty().filter { mine(it.mediaId, it.episodeId) && it.event == "grabbed" }.maxByOrNull { it.instant }
    val name = f.library?.displayName.orEmpty()
    fun recent(text: String, minutes: Long) = runCatching { Instant.parse(text) > now.minusSeconds(minutes * 60) }.getOrDefault(false)
    val search = StepFix.Search(episode)
    val comes = part.comes(today)

    val release: Step
    val download: Step
    val import: Step
    val found = Step(Stage.RELEASE, Stand.DONE, grabbed?.let { UiText(R.string.step_found, it.quality.ifBlank { it.title }, at(it.instant)) } ?: UiText(R.string.step_found_plain))
    val noDownload = Step(Stage.DOWNLOAD, Stand.LATER, later)
    val noImport = Step(Stage.IMPORT, Stand.LATER, later)
    when {
        part.hasFile -> {
            release = found
            download = Step(Stage.DOWNLOAD, Stand.DONE, UiText(R.string.step_downloaded))
            import = Step(Stage.IMPORT, Stand.DONE, part.item.file?.takeIf { it.quality.isNotBlank() }?.let { UiText(R.string.step_imported_as, it.quality) } ?: UiText(R.string.step_imported))
        }
        entry != null -> {
            release = found
            val (d, i) = inQueue(entry, f.jobs[entry.downloadId.lowercase()])
            download = d
            import = i ?: noImport
        }
        f.queue == null || f.history == null -> {
            release = Step(Stage.RELEASE, Stand.UNKNOWN, UiText(R.string.step_silent, name))
            download = noDownload
            import = noImport
        }
        part.id in f.searching -> {
            release = Step(Stage.RELEASE, Stand.RUNNING, UiText(R.string.step_searching))
            download = noDownload
            import = noImport
        }
        last?.event == "grabbed" -> {
            release = found
            download = if (recent(last.instant, 5)) {
                Step(Stage.DOWNLOAD, Stand.RUNNING, UiText(R.string.step_handed_over))
            } else {
                Step(Stage.DOWNLOAD, Stand.STUCK, UiText(R.string.step_gone), UiText(R.string.step_gone_advice), search)
            }
            import = noImport
        }
        last?.event == "downloadFailed" && part.monitored && !recent(last.instant, 5) -> {
            release = found
            download = Step(Stage.DOWNLOAD, Stand.STUCK, if (last.reason.isBlank()) UiText(R.string.step_failed) else UiText(R.string.raw, last.reason), UiText(R.string.step_failed_advice), search)
            import = noImport
        }
        else -> {
            val deleted = last?.event.orEmpty().endsWith("FileDeleted")
            release = when {
                comes != null -> Step(Stage.RELEASE, Stand.WAITING, comes)
                !part.monitored -> Step(Stage.RELEASE, Stand.STUCK, UiText(R.string.step_not_searched), UiText(R.string.step_unmonitored), StepFix.Monitor(if (part.item.monitored) episode else null))
                recent(part.item.added, 10) || last?.let { recent(it.instant, 5) } == true -> Step(Stage.RELEASE, Stand.RUNNING, UiText(R.string.step_searching))
                f.indexers.isNotBlank() -> Step(Stage.RELEASE, Stand.STUCK, UiText(R.string.raw, f.indexers), UiText(R.string.advice_indexers), search)
                else -> Step(Stage.RELEASE, Stand.STUCK, UiText(if (deleted) R.string.step_deleted else R.string.step_nothing), UiText(R.string.step_nothing_advice), search)
            }
            download = noDownload
            import = noImport
        }
    }
    return listOf(release, download, import) + listOfNotNull(subtitles(f, part).takeIf { episode == null || f.subtitles != null }) +
        players(if (episode == null) f else f.copy(players = f.players.filter { it.has?.found == true }), part, part.episode)
}

/** The steps of downloading and importing, as one entry of the queue tells them. */
private fun inQueue(e: QueueEntry, job: DownloadJob?): Pair<Step, Step?> {
    val reason = e.messages.firstOrNull()?.let { UiText(R.string.raw, it) }
    val advice = stuckAdvice(e)?.let { UiText(it) }
    val loaded = Step(Stage.DOWNLOAD, Stand.DONE, UiText(R.string.step_downloaded))
    val running = { text: Int -> Step(Stage.DOWNLOAD, Stand.RUNNING, UiText(text, "%.0f%%".format(e.progress * 100)), progress = e.progress, service = e.client) }
    return when {
        e.state == QueueState.PROBLEM && e.progress >= 1f -> loaded to Step(Stage.IMPORT, Stand.STUCK, reason ?: UiText(R.string.step_import_stuck), advice, StepFix.Queue)
        e.state == QueueState.PROBLEM -> Step(Stage.DOWNLOAD, Stand.STUCK, reason ?: UiText(R.string.step_failed), advice, StepFix.Queue, e.progress, e.client) to null
        e.state == QueueState.IMPORTING -> loaded to Step(Stage.IMPORT, Stand.RUNNING, UiText(R.string.step_importing))
        job?.state == JobState.ERROR -> Step(Stage.DOWNLOAD, Stand.STUCK, UiText(R.string.problem_job, e.client), UiText(R.string.problem_job_advice), StepFix.Downloads, e.progress, e.client) to null
        job?.state == JobState.STOPPED -> Step(Stage.DOWNLOAD, Stand.STUCK, UiText(R.string.step_paused), UiText(R.string.step_paused_advice), StepFix.Downloads, e.progress, e.client) to null
        job?.state == JobState.STALLED -> Step(Stage.DOWNLOAD, Stand.STUCK, UiText(R.string.step_stalled), UiText(R.string.advice_stalled), StepFix.Queue, e.progress, e.client) to null
        e.state == QueueState.WAITING -> running(R.string.step_queued) to null
        else -> running(R.string.step_downloading) to null
    }
}

private fun subtitles(f: JourneyFacts, part: Part): Step? {
    val bazarr = f.bazarr ?: return null
    val step = { stand: Stand, text: UiText, fix: StepFix? -> Step(Stage.SUBTITLES, stand, text, fix = fix) }
    if (!part.hasFile) return step(Stand.LATER, UiText(R.string.step_later), null)
    val known = f.subtitles ?: return step(Stand.UNKNOWN, UiText(R.string.step_silent, bazarr.displayName), null)
    val missing = known[part.id] ?: return step(Stand.LATER, UiText(R.string.step_subtitles_unknown, bazarr.displayName), null)
    return if (missing.isEmpty()) {
        step(Stand.DONE, UiText(R.string.step_subtitles), null)
    } else {
        step(Stand.WAITING, UiText(R.string.step_subtitles_missing, missing.joinToString { it.name }), StepFix.Subtitles(part.episode?.id, missing))
    }
}

private fun players(f: JourneyFacts, part: Part?, episode: SeasonEpisode?): List<Step> = f.players.map { p ->
    val name = p.server.displayName
    val there = p.has?.found == true && (episode == null || (episode.season to episode.number) in p.has.episodes)
    when {
        there && (part != null || !f.tv) -> Step(Stage.PLAYER, Stand.DONE, UiText(R.string.step_player, name), service = name)
        part?.hasFile != true -> Step(Stage.PLAYER, Stand.LATER, UiText(R.string.step_later), service = name)
        p.has == null -> Step(Stage.PLAYER, Stand.UNKNOWN, UiText(R.string.step_silent, name), service = name)
        else -> missingIn(p.server)
    }
}

private fun missingIn(player: ServerConfig) = player.displayName.let { name ->
    Step(Stage.PLAYER, Stand.STUCK, UiText(R.string.step_player_none, name), UiText(R.string.step_player_advice, name), StepFix.Scan(player), service = name)
}

private val EVENTS = setOf("grabbed", "downloadFailed", "downloadFolderImported", "seriesFolderImported", "movieFolderImported", "episodeFileDeleted", "movieFileDeleted", "downloadIgnored")
