<img src="docs/icon.png" width="96" alt="">

# Hussarr

A free, open-source Android app for the services in your homelab. *([Magyarul](README.hu.md))*

<p>
<img src="docs/dashboard.png" width="16%" alt="Dashboard">
<img src="docs/library.png" width="16%" alt="Library">
<img src="docs/movie.png" width="16%" alt="Movie details">
<img src="docs/photos.png" width="16%" alt="Photos">
<img src="docs/downloads.png" width="16%" alt="Downloads">
<img src="docs/unraid.png" width="16%" alt="Unraid">
</p>

| Service | What you can do |
| --- | --- |
| Sonarr, Radarr | Browse, filter and add; episodes, releases, monitoring, queue, history and upcoming episodes |
| qBittorrent 4.x and 5.x, SABnzbd | Follow, stop, resume, delete and add downloads |
| Prowlarr, Jackett | Search all indexers and send results to a download client |
| Seerr (Overseerr, Jellyseerr) | Approve or decline requests |
| Bazarr | See missing subtitles and search for them |
| Emby, Jellyfin | See what is playing |
| Immich 4 | Photos and videos by month, album, person and memory; search and filters, five layouts, storage and background jobs; favorites, archive, albums, details, people, upload and trash |
| Paperless-ngx 2.20 and 3.x | Browse, search and filter documents, read their PDFs, and upload new ones |
| Unraid 7 | Load, disks, shares, UPS and notifications; control containers, virtual machines, parity check and array |

Also: notifications, a home screen widget, a second address per server for when you are away, app lock,
light and dark theme, and encrypted backup of your servers.

No server at hand? "Try the demo" on the first page fills the app with invented data; nothing leaves the phone.

Requires Android 8.0 or later. No accounts, ads or tracking: the app talks to your own servers, and
loads artwork from the addresses Sonarr and Radarr supply and, for Seerr requests, from TMDB.

## Security

- API keys and passwords are encrypted with a key held in the Android Keystore, and excluded from backups.
- Backups are encrypted with a password you choose (PBKDF2 and AES-GCM).
- Certificates are validated. For a self-signed server you approve its certificate once, and only that one is accepted.
- Plain `http://` works for home networks, but is not encrypted. Use HTTPS or a VPN anywhere else.

Unraid: create the key under Settings, Management Access, API Keys. Read access is enough to look around;
actions also need update access to Docker, VMs, array and notifications.

Immich: to look around, a key needs `asset.read`, `asset.view`, `asset.statistics`, `album.read`, `memory.read`, `person.read`,
`server.storage` and `server.versionCheck`; administrators can add `server.statistics` and `queue.read`. For changes, add what
the app may do: `asset.update`, `asset.delete`, `asset.upload`, `album.create`, `album.update`, `album.delete`,
`albumAsset.create`, `albumAsset.delete`, `person.update`, `person.merge`. It only shows buttons for what the key allows.
Deleting moves photos to the trash of Immich. When that is turned off, Immich would remove them for good, so the app refuses.
Photos stay in memory and are never written to the phone.

Paperless-ngx: create a user that can view documents, tags, correspondents and document types, and use the API token from
its profile. To upload, it also needs permission to add documents. The app never changes or deletes one. That user sees documents that are shared with it or have no owner.
Documents stay in memory and are never written to the phone.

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
- `widget/`: the home screen widget
- `ui/`: one package per screen, each a view model with a stateless Compose screen

## Contributing

Bug reports and pull requests are welcome. Add a test when you change a client. To translate the app, copy
`app/src/main/res/values/strings.xml` to `values-<language>/` and add the language to `LanguageChoice` in
`data/AppSettings.kt`. The app is English until the user picks another language in Settings.

## License

[GPL-3.0](LICENSE). Icons are Material Symbols (Apache-2.0). Hussarr is not affiliated with the projects it connects to.
