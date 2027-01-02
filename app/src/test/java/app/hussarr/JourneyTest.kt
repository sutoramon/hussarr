package app.hussarr

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrHistoryEntry
import app.hussarr.net.ArrItem
import app.hussarr.net.BazarrClient
import app.hussarr.net.DownloadJob
import app.hussarr.net.InPlayer
import app.hussarr.net.JobState
import app.hussarr.net.MediaRequest
import app.hussarr.net.MediaServerClient
import app.hussarr.net.PlayerLibrary
import app.hussarr.net.PlexClient
import app.hussarr.net.QueueEntry
import app.hussarr.net.QueueState
import app.hussarr.net.RequestState
import app.hussarr.net.SeasonEpisode
import app.hussarr.net.SeerrClient
import app.hussarr.net.Sought
import app.hussarr.net.SubtitleLanguage
import app.hussarr.ui.journey.Journey
import app.hussarr.ui.journey.JourneyFacts
import app.hussarr.ui.journey.PlayerFact
import app.hussarr.ui.journey.Stage
import app.hussarr.ui.journey.Stand
import app.hussarr.ui.journey.StepFix
import app.hussarr.ui.journey.journeyOf
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JourneyTest {
    private val now = Instant.parse("2027-01-02T12:00:00Z")
    private val today = LocalDate.of(2027, 1, 2)
    private fun server(type: ServerType, url: String = "http://nas") = ServerConfig(id = type.ordinal + 1L, type = type.name, name = "", baseUrl = url)
    private val emby = server(ServerType.EMBY)
    private val hungarian = SubtitleLanguage("Hungarian", "hu", false, false)

    private fun movie(file: Boolean = false, monitored: Boolean = true, released: Boolean = true) =
        ArrItem(5, "Movie", "movie", 2020, "", monitored, 0.0, "", "", "", 90, "2026-12-01T00:00:00Z", 0, if (file) 1 else 0, 1, released = released)
    private fun facts(item: ArrItem? = movie()) = JourneyFacts(false, "Movie", library = server(ServerType.RADARR), item = item, players = listOf(PlayerFact(emby, InPlayer(false))))
    private fun entry(state: QueueState, progress: Float, message: String = "", episode: Long = 0) =
        QueueEntry(1, "Movie", "", state, progress, 1, "qBittorrent", listOf(message).filter { it.isNotEmpty() }, "ABC", 5, episode)
    private fun event(name: String, time: String, reason: String = "") = ArrHistoryEntry(time, "Movie.1080p", "WEBDL-1080p", name, "", 5, 0, reason)
    private fun go(f: JourneyFacts) = journeyOf(f, today, now)
    private fun Journey.at() = decisive?.let { it.stage to it.stand }
    private fun request(state: RequestState) = MediaRequest(3, false, 9, "Anna", "2027-01-01T12:00:00Z", false, state)

    @Test
    fun `a request goes through approval and the library`() {
        val asked = facts(null).copy(seerr = server(ServerType.SEERR), library = null)
        assertEquals(Stage.REQUEST to Stand.STUCK, go(asked.copy(request = request(RequestState.PENDING))).at())
        assertEquals(StepFix.Approve, go(asked.copy(request = request(RequestState.PENDING))).decisive?.fix)
        assertEquals(StepFix.RetryRequest, go(asked.copy(request = request(RequestState.FAILED))).decisive?.fix)
        assertEquals(Stage.LIBRARY to Stand.STUCK, go(asked.copy(request = request(RequestState.APPROVED))).at())
        // Nobody can say that it is missing while a Radarr does not answer.
        assertEquals(Stage.LIBRARY to Stand.UNKNOWN, go(asked.copy(request = request(RequestState.APPROVED), silent = listOf("Radarr"))).at())
    }

    @Test
    fun `it says why nothing was found`() {
        assertEquals(Stage.RELEASE to Stand.STUCK, go(facts()).at())
        assertEquals(StepFix.Search(null), go(facts()).decisive?.fix)
        assertEquals(StepFix.Monitor(null), go(facts(movie(monitored = false))).decisive?.fix)
        assertEquals(Stage.RELEASE to Stand.WAITING, go(facts(movie(released = false))).at())
        assertEquals(Stage.RELEASE to Stand.RUNNING, go(facts(movie().copy(added = "2027-01-02T11:55:00Z"))).at())
        assertEquals(R.string.advice_indexers, go(facts().copy(indexers = "All indexers are unavailable")).decisive?.advice?.id)
        assertEquals(Stage.RELEASE to Stand.UNKNOWN, go(facts().copy(queue = null)).at())
    }

    @Test
    fun `a download is followed until it is in its place`() {
        fun with(e: QueueEntry, job: JobState? = null) = go(facts().copy(queue = listOf(e), jobs = listOfNotNull(job).associate { "abc" to DownloadJob("ABC", "", 0.5f, it, 0, 0, 1, 0) }))
        assertEquals(Stage.DOWNLOAD to Stand.RUNNING, with(entry(QueueState.DOWNLOADING, 0.5f)).at())
        assertEquals(Stage.DOWNLOAD to Stand.STUCK, with(entry(QueueState.PROBLEM, 0.5f, "stalled")).at())
        assertEquals(R.string.advice_stalled, with(entry(QueueState.PROBLEM, 0.5f, "stalled")).decisive?.advice?.id)
        assertEquals(StepFix.Downloads, with(entry(QueueState.WAITING, 0.5f), JobState.STOPPED).decisive?.fix)
        assertEquals(Stage.IMPORT to Stand.RUNNING, with(entry(QueueState.IMPORTING, 1f)).at())
        assertEquals(Stage.IMPORT to Stand.STUCK, with(entry(QueueState.PROBLEM, 1f, "No files found are eligible for import")).at())
        // Another movie's download is none of its business.
        assertEquals(Stage.RELEASE, go(facts().copy(queue = listOf(entry(QueueState.DOWNLOADING, 0.5f).copy(mediaId = 6)))).at()?.first)
    }

    @Test
    fun `the history explains what is no longer in the queue`() {
        fun with(vararg e: ArrHistoryEntry) = go(facts().copy(history = e.toList()))
        assertEquals(Stage.DOWNLOAD to Stand.RUNNING, with(event("grabbed", "2027-01-02T11:58:00Z")).at())
        assertEquals(Stage.RELEASE to Stand.RUNNING, go(facts().copy(history = listOf(event("grabbed", "2027-01-01T11:58:00Z")), searching = setOf(5))).at())
        assertEquals(R.string.step_gone, with(event("grabbed", "2027-01-01T11:58:00Z")).decisive?.text?.id)
        val failed = with(event("downloadFailed", "2027-01-01T12:00:00Z", "Unpacking failed"), event("grabbed", "2027-01-01T11:00:00Z"))
        assertEquals(listOf("Unpacking failed"), failed.decisive?.text?.args)
        assertEquals(R.string.step_deleted, with(event("movieFileDeleted", "2027-01-01T12:00:00Z")).decisive?.text?.id)
    }

    @Test
    fun `a file still has to be seen by the player, subtitles don't hold it up`() {
        val done = facts(movie(file = true)).copy(bazarr = server(ServerType.BAZARR), subtitles = mapOf(5L to listOf(hungarian)))
        assertEquals(StepFix.Scan(emby), go(done).decisive?.fix)
        val there = go(done.copy(players = listOf(PlayerFact(emby, InPlayer(true)))))
        assertNull(there.at())
        assertEquals(StepFix.Subtitles(null, listOf(hungarian)), there.steps.first { it.stage == Stage.SUBTITLES }.fix)
        assertEquals(Stage.PLAYER to Stand.UNKNOWN, go(done.copy(players = listOf(PlayerFact(emby, null)))).at())
        // A better version on its way changes nothing about that.
        assertNull(go(done.copy(players = listOf(PlayerFact(emby, InPlayer(true))), queue = listOf(entry(QueueState.PROBLEM, 1f)))).at())
    }

    @Test
    fun `a series tells about the episodes that are not there`() {
        fun episode(n: Int, file: Boolean, date: LocalDate = today.minusDays(20), monitored: Boolean = true) = SeasonEpisode(n.toLong(), n, "E$n", date, file, monitored, season = 1)
        val episodes = listOf(episode(1, true), episode(2, true), episode(3, false), episode(4, false), episode(5, false, monitored = false), episode(6, false, today.plusDays(3)), episode(7, false, today.plusDays(10)))
        val f = facts(movie().copy(filesExpected = 4)).copy(
            tv = true, library = server(ServerType.SONARR), episodes = episodes, queue = listOf(entry(QueueState.DOWNLOADING, 0.3f, episode = 4)),
            players = listOf(PlayerFact(emby, InPlayer(true, setOf(1 to 1)))),
        )
        val j = go(f)
        assertEquals(2 to 4, j.ready to j.expected)
        // Stuck: 3 is not found, 2 is not in the player. Then the one that is loading, and the next to come.
        assertEquals(listOf(3L, 2L, 4L, 6L), j.episodes.map { it.episode.id })
        assertEquals(R.string.step_skipped, j.steps.first { it.stage == Stage.LIBRARY }.advice?.id)
        // A player without the series is one problem, not one per episode.
        val none = go(f.copy(players = listOf(PlayerFact(emby, InPlayer(false)))))
        assertEquals(listOf(3L, 4L, 6L), none.episodes.map { it.episode.id })
        assertEquals(Stand.STUCK, none.steps.last().stand)
        val all = go(f.copy(episodes = episodes.take(2), queue = emptyList(), players = listOf(PlayerFact(emby, InPlayer(true, setOf(1 to 1, 1 to 2))))))
        assertTrue(all.episodes.isEmpty() && all.decisive == null)
    }

    @Test
    fun `seerr tells all requests and what became of them`() {
        val answer = """{"results":[{"id":1,"status":4,"type":"tv","is4k":false,"createdAt":"2027-01-01T10:00:00.000Z","requestedBy":{"displayName":"Anna"},"media":{"tmdbId":10,"tvdbId":20,"status":3,"externalServiceId":7}},
            {"id":2,"status":5,"type":"movie","is4k":true,"media":{"tmdbId":11,"status":3,"status4k":5,"externalServiceId":7,"externalServiceId4k":8}}]}"""
        val web = FakeServer { call -> json(answer) }
        val (failed, done) = SeerrClient(server(ServerType.SEERR, web.web.url("/").toString())).all()
        assertEquals(RequestState.FAILED to 20L, failed.state to failed.tvdbId)
        assertEquals(7L to false, failed.libraryId to failed.available)
        assertEquals(8L to true, done.libraryId to done.available)
    }

    @Test
    fun `a title is known by its ids first`() {
        val sought = Sought(false, "Bedrock", "Kőszikla", 2020, "tt1", 5, 0)
        assertTrue(sought.isThis(mapOf("tmdb" to "5"), "Anything", 1999))
        assertFalse(sought.isThis(mapOf("tmdb" to "6"), "Bedrock", 2020))
        assertTrue(sought.isThis(emptyMap(), "kőszikla", 2020))
        assertFalse(sought.isThis(emptyMap(), "Bedrock", 2011))
    }

    @Test
    fun `players are asked for a title and its episodes`() {
        val asked = mutableListOf<String>()
        val web = FakeServer { call ->
            asked += call.path
            val found = """{"Items":[{"Id":"s1","Name":"Más név","ProviderIds":{"Tvdb":"20"}}]}"""
            when {
                call.query["ParentId"] == "s1" -> json("""{"Items":[{"ParentIndexNumber":1,"IndexNumber":1,"IndexNumberEnd":2},{"ParentIndexNumber":1,"IndexNumber":3,"LocationType":"Virtual"}]}""")
                call.query["AnyProviderIdEquals"] == "tvdb.20" -> json(found)
                "SearchTerm" in call.query || "AnyProviderIdEquals" in call.query -> json("""{"Items":[]}""")
                else -> json(found)
            }
        }
        val url = web.web.url("/").toString()
        val sought = Sought(true, "Name", "", 2020, "tt2", 0, 20)
        for (type in listOf(ServerType.EMBY, ServerType.JELLYFIN)) assertEquals(InPlayer(true, setOf(1 to 1, 1 to 2)), MediaServerClient(server(type, url)).look(sought))
        assertTrue(asked.any { it == "/emby/Items" } && asked.any { it == "/Items" })
        assertEquals(InPlayer(false), MediaServerClient(server(ServerType.EMBY, url)).look(sought.copy(tvdb = 21)))
    }

    @Test
    fun `the demo shows every kind of way`() {
        val servers = app.hussarr.demo.DemoServer.servers()
        fun of(type: ServerType) = servers.first { it.serverType == type }
        fun way(type: ServerType, id: Long): Journey {
            val tv = type == ServerType.SONARR
            val client = ArrClient(of(type))
            val item = client.item(id)
            val sought = Sought(tv, item.title, "", item.year, "", item.about.tmdbId, item.about.tvdbId)
            return journeyOf(
                JourneyFacts(
                    tv, item.title, library = of(type), item = item, episodes = if (tv) client.allEpisodes(id) else emptyList(), queue = client.queue().filter { it.mediaId == id },
                    history = client.historyOf(id).filter { it.mediaId == id }, bazarr = of(ServerType.BAZARR), subtitles = BazarrClient(of(ServerType.BAZARR)).missingOf(id, tv),
                    players = listOf(ServerType.JELLYFIN, ServerType.PLEX).map { PlayerFact(of(it), PlayerLibrary.of(of(it)).look(sought)) },
                ),
            )
        }
        // Another test may have taken it out of the queue already.
        if (ArrClient(of(ServerType.SONARR)).queue().any { it.mediaId == 6L }) assertEquals(Stage.IMPORT to Stand.STUCK, way(ServerType.SONARR, 6).at())
        assertEquals(Stage.DOWNLOAD to Stand.RUNNING, way(ServerType.SONARR, 3).at())
        assertEquals(Stage.RELEASE to Stand.STUCK, way(ServerType.RADARR, 4).at())
        assertNull(way(ServerType.RADARR, 2).at())
        assertEquals(Stage.PLAYER to Stand.STUCK, way(ServerType.RADARR, 10).at())
        MediaServerClient(of(ServerType.JELLYFIN)).scan()
        PlexClient(of(ServerType.PLEX)).scan()
        assertNull(way(ServerType.RADARR, 10).at())
        // An approved request comes into the library.
        val seerr = SeerrClient(of(ServerType.SEERR))
        seerr.all().firstOrNull { it.tv && it.state == RequestState.PENDING }?.let { r ->
            assertNull(ArrClient(of(ServerType.SONARR)).byDatabaseId(r.tvdbId))
            seerr.decide(r, true)
            assertEquals(seerr.details(r).title, ArrClient(of(ServerType.SONARR)).byDatabaseId(r.tvdbId)?.title)
        }
    }
}
