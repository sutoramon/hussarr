package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType

/** What a reachable server says about itself. */
sealed interface ServiceInfo {
    data object Online : ServiceInfo
    data class Version(val version: String) : ServiceInfo
    data class Transfer(val speeds: Speeds) : ServiceInfo
    data class ArrayState(val state: String) : ServiceInfo
}

/** Checks that a server is reachable and accepts the credentials. */
suspend fun probe(server: ServerConfig): Result<ServiceInfo> = apiCall {
    when (server.serverType) {
        ServerType.SONARR, ServerType.RADARR -> versionOf(ArrClient(server).version())
        ServerType.JACKETT -> {
            JackettClient(server).check()
            ServiceInfo.Online
        }
        ServerType.PROWLARR -> versionOf(ProwlarrClient(server).version())
        ServerType.IMMICH -> versionOf(ImmichClient(server).version())
        ServerType.PAPERLESS -> versionOf(PaperlessClient(server).version())
        ServerType.BAZARR -> versionOf(BazarrClient(server).version())
        ServerType.SEERR -> versionOf(SeerrClient(server).version())
        ServerType.SABNZBD -> versionOf(SabClient(server).version())
        ServerType.EMBY, ServerType.JELLYFIN -> versionOf(MediaServerClient(server).version())
        ServerType.PLEX -> versionOf(PlexClient(server).version())
        ServerType.UNRAID -> ServiceInfo.ArrayState(UnraidClient(server).arrayState())
        ServerType.LIDARR -> versionOf(MusicClient(server).version())
        ServerType.HOME_ASSISTANT -> versionOf(HomeAssistantClient(server).version())
        ServerType.UPTIME_KUMA -> {
            KumaClient(server).check()
            ServiceInfo.Online
        }
        ServerType.ADGUARD, ServerType.PIHOLE -> versionOf(DnsFilterClient.of(server).version())
        ServerType.PROXMOX -> versionOf(ProxmoxClient(server).version())
        ServerType.QBITTORRENT -> ServiceInfo.Transfer(QbClient(server).transfer())
    }
}

private fun versionOf(version: String) =
    if (version.isBlank()) ServiceInfo.Online else ServiceInfo.Version(version)
