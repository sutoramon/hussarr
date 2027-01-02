[![Hussarr](docs/banner.svg)](https://hussarr.app/)

[![Android 8+](https://img.shields.io/badge/Android-8.0%2B-242426)](app/build.gradle.kts)
[![Version 0.17.0](https://img.shields.io/badge/version-0.17.0-ff8a39)](CHANGELOG.md)
[![GPL 3](https://img.shields.io/badge/license-GPL--3.0-242426)](LICENSE)
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Support_Hussarr-ff8a39)](https://ko-fi.com/hussarr)

[Website](https://hussarr.app/) · [Magyar](README.hu.md) · [Roadmap](ROADMAP.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

# Hussarr for Android

Check why a download stalled, turn off a light or scan a receipt into Paperless-ngx.
Hussarr connects directly to the services you run at home. No Hussarr account, ads or tracking.

**Trying Hussarr?** [Download the signed beta APK](https://github.com/sutoramon/hussarr/releases/download/v0.16.0-beta.1/Hussarr-0.16.0-beta.1.apk) ([release notes and SHA-256](https://github.com/sutoramon/hussarr/releases/tag/v0.16.0-beta.1)) or [build a debug APK](#building).
Choose **Try the demo** at startup to explore with sample data before connecting a server.

<p>
<img src="docs/dashboard.png" width="16%" alt="Dashboard">
<img src="docs/library.png" width="16%" alt="Library">
<img src="docs/movie.png" width="16%" alt="Movie details">
<img src="docs/photos.png" width="16%" alt="Photos">
<img src="docs/downloads.png" width="16%" alt="Downloads">
<img src="docs/unraid.png" width="16%" alt="Unraid">
</p>

## Supported services

| Service | What you can do |
| --- | --- |
| Sonarr, Radarr | Browse, filter and add; episodes, releases, monitoring, queue, history and upcoming episodes |
| Lidarr | Browse artists and albums, search for what is missing, add artists |
| qBittorrent 4.x and 5.x, SABnzbd | Follow, stop, resume, delete and add downloads; speed limits and categories |
| Prowlarr, Jackett | Search all indexers and send results to a download client |
| Seerr (Overseerr, Jellyseerr) | Approve or decline requests |
| Bazarr | See missing subtitles and search for them |
| Emby, Jellyfin | See what is playing; pause, resume and stop it |
| Plex | See what is playing, libraries and what is new in them; stop playback if the server allows it |
| Immich 4 | Photos and videos by month, album, person and memory; search and filters, five layouts, storage and background jobs; favorites, archive, albums, details, people, upload, trash and shared links |
| Paperless-ngx 2.20 and 3.x | Browse, search and filter documents, read their PDFs, edit their details, upload new ones or scan them with the camera |
| Home Assistant | Your own pages of cards (buttons, charts, gauges, climate, groups, rooms); all devices by room, live, with history |
| Uptime Kuma | See which monitors are up and down (read-only) |
| AdGuard Home, Pi-hole 6 | Statistics; turn the blocking off for a while |
| Proxmox VE | Nodes, virtual machines, containers and storage; start, shut down, restart and force stop |
| Unraid 7 | Load, disks, shares, UPS and notifications; control containers, virtual machines, parity check and array |

Also: one search over all of them, sharing files and links into the app, notifications, four home screen widgets, a Quick
Settings tile for downloads, Wake-on-LAN, a second address per server for when you are away, extra headers for a gateway
such as Cloudflare Access, bookmarks for services without a page of their own, app lock,
light and dark theme, and encrypted backup of your servers.

Requires Android 8.0 or later. Artwork can load from external addresses supplied by your services, including TMDB.

## Adding services

**Problems** gathers what needs attention from all of them on top of the home page: what is wrong, since when, what to do
about it, and a button for it where the app can help. One cause, such as a computer that is off, is one entry.

**Where is it?** follows a movie or series from the request to the player and marks the step where it is stuck.

**Find my services** looks for them in the Wi-Fi network you are in, or on one server whose address you enter, for example
over a VPN. With Unraid added, it also asks for the addresses of its containers. Then the app takes you through signing in, one
service at a time: a button opens the page that has the key, another pastes it. Only what works is saved. The search starts only
when you ask for it, and sends no key or password to what it finds.

## Security

- API keys, passwords and extra headers are encrypted with a key held in the Android Keystore, and excluded from backups.
- Backups are encrypted with a password you choose (PBKDF2 and AES-GCM).
- Certificates are validated. For a self-signed server you approve its certificate once, and only that one is accepted.
- Plain `http://` works for home networks, but is not encrypted. Use HTTPS or a VPN anywhere else.

Unraid: create the key under Settings, Management Access, API Keys. Read access is enough to look around;
actions also need update access to Docker, VMs, array and notifications.

Proxmox VE: under Datacenter, Permissions, API Tokens, add a token, and give that token a role on the path `/`: `PVEAuditor` to
look around, and `PVEVMUser` too for starting and stopping. The user of the token needs the same rights. The address uses
https and port 8006.

Immich: to look around, a key needs `asset.read`, `asset.view`, `asset.statistics`, `album.read`, `memory.read`, `person.read`,
`server.storage` and `server.versionCheck`; administrators can add `server.statistics` and `queue.read`. For changes, add what
the app may do: `asset.update`, `asset.delete`, `asset.upload`, `album.create`, `album.update`, `album.delete`,
`albumAsset.create`, `albumAsset.delete`, `person.update`, `person.merge`,
`sharedLink.create`, `sharedLink.read`, `sharedLink.delete`. It only shows buttons for what the key allows.
Deleting moves photos to the trash of Immich. When that is turned off, Immich would remove them for good, so the app refuses.
Photos stay in memory and are never written to the phone.

Paperless-ngx: create a user that can view documents, tags, correspondents and document types, and use the API token from
its profile. To upload, it also needs permission to add documents, and to edit them, permission to change
them. The app never deletes one. That user sees documents that are shared with it or have no owner.
Documents stay in memory and are never written to the phone. While you scan, the camera app puts each photo into the app's
private cache, from where it is deleted as soon as it has been read.

Home Assistant: create a long-lived access token in your profile, under Security. The app can do what that user can.

Plex: open any movie in Plex Web, choose “Get Info”, then “View XML”; the token is at the end of the address, after `X-Plex-Token=`.

Uptime Kuma: create an API key under Settings, API Keys. It has no official API for its monitors, so the app reads the metrics page.

AdGuard Home: use the name and password of its web page. Pi-hole: version 6 or later, with its password or, better, an app password.

See the [privacy policy](PRIVACY.md).

## Building

You need JDK 17 or later and the Android SDK (platform 36).

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # client tests against fake servers
```

Debug builds have their own application id, so they install next to a release.

For a signed release, create `keystore.properties` in the project root (git ignores it) and run
`./gradlew assembleRelease`:

```properties
storeFile=/path/to/release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

`./gradlew bundleRelease` makes the bundle for Google Play; [docs/play-store.md](docs/play-store.md) lists the remaining steps.

## Code

- `data/`: Room database and encrypted server settings
- `net/`: one client per service on top of `RestClient`; every failure is an `ApiException`
- `background/`: the periodic look at the servers; what to report is decided in `Watch.kt`, which is plain Kotlin
- `demo/`: answers for made-up servers, given inside the HTTP client
- `widget/`: the home screen widgets
- `ui/`: one package per screen, each a view model with a stateless Compose screen

## Contributing

See the [contribution guide](CONTRIBUTING.md), [community standards](CODE_OF_CONDUCT.md)
and [website build instructions](site/README.md).

## License

[GPL-3.0](LICENSE). Icons are Material Symbols (Apache-2.0). Hussarr is not affiliated with the projects it connects to.
