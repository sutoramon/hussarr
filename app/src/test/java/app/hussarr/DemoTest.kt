package app.hussarr

import app.hussarr.data.ServerType
import app.hussarr.demo.DemoPage
import app.hussarr.demo.DemoPictures
import app.hussarr.demo.DemoServer
import app.hussarr.net.ArrClient
import app.hussarr.net.BazarrClient
import app.hussarr.net.ContainerAction
import app.hussarr.net.ImmichClient
import app.hussarr.net.JobState
import app.hussarr.net.LabelKind
import app.hussarr.net.MediaServerClient
import app.hussarr.net.ParityAction
import app.hussarr.net.ParityState
import app.hussarr.net.PaperFile
import app.hussarr.net.PaperFilter
import app.hussarr.net.PaperTask
import app.hussarr.net.PaperUpload
import app.hussarr.net.PaperlessClient
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PhotoSize
import app.hussarr.net.PhotoSuggestion
import app.hussarr.net.ProwlarrClient
import app.hussarr.net.QbClient
import app.hussarr.net.QueueState
import app.hussarr.net.RunState
import app.hussarr.net.SeerrClient
import app.hussarr.net.UnraidClient
import app.hussarr.net.VmAction
import app.hussarr.net.probe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** The demo answers the real clients, so this also shows that every page of it has something on it. */
class DemoTest {
    private fun server(type: ServerType) = DemoServer.servers().single { it.serverType == type }

    @Before
    fun pictures() {
        DemoServer.media = object : DemoPictures {
            override fun landscape(seed: Int, width: Int, height: Int) = "$width x $height".toByteArray()
            override fun face(seed: Int) = "face".toByteArray()
            override fun video() = "video".toByteArray()
            override fun paper(page: DemoPage) = page.heading.toByteArray()
            override fun pdf(pages: List<DemoPage>) = "%PDF ${pages.size}".toByteArray()
        }
    }

    @Test
    fun `every service is reachable`() = runBlocking {
        DemoServer.servers().forEach { s -> assertTrue("${s.type}: ${probe(s).exceptionOrNull()}", s.isDemo && probe(s).isSuccess) }
    }

    @Test
    fun `libraries can be browsed and changed`() {
        for (type in listOf(ServerType.SONARR, ServerType.RADARR)) {
            val c = ArrClient(server(type))
            val first = c.list().first()
            assertTrue(first.poster.isNotBlank() && first.about.genres.isNotEmpty() && first.sizeOnDisk > 0)
            c.setMonitored(first.id, !first.monitored)
            assertEquals(!first.monitored, c.list().first { it.id == first.id }.monitored)
            val found = c.lookup("a").first { it.libraryId == null }
            val id = c.add(found, 1, c.rootFolders().first().path, app.hussarr.net.MonitorChoice.ALL, true)
            assertTrue(c.list().any { it.id == id && it.title == found.item.title })
            c.deleteTitle(id, true)
            assertTrue(c.list().none { it.id == id })
            assertTrue(c.history().isNotEmpty() && c.historyOf(1).isNotEmpty() && c.qualityProfiles().size == 2)
            c.grab(c.movieReleases(1).first())
            c.automaticSearch(1)
            c.rescan(1)
        }
        val sonarr = ArrClient(server(ServerType.SONARR))
        val episodes = sonarr.episodes(1, 3)
        assertTrue(episodes.any { it.hasFile && it.file != null } && episodes.any { !it.hasFile })
        sonarr.setEpisodeMonitored(episodes[0].id, false)
        assertFalse(sonarr.episodes(1, 3)[0].monitored)
        assertTrue(sonarr.calendar(LocalDate.now(), LocalDate.now().plusDays(7)).isNotEmpty())
        val stuck = sonarr.queue().single { it.state == QueueState.PROBLEM }
        sonarr.removeFromQueue(stuck.id, true)
        assertTrue(sonarr.queue().none { it.id == stuck.id })
        assertTrue(ArrClient(server(ServerType.RADARR)).cast(1).isNotEmpty())
    }

    @Test
    fun `downloads can be controlled`() {
        val c = QbClient(server(ServerType.QBITTORRENT))
        val running = c.torrents().first { it.state == JobState.DOWNLOADING }
        c.stop(running.id)
        assertEquals(JobState.STOPPED, c.torrents().first { it.id == running.id }.state)
        c.start(running.id)
        assertEquals(JobState.DOWNLOADING, c.torrents().first { it.id == running.id }.state)
        val before = c.torrents().size
        c.add(ProwlarrClient(server(ServerType.PROWLARR)).search("linux").first().link)
        assertEquals(before + 1, c.torrents().size)
        c.delete(c.torrents().last().id, true)
        assertEquals(before, c.torrents().size)
    }

    @Test
    fun `photos can be browsed, filtered and found`() {
        val c = ImmichClient(server(ServerType.IMMICH))
        val months = c.months(null)
        assertEquals(c.counts().run { images + videos }, months.sumOf { it.count })
        assertEquals(months[3].count, c.photos(months[3], null).size)
        val album = c.albums().first()
        assertEquals(album.count, c.months(album.id).sumOf { it.count })
        assertTrue(c.memories(LocalDate.now()).size >= 3)
        assertTrue(c.search(PhotoFilter(text = "lake")).photos.isNotEmpty())

        val videos = PhotoFilter(videos = true, favorites = true)
        assertTrue(c.search(videos).photos.all { it.isVideo && it.favorite })
        assertEquals(c.count(videos), c.search(videos).photos.size)
        assertTrue(c.count(PhotoFilter(person = c.people().first()))!! > 0)
        val country = c.suggestions(PhotoSuggestion.COUNTRY).first()
        assertTrue(c.search(PhotoFilter(country = country, city = c.suggestions(PhotoSuggestion.CITY, country).first())).photos.isNotEmpty())
        val year = LocalDate.now().year - 1
        val inYear = PhotoFilter(from = LocalDate.of(year, 1, 1), to = LocalDate.of(year, 12, 31))
        assertTrue(c.search(inYear).photos.all { it.takenAt!!.year == year })

        // All pages together are the whole result.
        val all = PhotoFilter(videos = false)
        val ids = mutableListOf<String>()
        var cursor: String? = null
        do {
            val page = c.search(all, cursor)
            ids += page.photos.map { it.id }
            cursor = page.next
        } while (cursor != null)
        assertEquals(c.count(all), ids.toSet().size)

        val photo = c.photos(months[0], null).first()
        assertTrue(c.details(photo.id).exposure.isNotEmpty())
        assertTrue(c.image(photo.id, PhotoSize.THUMBNAIL).isNotEmpty() && c.image("1", PhotoSize.FACE).isNotEmpty())
        assertTrue(c.users().isNotEmpty() && c.queues().isNotEmpty() && ImmichClient.missing(c.permissions()).isEmpty())
    }

    @Test
    fun `documents can be browsed, filtered and opened`() {
        val c = PaperlessClient(server(ServerType.PAPERLESS))
        val stats = c.stats()
        val first = c.search(PaperFilter())
        assertEquals(stats.total, first.total)
        assertEquals(stats.total, (first.documents + c.search(PaperFilter(), first.next!!).documents).map { it.id }.toSet().size)
        assertEquals(stats.inbox, c.search(PaperFilter(inbox = true)).total)
        LabelKind.entries.forEach { kind ->
            c.labels(kind).forEach { l -> assertTrue("${l.name} is used", c.search(PaperFilter().with(kind, l.id)).total in 1 until stats.total) }
        }
        val word = first.documents.first().title.substringBefore(' ')
        assertTrue(c.search(PaperFilter(word)).total in 1 until stats.total)
        assertEquals(0, c.search(PaperFilter("zzz")).total)
        val long = first.documents.first { it.pages > 1 }
        assertEquals("%PDF ${long.pages}", String((c.file(long.id) as PaperFile.Pdf).bytes))
        assertTrue(c.thumbnail(long.id).isNotEmpty())

        assertEquals(true, c.canUpload())
        val task = c.upload(PaperUpload("a.pdf", "application/pdf", 4, "Brand new", correspondent = 2, tags = setOf(3)) { "%PDF".byteInputStream() })
        assertEquals(PaperTask.Done, c.task(task))
        val added = c.search(PaperFilter()).documents.first()
        assertEquals("Brand new" to 2L, added.title to added.correspondent)
        assertTrue(3L in added.tags && c.stats().total == stats.total + 1)
    }

    @Test
    fun `the server page is complete and answers to its buttons`() {
        val c = UnraidClient(server(ServerType.UNRAID))
        assertTrue(c.array().run { started && disks.size == 5 && storage.totalBytes > 0 })
        assertTrue(c.system().hostname.isNotBlank() && c.load().network != null && c.ups().isNotEmpty() && c.shares().isNotEmpty())
        val box = c.containers().first { it.state == RunState.RUNNING }
        c.run(ContainerAction.STOP, box.id)
        assertEquals(RunState.STOPPED, c.containers().first { it.id == box.id }.state)
        c.run(ContainerAction.START, box.id)
        c.run(ContainerAction.PAUSE, box.id)
        assertEquals(RunState.PAUSED, c.containers().first { it.id == box.id }.state)
        c.run(ContainerAction.RESUME, box.id)
        assertEquals(RunState.RUNNING, c.containers().first { it.id == box.id }.state)
        c.run(VmAction.START, "2")
        assertEquals(RunState.RUNNING, c.vms().first { it.id == "2" }.state)
        c.run(ParityAction.PAUSE)
        assertEquals(ParityState.PAUSED, c.array().parity?.state)
        c.setArrayStarted(false)
        assertFalse(c.array().started)
        c.setArrayStarted(true)
        assertTrue(c.containerLog(box.id).isNotEmpty())
        c.archive(c.notices().single())
        assertTrue(c.notices().isEmpty())
    }

    @Test
    fun `the smaller services have content`() {
        assertEquals(1, MediaServerClient(server(ServerType.JELLYFIN)).playing().size)
        val seerr = SeerrClient(server(ServerType.SEERR))
        val request = seerr.pending().first()
        assertTrue(seerr.details(request).title.isNotBlank())
        seerr.decide(request, true)
        assertTrue(seerr.pending().none { it.id == request.id })
        val bazarr = BazarrClient(server(ServerType.BAZARR))
        bazarr.missing().forEach { bazarr.download(it, it.languages.first()) }
    }
}
