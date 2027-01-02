package app.hussarr

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.demo.DemoPage
import app.hussarr.demo.DemoPictures
import app.hussarr.demo.DemoServer
import app.hussarr.net.AlbumChoice
import app.hussarr.net.ArrClient
import app.hussarr.net.BazarrClient
import app.hussarr.net.ContainerAction
import app.hussarr.net.DnsFilterClient
import app.hussarr.net.GuestAction
import app.hussarr.net.HealthClient
import app.hussarr.net.HomeAssistantClient
import app.hussarr.net.ImmichClient
import app.hussarr.net.JobState
import app.hussarr.net.KumaClient
import app.hussarr.net.LabelKind
import app.hussarr.net.MediaServerClient
import app.hussarr.net.MonitorState
import app.hussarr.net.MusicClient
import app.hussarr.net.PaperFile
import app.hussarr.net.PaperFilter
import app.hussarr.net.PaperTask
import app.hussarr.net.PaperUpload
import app.hussarr.net.PaperlessClient
import app.hussarr.net.ParityAction
import app.hussarr.net.ParityState
import app.hussarr.net.PhoneNetwork
import app.hussarr.net.PhotoFilter
import app.hussarr.net.PhotoScope
import app.hussarr.net.PhotoSize
import app.hussarr.net.PhotoSuggestion
import app.hussarr.net.PhotoUpload
import app.hussarr.net.ProwlarrClient
import app.hussarr.net.ProxmoxClient
import app.hussarr.net.QbClient
import app.hussarr.net.QueueState
import app.hussarr.net.RunState
import app.hussarr.net.SeerrClient
import app.hussarr.net.ServiceFinder
import app.hussarr.net.ServiceInfo
import app.hussarr.net.UnraidClient
import app.hussarr.net.VmAction
import app.hussarr.net.probe
import app.hussarr.ui.dashboard.DashboardUiState
import app.hussarr.ui.problems.Fix
import app.hussarr.ui.problems.Problem
import app.hussarr.ui.problems.findProblems
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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
        val months = c.months()
        assertEquals(c.counts().run { images + videos }, months.sumOf { it.count })
        assertEquals(months[3].count, c.photos(months[3]).size)
        val album = c.albums().first()
        assertEquals(album.count, c.months(PhotoScope(albumId = album.id)).sumOf { it.count })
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

        val photo = c.photos(months[0]).first()
        assertTrue(c.details(photo.id).exposure.isNotEmpty())
        assertTrue(c.image(photo.id, PhotoSize.THUMBNAIL).isNotEmpty() && c.image("1", PhotoSize.FACE).isNotEmpty())
        assertTrue(c.users().isNotEmpty() && c.queues().isNotEmpty() && ImmichClient.missing(c.permissions()).isEmpty())
    }

    @Test
    fun `photos can be changed`() {
        val c = ImmichClient(server(ServerType.IMMICH))
        val trash = PhotoScope(trash = true)
        val archive = PhotoScope(archive = true)
        fun total(scope: PhotoScope = PhotoScope()) = c.months(scope).sumOf { it.count }
        assertTrue(c.rights().run { edit && this.trash && upload && createAlbum && renamePerson && mergePeople })
        assertTrue(total(trash) > 0 && total(archive) > 0)

        val before = total()
        val photo = c.photos(c.months()[0]).last()
        val ids = listOf(photo.id)
        c.setFavorite(ids, !photo.favorite)
        assertEquals(!photo.favorite, c.photos(c.months()[0]).last().favorite)
        c.moveToTrash(ids)
        assertEquals(before - 1, total())
        assertTrue(c.months(trash).flatMap { c.photos(it, trash) }.any { it.id == photo.id })
        c.restore(ids)
        c.setArchived(ids, true)
        assertEquals(before - 1, total())
        c.setArchived(ids, false)
        assertEquals(before, total())

        c.setDescription(photo.id, "First snow")
        assertEquals("First snow", c.details(photo.id).description)
        val place = c.places("ble").single()
        c.setPlace(ids, place)
        assertTrue(c.details(photo.id).place.startsWith(place.name))
        val at = LocalDateTime.of(2020, 2, 3, 4, 5)
        c.setDate(photo.id, at, c.details(photo.id).zone!!)
        assertTrue(c.photos(c.months().first { it.key == "2020-02-01" }).any { it.id == photo.id && it.takenAt == at })

        val album = c.createAlbum("New", ids)
        assertEquals(1, c.albums().single { it.id == album }.count)
        assertEquals(0, c.removeFromAlbum(album, ids))
        assertEquals("" to 0, c.albums().single { it.id == album }.run { coverId to count })
        c.renameAlbum(album, "Newer")
        assertTrue(c.albums().any { it.name == "Newer" })
        c.deleteAlbum(album)
        assertTrue(c.albums().none { it.id == album })

        val sent = c.upload(PhotoUpload("snow.jpg", "image/jpeg", 4, "00", Instant.now()) { "jpeg".byteInputStream() })
        assertEquals("snow.jpg", c.details(sent.id).fileName)
        c.addToAlbum("0", listOf(sent.id))
        assertEquals(sent.id, c.albums().single { it.id == "0" }.coverId)

        val stranger = c.people().single { it.name.isBlank() }
        val anna = c.people().first { it.name == "Anna" }
        val hers = c.count(PhotoFilter(person = anna))!!
        c.mergePeople(stranger.id, anna.id)
        assertTrue(c.people().none { it.id == anna.id })
        assertEquals("Anna", c.people().single { it.id == stranger.id }.name)
        assertTrue(c.count(PhotoFilter(person = stranger))!! > hers)
        c.renamePerson(stranger.id, "Anne")
        assertEquals("Anne", c.people().single { it.id == stranger.id }.name)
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

        assertEquals(true, c.rights()?.add)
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

    @Test
    fun `the new services have content and answer to their buttons`() {
        val music = MusicClient(server(ServerType.LIDARR))
        val artist = music.artists().first { it.missing }
        val album = music.albums(artist.id).first()
        music.setAlbumMonitored(album.id, false)
        assertFalse(music.albums(artist.id).first().monitored)
        val new = music.lookup("abc").first()
        val options = music.options()
        val id = music.add(new, options.quality.first().id, options.metadata.first().id, options.folders.first().path, AlbumChoice.ALL, true)
        assertTrue(music.artists().any { it.id == id } && music.albums(id).isNotEmpty())
        music.search(id)
        music.delete(id, true)
        assertTrue(music.artists().none { it.id == id })

        val home = HomeAssistantClient(server(ServerType.HOME_ASSISTANT))
        val lamp = home.entities().first { it.domain == "light" && !it.isOn }
        home.setOn(lamp, true)
        assertTrue(home.entity(lamp.id).isOn && lamp.area.isNotBlank())
        val thermostat = home.entities().first { it.domain == "climate" }
        home.setTarget(thermostat, 19.0)
        assertEquals(19.0, home.entity(thermostat.id).target)

        val monitors = KumaClient(server(ServerType.UPTIME_KUMA)).monitors()
        assertEquals(MonitorState.DOWN, monitors.first().state)

        val proxmox = ProxmoxClient(server(ServerType.PROXMOX))
        val off = proxmox.cluster().guests.first { it.running == false }
        proxmox.run(off, GuestAction.START)
        assertEquals(true, proxmox.cluster().guests.first { it.id == off.id }.running)
        proxmox.run(off, GuestAction.SHUTDOWN)
        assertEquals(false, proxmox.cluster().guests.first { it.id == off.id }.running)

        // The search of the demo offers one that is not there yet, and it can be signed in to.
        val offered = DemoServer.finds().filterNot { ServiceFinder.isKnown(it, DemoServer.servers()) }.single()
        assertEquals("10.11.2", MediaServerClient(ServerConfig(type = offered.type.name, name = "", baseUrl = offered.url, apiKey = "x")).version())

        val dns = DnsFilterClient.of(server(ServerType.ADGUARD))
        dns.setEnabled(false, 300)
        assertTrue(dns.status().run { !enabled && resumesIn!! in 290..300 && topBlocked.isNotEmpty() })
        dns.setEnabled(true)
        assertTrue(dns.status().enabled)
    }

    @Test
    fun `the demo has problems that can be solved`() {
        val servers = DemoServer.servers().mapIndexed { i, s -> s.copy(id = i + 1L) }
        fun of(type: ServerType) = servers.first { it.serverType == type }
        val unraid = of(ServerType.UNRAID)
        fun look(): List<Problem> {
            val client = UnraidClient(unraid)
            return findProblems(
                DashboardUiState(
                    servers, status = servers.associate { it.id to Result.success(ServiceInfo.Online) },
                    problems = servers.filter { it.serverType in ArrClient.TYPES }.associate { s -> s.id to ArrClient(s).queue().filter { it.state == QueueState.PROBLEM } },
                    health = servers.filter { it.serverType in HealthClient.TYPES }.associate { it.id to HealthClient(it).issues() },
                    notices = mapOf(unraid.id to client.notices()), containers = mapOf(unraid.id to client.containers()),
                    monitors = mapOf(of(ServerType.UPTIME_KUMA).id to KumaClient(of(ServerType.UPTIME_KUMA)).monitors()),
                ),
                PhoneNetwork.State(),
            )
        }
        fun List<Problem>.kinds() = map { it.key.substringBefore('/') }.toSet()
        val before = look()
        // Another test may have read the notification already.
        assertEquals(setOf("health", "stuck", "monitor", "crash"), before.kinds() - "notice")
        before.flatMap { it.fixes }.forEach { fix ->
            when (fix) {
                is Fix.StartContainer -> UnraidClient(fix.unraid).run(ContainerAction.START, fix.container.id)
                is Fix.Archive -> fix.notices.forEach(UnraidClient(fix.unraid)::archive)
                else -> Unit
            }
        }
        assertEquals(setOf("health", "stuck", "monitor"), look().kinds())
    }
}
