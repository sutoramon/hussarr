package app.hussarr.data

enum class ServerType(val displayName: String, val needsApiKey: Boolean, val defaultPort: Int) {
    SONARR("Sonarr", true, 8989),
    RADARR("Radarr", true, 7878),
    JACKETT("Jackett", true, 9117),
    EMBY("Emby", true, 8096),
    UNRAID("Unraid", true, 80),
    QBITTORRENT("qBittorrent", false, 8080),
    SABNZBD("SABnzbd", true, 8080),
    PROWLARR("Prowlarr", true, 9696),
    BAZARR("Bazarr", true, 6767),
    JELLYFIN("Jellyfin", true, 8096),
    SEERR("Seerr", true, 5055),
    IMMICH("Immich", true, 2283),
    PAPERLESS("Paperless-ngx", true, 8000),
}
