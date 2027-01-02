# Changelog

## 0.17.0

- Where is it?: a page shows the whole way of a movie or series from the request to the player: request, library, release,
  download, import, subtitles, player. It marks the step where it is stuck, tells why, and what to do about it.
- Most steps have a button for it: approve, send again, monitor, search, look for subtitles, or scan the player's library.
- For a series, the episodes that are not there yet are listed, each with its own way.
- It opens from a title in the library, from a request, and from a stuck download among the problems.
- Requests: besides the waiting ones, all requests can be listed, with what became of them.
- It works with Seerr, Sonarr, Radarr, qBittorrent, SABnzbd, Bazarr, Emby, Jellyfin and Plex; steps of services that you
  don't have are left out.

## 0.16.0

- Problems: a card on top of the home page tells whether everything is fine, or what needs attention, and a new page lists
  it all: services that can't be reached, what Sonarr, Radarr, Lidarr and Prowlarr report about themselves, stuck and
  failed downloads, warnings and stopped containers of Unraid, monitors that are down, offline nodes and full disks.
- Each one says since when the app has noticed it, what to do about it if that is known, and has the button for it, for
  example to start the container of a service that does not answer.
- One cause is told once: if a whole computer is away, or the phone is not at home, that is one entry and not ten.
- Anything can be hidden for a day, a week, or until it is solved.
- Notifications about problems open this page.

## 0.15.0

- Find my services: the app looks for the services it knows in the Wi-Fi network, or on one server whose address is entered,
  and asks Unraid for its containers, which also finds unusual ports. Nothing secret is sent while searching.
  Lost connections are tried again, over Wi-Fi as well as over a VPN, and the details show what did not answer.
- Guided sign-in: one service at a time, with a button that opens the page with the key and one that pastes it.
  Each is tested at once, and only what works is saved.
- The same two buttons, and a hint for every service, when adding or editing a server by hand.

## 0.14.0

- New service: Proxmox VE. Nodes with their load, virtual machines and containers, storage; start, shut down, restart
  and force stop. Its machines are in the common search, and a node that is away can send a notification.
- Bookmarks for services that have no page in the app. They open in the browser, are on the home page too, and in the backup.
- Extra headers for each server, for a gateway in front of it such as Cloudflare Access. They are encrypted like the keys.
- Stopping, restarting, pausing or updating a container or a virtual machine of Unraid asks first.
- Notifications tell when what Uptime Kuma saw down is up again. The one about a stuck download goes away once the
  download is no longer stuck, and does not come back only because the server was away for a while.

## 0.13.2

- The alert on the home page names what is stuck in the queue of Sonarr, Radarr or Lidarr, and why. It used to give only a
  number, which could also have meant a stalled or stopped download.
- New screenshots that match each other.

## 0.13.1

- The temperature of a room no longer includes that of the inside of devices. It is the sensor set for the room in
  Home Assistant, or else those that also measure humidity; the card of a room lets you choose another one.
- The card of a room without a thermometer or lights tells how many devices are there.

## 0.13.0

- Smart home: put together your own pages from cards. Buttons, values, charts, gauges, climate, groups and whole rooms,
  each with a name, icon, color and size, and on the home page if you like. They stay on the phone and in its backup;
  nothing changes in Home Assistant.
- Smart home: everything that belongs to one device is on one card, settings and details are hidden until you ask for
  them, and changes show at once. Rooms no longer need an administrator's token. Tap a value to see its last day or week.
- New widget with your own cards and working buttons. It never opens a lock, door or gate: that takes the app.
- The other widgets are new as well: servers in a grid, downloads with progress and a button to stop them, upcoming
  episodes with posters. All of them scroll or fit their size, can be transparent, and open the page they are about.
- Widgets also refresh on a home network without internet access, and whenever you leave the app.
- Plex: what is playing, libraries with their newest titles, and its titles in the common search. Stopping what is
  playing works where the Plex server allows it.

## 0.12.0

- Steadier: when a server does not answer, the app tries again by itself, also after the network has changed and when
  you come back. Meanwhile, home shows the last data and says how old it is, and one message instead of many red tiles.
- At home, servers are also found while the phone still prefers mobile data over a Wi-Fi that has just connected.
- Settings, Connections tells for each server whether its name, its address and its key work.
- New services: Lidarr (artists, albums, search and adding), Home Assistant (devices by room, favorites on home),
  Uptime Kuma (what is up and down, read-only), AdGuard Home and Pi-hole 6 (statistics, and pausing the blocking).
- Search everywhere: movies, shows, music, documents, photos and devices from one field on home.
- Share into Hussarr: photos to Immich, documents to Paperless-ngx, magnet links and torrent or NZB files to downloads.
- Downloads: speed limits, categories, and adding by link.
- Paperless-ngx: scan pages with the camera into one PDF; edit title, correspondent, type, tags, date and archive number.
- Immich: select a whole day or month, and share photos or albums with a link that can expire.
- Emby and Jellyfin: pause, resume and stop what is playing.
- Notifications for what Unraid warns about and for monitors that Uptime Kuma sees down.
- Wake-on-LAN, a Quick Settings tile that stops and resumes downloads, and widgets for servers and downloads.

## 0.11.0

- Immich can be managed, as far as the API key allows it: favorites, archive, albums, description, date and place,
  names of people and merging them, and uploads from the phone. A long press selects several photos.
- Deleting moves photos to the trash of Immich, from where they can be restored. The app never deletes them for good,
  and does not delete at all when the trash is turned off on the server.

## 0.10.0

- Paperless-ngx: upload a file from the phone, with title, correspondent, type and tags. The app then tells whether
  Paperless took it. The button is only there when the user on the server may add documents.
- Fixed: Unraid could show the speed of a fan as a temperature. It now shows that of the processor.

## 0.9.0

- Paperless-ngx (read-only): documents with a preview of their first page, search in titles and contents, filters for
  inbox, correspondent, type and tag, and a PDF viewer with zoom. Documents are never saved to the phone.
- Home shows how many documents there are and how many wait in the inbox. The demo has documents, too.
- Fixed: the photo pages crashed on Android 13 and older.

## 0.8.1

- The support page has its real addresses: source code, problem reports, e-mail and Ko-fi.

## 0.8.0

- Home can be customized: reorder or hide sections and services, use small tiles, and add the latest photos and
  the load of an Unraid server.
- The app is in English unless Hungarian is chosen in Settings.
- A page with ways to support the project.
- Fixed: turning the phone could ask for the app lock again.

## 0.7.0

- Photos: five layouts (small, medium and large tiles, mosaic, list), also grouped by day.
- Photos: search by content, file name, description or text in the photo, with filters for type, favorites, period,
  person, country, city, camera and photos that are in no album.
- Photos: memories, people, slideshow, and videos play in the app.
- Demo mode: try every page with invented data, without a server.

## 0.6.0

- Immich (read-only): timeline of all photos by month, albums, full-screen viewer with zoom and photo details,
  storage, users and background jobs. Photos are never saved to the phone.
- Privacy and license pages in Settings.
- Targets Android 16. Removed a permission the app did not use.

## 0.5.0

- Unraid page: load, temperature, network, array, disks, parity check, shares, UPS, notifications and system.
  Start, stop, restart, pause and update containers, read their log, control virtual machines, parity check and array.
- Movie and series pages: ratings, genres, file details, cast, collection, similar titles, links, facts and history.
  Rescan, change the quality profile, delete the file or the title.
- Episodes show their description and file.
- Library: list view, totals, genre filter, sorting by size, rating and resolution on the posters.

## 0.4.0

- Add TV shows and movies, with quality profile, folder and monitoring.
- Episode list with search and monitoring for episodes, seasons, shows and movies.
- Queue of Sonarr and Radarr, with the reason why a download is stuck.
- Send search results straight to qBittorrent or SABnzbd.
- New services: Prowlarr, SABnzbd, Bazarr, Jellyfin and Seerr. Emby and Jellyfin show what is playing.
- Optional second address per server, used when the first one can't be reached.
- Notifications for finished, failed and stuck downloads and for servers that go down.
- Home screen widget with upcoming episodes, app lock, light theme, and encrypted backup of the servers.

## 0.3.0

- New name and icon: Arr360 is now Hussarr.

## 0.2.0

- New design: poster grid, details with seasons and releases, dashboard, downloads and settings.
- English and Hungarian.
- Several servers of the same type.
- Fixed: qBittorrent stop, resume, delete and total speed; history; series names of upcoming episodes;
  release search; Radarr ratings; crashes when a server is unreachable; the system Back button.
- Security: credentials are encrypted, and certificates are validated. Self-signed servers added in 0.1.0
  need their certificate approved once: open the server in Settings and press Test.

## 0.1.0

- First version.
