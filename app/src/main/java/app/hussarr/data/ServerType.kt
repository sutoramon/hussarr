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
    LIDARR("Lidarr", true, 8686),
    HOME_ASSISTANT("Home Assistant", true, 8123),
    UPTIME_KUMA("Uptime Kuma", true, 3001),
    ADGUARD("AdGuard Home", false, 3000),
    /** Its key is a password. */
    PIHOLE("Pi-hole", true, 80),
    PLEX("Plex", true, 32400),
    /** Its user name is the id of an API token, its password the secret. */
    PROXMOX("Proxmox VE", false, 8006),
}
