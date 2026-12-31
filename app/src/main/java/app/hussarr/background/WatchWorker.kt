package app.hussarr.background

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.data.SettingsStore
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.DownloadClient
import app.hussarr.net.JobState
import app.hussarr.net.KumaClient
import app.hussarr.net.MonitorState
import app.hussarr.net.ProxmoxClient
import app.hussarr.net.QbClient
import app.hussarr.net.QueueState
import app.hussarr.net.SabClient
import app.hussarr.net.UnraidClient
import app.hussarr.net.UnraidNotice
import app.hussarr.net.apiCall
import app.hussarr.net.probe
import app.hussarr.ui.Destination
import app.hussarr.ui.common.formatEta
import app.hussarr.ui.common.formatSpeed
import app.hussarr.ui.common.icon
import app.hussarr.ui.destination
import app.hussarr.widget.BaseWidget
import app.hussarr.widget.DownloadsWidget
import app.hussarr.widget.HomeWidget
import app.hussarr.widget.ListWidget
import app.hussarr.widget.ServersWidget
import app.hussarr.widget.UpcomingWidget
import app.hussarr.widget.WidgetRows
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Looks at the servers every now and then, for notifications and the home screen widget. */
class WatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val all = ServerRepository.from(applicationContext).servers.first()
        val context = applicationContext
        if (context.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null) {
            // Without any network, servers are not down; the widgets only say that nothing is new.
            BaseWidget.ALL.filterIsInstance<ListWidget>().filter { it.exists(context) }.forEach { w ->
                w.content(context)?.let { w.show(context, it.copy(status = say(R.string.widget_failed, emptyArray()))) }
            }
            HomeWidget().refresh(context)
            return Result.success()
        }
        coroutineScope {
            if (UpcomingWidget().exists(context)) launch { episodeRows(all)?.let { UpcomingWidget().show(context, it) } }
            if (ServersWidget().exists(context)) launch { ServersWidget().show(context, serverRows(all)) }
            if (DownloadsWidget().exists(context)) launch { downloadRows(all)?.let { DownloadsWidget().show(context, it) } }
            launch { HomeWidget().refresh(context) }
        }
        val servers = all.filter { !it.isDemo }
        if (servers.isEmpty() || inputData.getBoolean(WIDGETS, false)) return Result.success()

        val settings = SettingsStore.get(applicationContext).settings.value
        if (settings.notifies) {
            val prefs = applicationContext.getSharedPreferences("watch", Context.MODE_PRIVATE)
            val before = prefs.getString("memory", null)?.let(Memory::fromJson)
            val (alerts, memory) = watch(before, look(servers))
            prefs.edit().putString("memory", memory.toJson()).apply()
            Notifier(applicationContext).show(alerts, settings)
        }
        return Result.success()
    }

    private suspend fun look(servers: List<ServerConfig>): Observation = coroutineScope {
        servers.map { s -> async { lookAt(s) } }.awaitAll().reduce { a, b ->
            Observation(
                a.servers + b.servers, a.imports + b.imports, a.downloads + b.downloads, a.managedIds + b.managedIds, a.stuck + b.stuck,
                a.troubles + b.troubles, a.fine + b.fine, a.queues + b.queues,
            )
        }
    }

    private suspend fun lookAt(s: ServerConfig): Observation {
        val error = probe(s).exceptionOrNull()
        // A server that answers with an error is not down.
        val reachable = error !is ApiException.Unreachable && error !is ApiException.Timeout
        val base = Observation(mapOf(s.id to (s.displayName to reachable)))
        if (error != null) return base
        return apiCall {
            when (s.serverType) {
                in ArrClient.TYPES -> {
                    val client = ArrClient(s)
                    val history = client.history()
                    val queue = client.queue()
                    base.copy(
                        queues = setOf(s.id),
                        imports = history.filter { it.event in IMPORTED || it.event == "downloadFailed" }.map {
                            val at = runCatching { Instant.parse(it.instant).epochSecond }.getOrDefault(0)
                            Ended(s.id, it.downloadId, it.title, at, failed = it.event == "downloadFailed")
                        },
                        managedIds = (history.map { it.downloadId } + queue.map { it.downloadId }).filter { it.isNotBlank() }.toSet(),
                        stuck = queue.filter { it.state == QueueState.PROBLEM }.map {
                            Stuck("${s.id}/${it.id}", it.name, it.messages.firstOrNull().orEmpty())
                        },
                    )
                }
                ServerType.QBITTORRENT -> base.copy(downloads = QbClient(s).finished().map { Ended(s.id, it.id, it.name, it.completedAt, false) })
                ServerType.SABNZBD ->
                    base.copy(downloads = SabClient(s).finished(30).map { Ended(s.id, it.id, it.name, it.completedAt, it.failed) })
                ServerType.UPTIME_KUMA -> {
                    val monitors = KumaClient(s).monitors()
                    base.copy(
                        troubles = mapOf(s.id to monitors.filter { it.state == MonitorState.DOWN }.map { Trouble(it.id, it.name, say(R.string.monitor_down, emptyArray()), ends = true) }),
                        fine = mapOf(s.id to monitors.filter { it.state == MonitorState.UP }.map { it.id }.toSet()),
                    )
                }
                ServerType.PROXMOX -> {
                    val nodes = ProxmoxClient(s).cluster().nodes
                    base.copy(
                        troubles = mapOf(s.id to nodes.filter { it.online == false }.map { Trouble(it.name, it.name, say(R.string.not_reachable, emptyArray()), ends = true) }),
                        fine = mapOf(s.id to nodes.filter { it.online == true }.map { it.name }.toSet()),
                    )
                }
                ServerType.UNRAID -> base.copy(troubles = mapOf(s.id to troubles(UnraidClient(s))))
                else -> base
            }
        }.getOrDefault(base)
    }

    /** Unraid's own warnings cover disks, temperatures, parity and backups; without a right to read them, the disks remain. */
    private fun troubles(client: UnraidClient): List<Trouble> = try {
        client.notices().filter { it.severity != UnraidNotice.Severity.INFO }.map { Trouble(it.id, it.title, it.text) }
    } catch (_: ApiException.Forbidden) {
        client.array().disks.filter { !it.healthy }.map { Trouble("${it.name}/${it.status}/${it.errors}", it.name, it.status) }
    }

    private fun say(text: Int, values: Array<out Any>) = applicationContext.getString(text, *values)

    private suspend fun serverRows(servers: List<ServerConfig>): WidgetRows = coroutineScope {
        val rows = servers.map { s ->
            async {
                val error = probe(s).exceptionOrNull()
                val value = when {
                    error is ApiException.Unreachable || error is ApiException.Timeout -> say(R.string.not_reachable, emptyArray())
                    error != null -> say(R.string.widget_error, emptyArray())
                    s.serverType == ServerType.UNRAID -> apiCall { UnraidClient(s).storage() }.getOrNull()?.let { "${(it.usedFraction * 100).toInt()}%" }
                    else -> null
                }
                val page = if (error != null) Destination.HOME else s.serverType.destination ?: Destination.HOME
                WidgetRows.Row(s.displayName, value ?: say(R.string.online, emptyArray()), s.serverType.icon, bad = error != null, page = page.name)
            }
        }.awaitAll()
        // What needs attention must not be below the edge.
        WidgetRows(rows.sortedBy { !it.bad }, "${say(R.string.widget_reachable, arrayOf(rows.count { !it.bad }, rows.size))} · ${WidgetRows.now()}")
    }

    /** When no client could be reached, the widget keeps its lines and says so. */
    private suspend fun downloadRows(servers: List<ServerConfig>): WidgetRows? {
        val clients = servers.filter { it.serverType in DownloadClient.TYPES }
        val found = clients.mapNotNull { s -> apiCall { DownloadClient.of(s).downloads() }.getOrNull() }
        if (found.isEmpty() && clients.isNotEmpty()) return DownloadsWidget().content(applicationContext)?.copy(status = say(R.string.widget_failed, emptyArray()))
        val jobs = found.flatMap { it.jobs }.filter { !it.finished }.sortedWith(compareBy({ it.stopped }, { -it.downSpeed }))
        val rows = jobs.take(30).map { j ->
            val speed = if (j.stopped) say(R.string.widget_all_stopped, emptyArray()) else if (j.downSpeed > 0) formatSpeed(j.downSpeed) else null
            val detail = listOfNotNull("${(j.progress * 100).toInt()}%", speed, if (j.stopped) null else formatEta(j.etaSeconds, ::say))
            WidgetRows.Row(j.name, detail.joinToString(" · "), bad = j.state == JobState.ERROR, progress = (j.progress * 1000).toInt(), page = Destination.DOWNLOADS.name)
        }
        val speed = found.sumOf { it.speeds.down }
        val stopped = StoppedStore(applicationContext).value.jobs.isNotEmpty()
        val state = if (stopped) say(R.string.widget_all_stopped, emptyArray()) else if (speed > 0) "↓ ${formatSpeed(speed)}" else null
        return WidgetRows(rows, listOfNotNull(state, WidgetRows.now()).joinToString(" · "))
    }

    private suspend fun episodeRows(servers: List<ServerConfig>): WidgetRows? {
        val today = LocalDate.now()
        val calendars = servers.filter { it.serverType == ServerType.SONARR }.map { s -> apiCall { ArrClient(s).calendar(today, today.plusDays(7)) } }
        if (calendars.isNotEmpty() && calendars.all { it.isFailure }) return UpcomingWidget().content(applicationContext)?.copy(status = say(R.string.widget_failed, emptyArray()))
        return WidgetRows.of(calendars.flatMap { it.getOrDefault(emptyList()) }, Destination.SERIES.name, WidgetRows.now())
    }

    companion object {
        private const val PERIODIC = "watch"
        private const val WIDGETS = "widgets"
        private val IMPORTED = setOf("downloadFolderImported", "movieFolderImported", "downloadImported")
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Starts or stops the background work, depending on whether anything needs it. */
        fun sync(context: Context) {
            val needed = SettingsStore.get(context).settings.value.notifies || hasWidgets(context)
            val manager = WorkManager.getInstance(context)
            if (needed) {
                val work = PeriodicWorkRequestBuilder<WatchWorker>(15, TimeUnit.MINUTES).setConstraints(online).build()
                manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, work)
            } else {
                manager.cancelUniqueWork(PERIODIC)
            }
        }

        private fun hasWidgets(context: Context) = BaseWidget.ALL.any { it.exists(context) }

        /** After the app was used, which may have changed what the widgets show. */
        fun refreshWidgets(context: Context) {
            if (hasWidgets(context)) runNow(context)
        }

        /**
         * Only for the widgets; notifications keep their own rhythm. Has no condition, because for Android
         * a home network without the internet is no connection.
         */
        fun runNow(context: Context) {
            val work = OneTimeWorkRequestBuilder<WatchWorker>().setInputData(workDataOf(WIDGETS to true)).build()
            WorkManager.getInstance(context).enqueueUniqueWork("watch-now", ExistingWorkPolicy.REPLACE, work)
        }
    }
}
