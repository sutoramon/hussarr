package app.hussarr.background

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.data.SettingsStore
import app.hussarr.net.ApiException
import app.hussarr.net.ArrClient
import app.hussarr.net.ArrEpisode
import app.hussarr.net.DownloadClient
import app.hussarr.net.QbClient
import app.hussarr.net.QueueState
import app.hussarr.net.SabClient
import app.hussarr.net.apiCall
import app.hussarr.net.probe
import app.hussarr.widget.UpcomingWidget
import app.hussarr.widget.WidgetContent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Looks at the servers every now and then, for notifications and the home screen widget. */
class WatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val servers = ServerRepository.from(applicationContext).servers.first().filter { !it.isDemo }
        if (servers.isEmpty()) return Result.success()
        if (UpcomingWidget.exists(applicationContext)) updateWidget(servers)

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
                ServerType.SONARR, ServerType.RADARR -> {
                    val client = ArrClient(s)
                    val history = client.history()
                    val queue = client.queue()
                    base.copy(
                        imports = history.filter { it.event in IMPORTED || it.event == "downloadFailed" }.map {
                            val at = runCatching { Instant.parse(it.instant).epochSecond }.getOrDefault(0)
                            Ended(s.id, it.downloadId, it.title, at, failed = it.event == "downloadFailed")
                        },
                        managedIds = (history.map { it.downloadId } + queue.map { it.downloadId }).filter { it.isNotBlank() }.toSet(),
                        stuck = queue.filter { it.state == QueueState.PROBLEM }.map {
                            Stuck("${s.id}/${it.id}", it.media.ifBlank { it.title }, it.messages.firstOrNull().orEmpty())
                        },
                    )
                }
                ServerType.QBITTORRENT -> base.copy(downloads = QbClient(s).finished().map { Ended(s.id, it.id, it.name, it.completedAt, false) })
                ServerType.SABNZBD ->
                    base.copy(downloads = SabClient(s).finished(30).map { Ended(s.id, it.id, it.name, it.completedAt, it.failed) })
                else -> base
            }
        }.getOrDefault(base)
    }

    private suspend fun updateWidget(servers: List<ServerConfig>) {
        val today = LocalDate.now()
        val calendars = servers.filter { it.serverType == ServerType.SONARR }
            .map { s -> apiCall { ArrClient(s).calendar(today, today.plusDays(7)) } }
        val speeds = servers.filter { it.serverType in DownloadClient.TYPES }
            .mapNotNull { s -> apiCall { DownloadClient.of(s).downloads() }.getOrNull() }
        // Keep what the widget shows when no server could be reached.
        if (calendars.isNotEmpty() && calendars.all { it.isFailure }) return
        val episodes: List<ArrEpisode> = calendars.flatMap { it.getOrDefault(emptyList()) }
        UpcomingWidget.show(applicationContext, WidgetContent.of(episodes, speeds.sumOf { it.speeds.down }))
    }

    companion object {
        private const val PERIODIC = "watch"
        private val IMPORTED = setOf("downloadFolderImported", "movieFolderImported")
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Starts or stops the background work, depending on whether anything needs it. */
        fun sync(context: Context) {
            val needed = SettingsStore.get(context).settings.value.notifies || UpcomingWidget.exists(context)
            val manager = WorkManager.getInstance(context)
            if (needed) {
                val work = PeriodicWorkRequestBuilder<WatchWorker>(15, TimeUnit.MINUTES).setConstraints(online).build()
                manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, work)
            } else {
                manager.cancelUniqueWork(PERIODIC)
            }
        }

        fun runNow(context: Context) {
            val work = OneTimeWorkRequestBuilder<WatchWorker>().setConstraints(online).build()
            WorkManager.getInstance(context).enqueueUniqueWork("watch-now", ExistingWorkPolicy.REPLACE, work)
        }
    }
}
