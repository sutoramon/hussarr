package app.hussarr

import app.hussarr.data.ProblemNotes
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.ApiException
import app.hussarr.net.DownloadJob
import app.hussarr.net.HealthClient
import app.hussarr.net.HealthIssue
import app.hussarr.net.JobState
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.QueueEntry
import app.hussarr.net.QueueState
import app.hussarr.net.RunState
import app.hussarr.net.ServiceInfo
import app.hussarr.net.UnraidContainer
import app.hussarr.net.UnraidNotice
import app.hussarr.net.UnraidStorage
import app.hussarr.ui.dashboard.DashboardUiState
import app.hussarr.ui.problems.Fix
import app.hussarr.ui.problems.Problem
import app.hussarr.ui.problems.findProblems
import app.hussarr.ui.problems.stuckAdvice
import java.io.IOException
import javax.net.SocketFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemsTest {
    private fun server(id: Long, type: ServerType, url: String) = ServerConfig(id = id, type = type.name, name = "", baseUrl = url)
    private val sonarr = server(1, ServerType.SONARR, "http://192.168.1.10:8989")
    private val radarr = server(2, ServerType.RADARR, "http://192.168.1.10:7878")
    private val qb = server(3, ServerType.QBITTORRENT, "http://192.168.1.10:8080")
    private val unraid = server(4, ServerType.UNRAID, "http://192.168.1.10")
    private val hass = server(5, ServerType.HOME_ASSISTANT, "http://192.168.1.20:8123")
    private val outside = server(6, ServerType.IMMICH, "https://photos.example.com")
    private val all = listOf(sonarr, radarr, qb, unraid, hass, outside)
    private val atHome = PhoneNetwork.State(online = true, wifi = PhoneNetwork.Wifi(SocketFactory.getDefault(), true), vpn = false)
    private val away = PhoneNetwork.State(online = true, wifi = null)

    private fun state(vararg lost: ServerConfig, error: Exception = ApiException.Unreachable(IOException())) = DashboardUiState(
        all, status = all.associate { it.id to if (it in lost) Result.failure(error) else Result.success(ServiceInfo.Online) },
    )
    private fun box(name: String, image: String, state: RunState, status: String, autoStart: Boolean = true) =
        UnraidContainer(name, name, image, state, status, "", "", false, autoStart)
    private fun List<Problem>.keys() = map { it.key }
    private fun stuck(vararg messages: String) = QueueEntry(7, "A.Release", "", QueueState.PROBLEM, 1f, 1, "qBittorrent", messages.toList(), "ABC")

    @Test
    fun `nothing is wrong when all answer`() = assertEquals(emptyList<Problem>(), findProblems(state(), atHome))

    @Test
    fun `one cause is told once`() {
        assertEquals(listOf("phone/-"), findProblems(state(*all.toTypedArray()), PhoneNetwork.State(online = false)).keys())
        // Not at home: what has an address on the internet still counts for itself.
        assertEquals(listOf("away/-"), findProblems(state(sonarr, radarr, qb, unraid, hass), away).keys())
        assertFalse(findProblems(state(sonarr, radarr, qb, unraid, hass), away).single().serious)
        assertEquals(listOf("away/-", "down/6"), findProblems(state(*all.toTypedArray()), away).keys())
        assertEquals(listOf("all/-"), findProblems(state(*all.toTypedArray()), atHome).keys())
        // The whole computer, then one service on it.
        assertEquals(listOf("host/192.168.1.10"), findProblems(state(sonarr, radarr, qb, unraid), atHome).keys())
        assertEquals(listOf("down/1", "down/2"), findProblems(state(sonarr, radarr), atHome).keys())
        // One home server answers, so this is not about being away.
        assertEquals(listOf("down/5"), findProblems(state(hass), away).keys())
    }

    @Test
    fun `a stopped container explains a missing service and can be started`() {
        val boxes = listOf(box("sonarr", "lscr.io/linuxserver/sonarr:latest", RunState.STOPPED, "Exited (1) 2 hours ago"), box("radarr", "lscr.io/linuxserver/radarr", RunState.RUNNING, "Up 3 days"))
        val found = findProblems(state(sonarr, radarr).copy(containers = mapOf(4L to boxes)), atHome)
        // Not told a second time as a crashed container.
        assertEquals(listOf("down/1", "down/2"), found.keys())
        assertEquals(Fix.StartContainer(unraid, boxes[0]), found[0].fixes.first())
        assertTrue(found[1].fixes.none { it is Fix.StartContainer })
    }

    @Test
    fun `only containers that failed are reported`() {
        val boxes = listOf(
            box("a", "x/a", RunState.STOPPED, "Exited (0) 2 days ago"), box("b", "x/b", RunState.STOPPED, "Exited (137) 2 days ago"), box("c", "x/c", RunState.STOPPED, "Exited (143) 2 days ago"),
            box("d", "x/d", RunState.STOPPED, "Exited (1) 2 days ago", autoStart = false), box("e", "x/e", RunState.STOPPED, "Exited (1) 2 days ago"),
            box("f", "x/f", RunState.RUNNING, "Up 2 days (healthy)"), box("g", "x/g", RunState.RUNNING, "Up 2 days (unhealthy)"),
        )
        assertEquals(listOf("crash/4/e", "sick/4/g"), findProblems(state().copy(containers = mapOf(4L to boxes)), atHome).keys())
    }

    @Test
    fun `other errors of the connection lead to its settings`() {
        val found = findProblems(state(sonarr, error = ApiException.Unauthorized()), atHome).single()
        assertEquals("error/1", found.key)
        assertEquals(Fix.EditServer(sonarr), found.fixes.first())
    }

    @Test
    fun `what a lost server said before does not count`() {
        val before = state().copy(problems = mapOf(1L to listOf(stuck("x"))), health = mapOf(1L to listOf(HealthIssue("RootFolderCheck", true, "Missing", ""))))
        assertEquals(listOf("health/1/RootFolderCheck", "stuck/1/7"), findProblems(before, atHome).keys())
        assertEquals(listOf("down/1"), findProblems(before.copy(status = state(sonarr).status), atHome).keys())
    }

    @Test
    fun `a download is reported by one service only`() {
        val jobs = mapOf(3L to listOf(DownloadJob("abc", "A.Release", 1f, JobState.ERROR, 0, 0, 1, 0), DownloadJob("def", "Other", 1f, JobState.ERROR, 0, 0, 1, 0)))
        assertEquals(listOf("stuck/1/7", "job/3/def"), findProblems(state().copy(problems = mapOf(1L to listOf(stuck("x"))), jobs = jobs), atHome).keys())
    }

    @Test
    fun `unraid warnings are told once and marked as read together`() {
        fun notice(id: String, severity: UnraidNotice.Severity, title: String) = UnraidNotice(id, title, "text $id", severity, "2027-01-0$id")
        val notices = listOf(notice("1", UnraidNotice.Severity.WARNING, "disk3 is warm"), notice("2", UnraidNotice.Severity.WARNING, "disk3 is warm"), notice("3", UnraidNotice.Severity.INFO, "Parity check finished"))
        val found = findProblems(state().copy(notices = mapOf(4L to notices), storage = mapOf(4L to UnraidStorage("STOPPED", 96, 100))), atHome)
        assertEquals(listOf("array/4", "storage/4/array", "notice/4/disk3 is warm"), found.keys())
        assertEquals(Fix.Archive(unraid, notices.take(2)), found.last().fixes.last())
    }

    @Test
    fun `services are asked what is wrong with them`() {
        val answer = """[{"source":"RootFolderCheck","type":"error","message":"Missing root folder: /tv","wikiUrl":"https://wiki.servarr.com/sonarr/system#missing-root-folder"},
            {"source":"UpdateCheck","type":"warning","message":"New update is available","wikiUrl":""},{"source":"IndexerStatusCheck","type":"warning","message":"Down","wikiUrl":"javascript:alert(1)"},
            {"source":"ProxyCheck","type":"notice","message":"x","wikiUrl":""}]"""
        val web = FakeServer { call -> if (call.path in setOf("/api/v3/health", "/api/v1/health")) json(answer) else status(404) }
        val url = web.web.url("/").toString()
        val issues = HealthClient(server(1, ServerType.SONARR, url)).issues()
        assertEquals(listOf("RootFolderCheck" to true, "IndexerStatusCheck" to false), issues.map { it.source to it.serious })
        assertEquals("", issues[1].help)
        assertEquals(2, HealthClient(server(1, ServerType.PROWLARR, url)).issues().size)
    }

    @Test
    fun `common reasons come with advice`() {
        assertEquals(R.string.advice_unusable, stuckAdvice(stuck("No files found are eligible for import in /downloads/x")))
        assertEquals(R.string.advice_stalled, stuckAdvice(stuck("The download is stalled with no connections")))
        assertEquals(R.string.advice_path, stuckAdvice(stuck("Import failed, path does not exist or is not accessible by Sonarr: /downloads/x")))
        assertEquals(R.string.advice_manual, stuckAdvice(stuck("Found matching series via grab history, but release was matched to series by ID. Automatic import is not possible.")))
        assertEquals(R.string.advice_no_upgrade, stuckAdvice(stuck("Not an upgrade for existing episode file(s)")))
        assertNull(stuckAdvice(stuck()))
        assertNull(stuckAdvice(stuck("Something new")))
    }

    @Test
    fun `the app remembers when it saw a problem and what is hidden`() {
        val first = ProblemNotes().after(setOf("down/1", "stuck/2/7", "host/a"), emptySet(), 100)
        val hidden = first.copy(hidden = mapOf("stuck/2/7" to Long.MAX_VALUE, "down/1" to 500L))
        assertEquals(hidden, ProblemNotes.decode(hidden.encode()))
        assertEquals(ProblemNotes(), ProblemNotes.decode("broken"))
        assertTrue(hidden.isHidden("down/1", 400) && !hidden.isHidden("down/1", 600))
        // Server 2 does not answer, so its problem is not solved; the host is back.
        val second = hidden.after(setOf("down/1", "down/2"), setOf(2), 600)
        assertEquals(mapOf("down/1" to 100L, "stuck/2/7" to 100L, "down/2" to 600L), second.seen)
        assertEquals(setOf("stuck/2/7"), second.hidden.keys)
        // Solved: if it comes again, it is new and shown.
        assertEquals(ProblemNotes(), second.after(emptySet(), emptySet(), 700))
    }
}
