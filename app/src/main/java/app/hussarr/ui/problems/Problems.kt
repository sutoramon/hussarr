package app.hussarr.ui.problems

import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.Http
import app.hussarr.net.JobState
import app.hussarr.net.MonitorState
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.QueueEntry
import app.hussarr.net.RunState
import app.hussarr.net.ServiceFinder
import app.hussarr.net.UnraidContainer
import app.hussarr.net.UnraidNotice
import app.hussarr.ui.Destination
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.toUiText
import app.hussarr.ui.dashboard.DashboardUiState
import app.hussarr.ui.journey.JourneyTarget

/** What can be done about a problem right away. */
sealed interface Fix {
    data class Open(val page: Destination) : Fix
    data object Queue : Fix
    /** Shows the whole way of a title. */
    data class Follow(val target: JourneyTarget) : Fix
    data class EditServer(val server: ServerConfig) : Fix
    data class StartContainer(val unraid: ServerConfig, val container: UnraidContainer) : Fix
    data class Archive(val unraid: ServerConfig, val notices: List<UnraidNotice>) : Fix
    data class Help(val url: String) : Fix
    data object Diagnose : Fix
    data object Retry : Fix
}

data class Problem(
    /** Stays the same as long as the problem lasts: "kind/server/…". */
    val key: String,
    /** Something does not work, rather than being about to. */
    val serious: Boolean,
    val title: UiText,
    val detail: UiText? = null,
    /** What to do about it, if the app knows. */
    val advice: UiText? = null,
    val fixes: List<Fix> = emptyList(),
)

private fun raw(text: String) = UiText(R.string.raw, text)

/**
 * Everything that needs attention, from what the home page knows. Only answers of this look count: what a
 * server said before it went away may be over. One cause is told once, not once for each service behind it.
 */
fun findProblems(state: DashboardUiState, phone: PhoneNetwork.State): List<Problem> {
    val servers = state.servers.orEmpty()
    val present = servers.filter { state.status[it.id]?.isSuccess == true }
    return (connections(state, servers, present, phone) + present.flatMap { ofServer(it, state) }).distinctBy { it.key }
}

private fun ServerConfig.host(): String = Http.parseUrl(baseUrl)?.host.orEmpty()

private fun ServerConfig.onlyAtHome(): Boolean = addresses.all { a -> Http.parseUrl(a.url)?.let { PhoneNetwork.isHomeAddress(it.host) } == true }

private fun connections(state: DashboardUiState, servers: List<ServerConfig>, present: List<ServerConfig>, phone: PhoneNetwork.State): List<Problem> = buildList {
    var lost = state.unreachable
    val names = { list: List<ServerConfig> -> list.joinToString { it.displayName } }
    if (!phone.online && lost.isNotEmpty()) {
        add(Problem("phone/-", true, UiText(R.string.problem_phone), raw(names(lost)), UiText(R.string.problem_phone_advice), listOf(Fix.Retry)))
        lost = emptyList()
    }
    // Away from home is no fault of the servers.
    val home = lost.filter { it.onlyAtHome() }
    if (phone.wifi == null && !phone.vpn && home.isNotEmpty() && present.none { it.onlyAtHome() }) {
        add(Problem("away/-", false, UiText(R.string.problem_away), raw(names(home)), UiText(R.string.unreachable_away), listOf(Fix.Retry, Fix.Diagnose)))
        lost = lost - home.toSet()
    }
    if (lost.size > 1 && lost.size == servers.size) {
        val advice = if (lost.all { it.onlyAtHome() }) R.string.unreachable_home else R.string.unreachable_vpn
        add(Problem("all/-", true, UiText(R.string.problem_all), raw(names(lost)), UiText(advice), listOf(Fix.Retry, Fix.Diagnose)))
        lost = emptyList()
    }
    lost.groupBy { it.host() }.forEach { (host, group) ->
        val others = present.any { it.host() == host }
        if (group.size > 1 && !others) {
            // Known by the name of the computer itself, if the app has that.
            val name = group.firstOrNull { it.serverType == ServerType.UNRAID || it.serverType == ServerType.PROXMOX }?.displayName ?: host
            add(Problem("host/$host", true, UiText(R.string.problem_host, name), raw(names(group)), UiText(R.string.problem_host_advice, host), listOf(Fix.Retry, Fix.Diagnose)))
        } else {
            group.forEach { s ->
                val (unraid, container) = containerOf(s, state, present) ?: (null to null)
                add(
                    Problem(
                        "down/${s.id}", true, UiText(R.string.problem_down, s.displayName),
                        detail = state.status[s.id]?.exceptionOrNull()?.toUiText(),
                        advice = when {
                            container != null && container.state == RunState.STOPPED -> UiText(R.string.problem_container_stopped, container.name, unraid!!.displayName)
                            container != null -> UiText(R.string.problem_container_runs, container.name)
                            others -> UiText(R.string.problem_down_alone)
                            else -> UiText(R.string.problem_down_advice)
                        },
                        fixes = listOfNotNull(
                            if (container?.state == RunState.STOPPED) Fix.StartContainer(unraid!!, container) else null,
                            if (container != null && container.state != RunState.STOPPED) Fix.Open(Destination.UNRAID) else null,
                            Fix.Retry, if (container == null) Fix.EditServer(s) else null,
                        ),
                    ),
                )
            }
        }
    }
    servers.forEach { s ->
        val error = state.status[s.id]?.exceptionOrNull()?.takeIf { it !is ApiException.Timeout && it !is ApiException.Unreachable } ?: return@forEach
        val advice = when (error) {
            is ApiException.Unauthorized -> R.string.problem_key_advice
            is ApiException.Forbidden -> R.string.problem_rights_advice
            is ApiException.UntrustedCertificate -> R.string.problem_certificate_advice
            else -> null
        }
        add(Problem("error/${s.id}", true, UiText(R.string.problem_error, s.displayName), error.toUiText(), advice?.let { UiText(it) }, listOf(Fix.EditServer(s), Fix.Retry)))
    }
}

/** The container that a service runs in, if Unraid has it. */
private fun containerOf(s: ServerConfig, state: DashboardUiState, present: List<ServerConfig>): Pair<ServerConfig, UnraidContainer>? {
    val port = Http.parseUrl(s.baseUrl)?.port
    return present.filter { it.serverType == ServerType.UNRAID && it.host() == s.host() }.firstNotNullOfOrNull { unraid ->
        val alike = state.containers[unraid.id].orEmpty().filter { ServiceFinder.typeOfImage(it.image) == s.serverType }
        // With two of a kind only the port tells which it is.
        (alike.firstOrNull { Http.parseUrl(it.webUi)?.port == port } ?: alike.singleOrNull())?.let { unraid to it }
    }
}

private fun ofServer(s: ServerConfig, state: DashboardUiState): List<Problem> = buildList {
    val name = s.displayName
    val lost = state.unreachable
    val stuck = state.problems[s.id].orEmpty()
    state.health[s.id].orEmpty().groupBy { it.source }.forEach { (source, issues) ->
        issues.forEachIndexed { i, issue ->
            // The same fault seen from two sides.
            val client = lost.firstOrNull { it.serverType in CLIENTS && source.startsWith("DownloadClient") }
            val indexer = lost.firstOrNull { it.serverType in INDEXERS && source.startsWith("Indexer") }
            val cause = client ?: indexer
            add(
                Problem(
                    "health/${s.id}/$source${if (i > 0) "/$i" else ""}", issue.serious, UiText(R.string.problem_health, name), raw(issue.message),
                    if (cause != null) UiText(R.string.problem_because, cause.displayName) else healthAdvice(source)?.let { UiText(it) },
                    listOfNotNull(issue.help.takeIf { it.isNotEmpty() }?.let { Fix.Help(it) }),
                ),
            )
        }
    }
    stuck.forEach { e ->
        val follow = if (e.mediaId > 0 && s.serverType != ServerType.LIDARR) Fix.Follow(JourneyTarget.Title(s.id, e.mediaId, e.episodeId)) else null
        add(Problem("stuck/${s.id}/${e.id}", false, UiText(R.string.problem_stuck, e.name), e.messages.firstOrNull()?.let(::raw), stuckAdvice(e)?.let { UiText(it) }, listOfNotNull(follow, Fix.Queue)))
    }
    val explained = state.problems.values.flatten().map { it.downloadId.lowercase() }.toSet()
    state.jobs[s.id].orEmpty().filter { it.state == JobState.ERROR && it.id.lowercase() !in explained }.forEach { j ->
        add(Problem("job/${s.id}/${j.id}", false, UiText(R.string.problem_stuck, j.name), UiText(R.string.problem_job, name), UiText(R.string.problem_job_advice), listOf(Fix.Open(Destination.DOWNLOADS))))
    }
    val down = state.monitors[s.id].orEmpty().filter { m -> m.state == MonitorState.DOWN && lost.none { it.displayName.equals(m.name, ignoreCase = true) } }
    down.forEach { m ->
        add(Problem("monitor/${s.id}/${m.id}", true, UiText(R.string.problem_monitor, m.name), UiText(R.string.problem_monitor_by, name), fixes = listOf(Fix.Open(Destination.MONITORS))))
    }
    state.clusters[s.id]?.let { c ->
        c.nodes.filter { it.online == false }.forEach { n ->
            add(Problem("node/${s.id}/${n.name}", true, UiText(R.string.problem_host, n.name), UiText(R.string.problem_node, name), fixes = listOf(Fix.Open(Destination.PROXMOX))))
        }
        c.storages.filter { it.used >= it.total * FULL }.forEach { d ->
            val place = listOf(d.name, d.node).filter { it.isNotBlank() }.joinToString(" · ")
            add(full("storage/${s.id}/$place", place, d.used.toFloat() / d.total, name, Destination.PROXMOX))
        }
    }
    state.storage[s.id]?.let { storage ->
        if (storage.state.isNotBlank() && storage.state != "STARTED") {
            add(Problem("array/${s.id}", true, UiText(R.string.problem_array, name), advice = UiText(R.string.problem_array_advice), fixes = listOf(Fix.Open(Destination.UNRAID))))
        }
        if (storage.usedFraction >= FULL_ARRAY) add(full("storage/${s.id}/array", name, storage.usedFraction, name, Destination.UNRAID))
    }
    // The same warning comes again and again until it is read.
    state.notices[s.id].orEmpty().filter { it.severity != UnraidNotice.Severity.INFO }.groupBy { it.title }.forEach { (title, same) ->
        val newest = same.maxBy { it.time }
        add(
            Problem(
                "notice/${s.id}/$title", same.any { it.severity == UnraidNotice.Severity.ALERT }, raw(title), newest.text.ifBlank { null }?.let(::raw),
                UiText(R.string.problem_notice_advice, name), listOf(Fix.Open(Destination.UNRAID), Fix.Archive(s, same)),
            ),
        )
    }
    val told = lost.mapNotNull { containerOf(it, state, listOf(s))?.second?.id }.toSet()
    state.containers[s.id].orEmpty().filter { it.id !in told }.forEach { c ->
        val code = EXITED.find(c.status)?.groupValues?.get(1)
        when {
            c.state == RunState.RUNNING && "(unhealthy)" in c.status ->
                add(Problem("sick/${s.id}/${c.name}", false, UiText(R.string.problem_unhealthy, c.name), raw(c.status), UiText(R.string.problem_unhealthy_advice), listOf(Fix.Open(Destination.UNRAID))))
            // Docker's own ways of stopping end with these; anything else was not planned.
            c.state == RunState.STOPPED && c.autoStart && code != null && code !in setOf("0", "137", "143") ->
                add(Problem("crash/${s.id}/${c.name}", false, UiText(R.string.problem_crashed, c.name), raw(c.status), UiText(R.string.problem_crashed_advice), listOf(Fix.StartContainer(s, c), Fix.Open(Destination.UNRAID))))
        }
    }
}

private fun full(key: String, place: String, used: Float, server: String, page: Destination) = Problem(
    key, used >= 0.98f, UiText(R.string.problem_full, place), UiText(R.string.problem_full_detail, "%.0f%%".format(used * 100), server), UiText(R.string.problem_full_advice), listOf(Fix.Open(page)),
)

private fun healthAdvice(source: String): Int? = when {
    source.startsWith("IndexerRss") || source.startsWith("IndexerSearch") || source.startsWith("IndexerStatus") || source.startsWith("IndexerLongTerm") || source == "IndexerCheck" -> R.string.advice_indexers
    source.startsWith("DownloadClient") -> R.string.advice_client
    source.startsWith("RootFolder") || source.startsWith("Mount") -> R.string.advice_folder
    source.startsWith("RemotePathMapping") -> R.string.advice_path
    else -> null
}

/** The services explain themselves in English; the most common reasons get a hint. */
internal fun stuckAdvice(e: QueueEntry): Int? {
    val text = e.messages.joinToString("\n").lowercase()
    fun has(vararg words: String) = words.any { it in text }
    return when {
        text.isBlank() -> null
        has("free space", "no space", "disk full", "not enough space") -> R.string.problem_full_advice
        has("stalled") -> R.string.advice_stalled
        has("not a valid local path", "remote path", "does not exist", "access to the path", "permission", "intermediate path", "not accessible") -> R.string.advice_path
        has("no files found are eligible", "sample") -> R.string.advice_unusable
        has("not an upgrade", "not a quality revision upgrade", "existing file", "not a custom format upgrade") -> R.string.advice_no_upgrade
        has("mismatch", "unable to parse", "matched to", "unable to import automatically", "wasn't grabbed", "unexpected") -> R.string.advice_manual
        has("missing files", "reporting an error") -> R.string.problem_job_advice
        else -> null
    }
}

private val CLIENTS = setOf(ServerType.QBITTORRENT, ServerType.SABNZBD)
private val INDEXERS = setOf(ServerType.PROWLARR, ServerType.JACKETT)
private val EXITED = Regex("^Exited \\((\\d+)\\)")
private const val FULL = 0.90f
/** A large array has room left where a small disk has none. */
private const val FULL_ARRAY = 0.95f

/** One problem with what the app remembers about it. */
data class SeenProblem(val problem: Problem, val since: Long, val hiddenUntil: Long? = null)

data class ProblemsUiState(
    val open: List<SeenProblem> = emptyList(),
    val hidden: List<SeenProblem> = emptyList(),
    /** Not all servers have answered yet, so an empty list means nothing. */
    val checking: Boolean = true,
    /** How many servers were asked. */
    val checked: Int = 0,
    /** Keys of those that something is being done about. */
    val busy: Set<String> = emptySet(),
)
