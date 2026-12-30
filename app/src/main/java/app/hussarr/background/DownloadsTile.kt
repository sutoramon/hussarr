package app.hussarr.background

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.net.DownloadClient
import app.hussarr.net.apiCall
import app.hussarr.ui.common.formatSpeed
import app.hussarr.widget.DownloadsWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A button in the phone's Quick Settings that stops all downloads, and starts them again. */
class DownloadsTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var looking: Job? = null
    private var working = false

    private var stopped: StoppedDownloads
        get() = StoppedStore(applicationContext).value
        set(value) {
            StoppedStore(applicationContext).value = value
        }

    private suspend fun servers(): List<ServerConfig> =
        ServerRepository.from(applicationContext).servers.first().filter { it.serverType in DownloadClient.TYPES }

    override fun onStartListening() {
        if (!working) look()
    }

    override fun onStopListening() {
        looking?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun look() {
        looking?.cancel()
        looking = scope.launch {
            val servers = servers()
            if (servers.isEmpty()) return@launch show(Tile.STATE_UNAVAILABLE, R.string.no_client_title)
            if (stopped.jobs.isNotEmpty()) return@launch show(Tile.STATE_INACTIVE, R.string.tile_stopped)
            show(Tile.STATE_ACTIVE, null)
            val found = servers.mapNotNull { s -> apiCall { DownloadClient.of(s).downloads() }.getOrNull() }
            if (found.isEmpty()) show(Tile.STATE_UNAVAILABLE, R.string.not_reachable) else show(Tile.STATE_ACTIVE, null, "↓ ${formatSpeed(found.sumOf { it.speeds.down })}")
        }
    }

    // On a locked phone, the screen has to be unlocked first.
    override fun onClick() = unlockAndRun {
        if (working) return@unlockAndRun
        working = true
        looking?.cancel()
        scope.launch {
            val before = stopped
            show(if (before.jobs.isEmpty()) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE, R.string.tile_working)
            val result = runCatching { switchDownloads(servers(), before) }.onSuccess { stopped = it }
            working = false
            if (result.isSuccess && DownloadsWidget().exists(applicationContext)) WatchWorker.runNow(applicationContext)
            if (result.isFailure) show(Tile.STATE_UNAVAILABLE, R.string.not_reachable) else look()
        }
    }

    private fun show(state: Int, text: Int?, detail: String = text?.let { applicationContext.getString(it) }.orEmpty()) {
        // Missing once the tile was closed.
        val tile = qsTile ?: return
        tile.state = state
        tile.label = applicationContext.getString(R.string.nav_downloads)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = detail
        tile.contentDescription = listOf(tile.label, detail).joinToString(" ")
        tile.updateTile()
    }
}
