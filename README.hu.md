[![Hussarr](docs/banner.svg)](https://hussarr.app/)

[![Android 8+](https://img.shields.io/badge/Android-8.0%2B-242426)](app/build.gradle.kts)
[![Version 0.17.0](https://img.shields.io/badge/version-0.17.0-ff8a39)](CHANGELOG.md)
[![GPL 3](https://img.shields.io/badge/license-GPL--3.0-242426)](LICENSE)
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Support_Hussarr-ff8a39)](https://ko-fi.com/hussarr)

[Weboldal](https://hussarr.app/hu/) · [English](README.md) · [Fejlesztési terv](ROADMAP.md) · [Közreműködés](CONTRIBUTING.md) · [Biztonság](SECURITY.md)

# Hussarr Androidra

Nézd meg, miért akadt el egy letöltés, kapcsold le a lámpát, vagy szkennelj be egy számlát a Paperless-ngx-be.
A Hussarr közvetlenül az otthoni szolgáltatásaidhoz kapcsolódik. Ingyenes, reklámmentes és nem követi a használatodat.

[Aláírt béta APK letöltése](https://github.com/sutoramon/hussarr/releases/download/v0.16.0-beta.1/Hussarr-0.16.0-beta.1.apk) · [Kiadási tudnivalók és SHA-256](https://github.com/sutoramon/hussarr/releases/tag/v0.16.0-beta.1) Ha magad fordítanád az appot,
kövesd az [angol útmutatót](README.md#building). Első indításkor a **Demó kipróbálása** lehetőséggel szerver nélkül is körülnézhetsz.

<p>
<img src="docs/dashboard.png" width="16%" alt="Kezdőlap">
<img src="docs/library.png" width="16%" alt="Könyvtár">
<img src="docs/movie.png" width="16%" alt="Film adatlapja">
<img src="docs/photos.png" width="16%" alt="Fotók">
<img src="docs/downloads.png" width="16%" alt="Letöltések">
<img src="docs/unraid.png" width="16%" alt="Unraid">
</p>

## Támogatott szolgáltatások

- **Sonarr, Radarr:** könyvtár, hozzáadás, epizódok, kiadások, figyelés, várólista, előzmények
- **Lidarr:** előadók és albumok, hiányzók keresése, hozzáadás
- **qBittorrent, SABnzbd:** letöltések követése, vezérlése és hozzáadása, sebességkorlát, kategóriák
- **Prowlarr, Jackett:** keresés az összes indexeren, a találat közvetlenül a letöltőkliensbe küldhető
- **Seerr:** kérések jóváhagyása és elutasítása
- **Bazarr:** hiányzó feliratok keresése
- **Emby, Jellyfin:** mi megy éppen; szüneteltetés, folytatás, leállítás
- **Plex:** mi megy éppen, könyvtárak és újdonságaik; leállítás, ha a szerver engedi
- **Immich 4:** fotók és videók hónapok, albumok, személyek és emlékek szerint, keresés, szűrők, ötféle nézet; kedvencek, archívum, albumok, adatok, személyek kezelése, feltöltés, lomtár, megosztási linkek
- **Paperless-ngx:** dokumentumok böngészése, keresése és szűrése, PDF-ek olvasása, adatok szerkesztése, feltöltés és beolvasás kamerával
- **Home Assistant:** saját lapok kártyákból (gombok, grafikonok, mérők, klíma, csoportok, szobák), minden eszköz helyiségek szerint, élőben, előzményekkel
- **Uptime Kuma:** mi működik és mi nem (csak olvasás)
- **AdGuard Home, Pi-hole 6:** statisztika, a szűrés ideiglenes kikapcsolása
- **Proxmox VE:** csomópontok, virtuális gépek, konténerek és tárhely; indítás, leállítás, újraindítás
- **Unraid 7:** terhelés, lemezek, megosztások, UPS, értesítések; konténerek, virtuális gépek, paritásellenőrzés és array vezérlése

A kezdőlap tetején látszik, ha valamivel teendőd van: mi a baj, mióta, mit tehetsz, és ahol az app segíteni tud, ott a gomb is hozzá. Egy közös ok, például egy kikapcsolt gép, csak egyszer szerepel.

A „Hol tart?” oldal végigköveti egy film vagy sorozat útját a kéréstől a lejátszóig, és megjelöli, hol akadt el.

A szolgáltatásaidat az app megkeresi az otthoni hálózaton, és lépésről lépésre segít csatlakozni. Közös keresés mindenben, fájlok és linkek megosztása az appba, értesítések, négy widget, gyorscsempe, Wake-on-LAN, második cím szerverenként, további fejlécek beléptetőhöz (például Cloudflare Access), könyvjelzők, alkalmazászár, világos és sötét téma, titkosított mentés.

## Első lépések

Android 8.0 vagy újabb szükséges. A borítóképek külső szolgáltatótól, például a TMDB-ről érkezhetnek.

Az API-kulcsok, jelszavak és további fejlécek titkosítva tárolódnak. Saját aláírású tanúsítványnál a szerver szerkesztésekor a
**Teszt** gombbal nézheted meg és fogadhatod el a tanúsítványt.

Adatvédelem: [PRIVACY.md](PRIVACY.md).

Az app alapból angol; a magyar a **Settings › Language** alatt választható.

A Hussarr név az angol *hussar* (huszár) szóból és az *arr* végződésből ered. Licenc: [GPL-3.0](LICENSE).
