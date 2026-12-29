package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType

enum class JobState { DOWNLOADING, SEEDING, STALLED, QUEUED, STOPPED, COMPLETED, CHECKING, ERROR, UNKNOWN }

/** A torrent or a usenet download. */
data class DownloadJob(
    val id: String,
    val name: String,
    val progress: Float,
    val state: JobState,
    val downSpeed: Long,
    val upSpeed: Long,
    val size: Long,
    val etaSeconds: Long,
) {
    val stopped: Boolean get() = state == JobState.STOPPED || state == JobState.COMPLETED
    val finished: Boolean get() = progress >= 1f
}

/** [up] is null for usenet, which does not upload. */
data class Speeds(val down: Long, val up: Long?)

data class Downloads(val jobs: List<DownloadJob>, val speeds: Speeds)

/** What the app needs from a program that downloads things. */
interface DownloadClient {
    fun downloads(): Downloads
    fun stop(id: String)
    fun start(id: String)
    fun delete(id: String, deleteFiles: Boolean)
    fun add(url: String)

    companion object {
        val TYPES = setOf(ServerType.QBITTORRENT, ServerType.SABNZBD)

        fun of(server: ServerConfig): DownloadClient =
            if (server.serverType == ServerType.SABNZBD) SabClient(server) else QbClient(server)
    }
}
