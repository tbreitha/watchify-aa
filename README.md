# Watchify – IPTV, Live TV & Jellyfin for Android Auto, Phones and Tablets

**IPTV player** for M3U/M3U8 playlists with XMLTV EPG, free TV channels, German public broadcasters, streaming services
and a **Jellyfin client** – on the **Android Auto** car display (for passengers), on phones and tablets.

![Watchify – IPTV, live TV and Jellyfin on the Android Auto car display](docs/social-preview.png)

**Download:** [latest release](https://github.com/tbreitha/watchify-aa/releases/latest) (`Watchify-<version>.apk`) ·
Installation for the car: [ANDROID-AUTO.md](ANDROID-AUTO.md) ·
Sister projects: [Watchify ATV for Android TV / Fire TV](https://github.com/tbreitha/watchify-atv) ·
[Jellyfin Tuner-Tags server](https://github.com/tbreitha/jellyfin-tuner-tags)

## About (English)

- **Standalone IPTV player:** your own **M3U / M3U8 playlists** with groups and **EPG** (XMLTV) – no server needed.
- **Free TV:** Pluto TV, Samsung TV Plus, Rakuten TV with categories and programme guide.
- **Internet radio:** over 50,000 stations (radio-browser.info) – favourites as large logo tiles, search, genres; now-playing
  display with album cover, artist/title and lyrics; play/pause and next/previous favourite on the Android Auto media card.
- **German broadcasters:** ARD, ZDF, RTL+ (own subscription), Joyn – live channels and on-demand with search.
- **Streaming:** Prime Video and Disney+ via the official web player with your own subscription (decryption is done by
  Android itself, nothing is bypassed), YouTube (signed in), Netzkino, JustWatch TV.
- **Jellyfin client:** live TV with channel lists, movies, series, music and playlists – resume, next up, search.
- Two entries in Android Auto: split screen next to the map and full screen. Steering wheel buttons switch channels,
  voice commands („Hey Google, play ZDF on Watchify“), audio delay, automatic reconnect in dead spots.
- Optional **drive lock** (video only while parked). Video while driving is meant for passengers only.
- Based on the official [Jellyfin for Android](https://github.com/jellyfin/jellyfin-android) app.

*Keywords: Android Auto IPTV, Android Auto video, Android Auto live TV, IPTV player, M3U player, M3U8, EPG, XMLTV,
Jellyfin Android Auto, Jellyfin client, Pluto TV, Samsung TV Plus, ARD Mediathek, ZDF Mediathek, Joyn, RTL+, YouTube,
Prime Video, Disney+, car entertainment, Kotlin.*

---

## Über die App (Deutsch)

**Watchify** (früher Moviefy bzw. Jellyfin AA) für Handy, Tablet und **Android Auto** – Live TV, eigene M3U-Listen,
kostenlose Sender, ARD/ZDF/RTL+/Joyn, **Prime Video**, **Disney+**, YouTube und die Jellyfin-Mediathek im Auto.
Basiert auf [Jellyfin for Android](https://github.com/jellyfin/jellyfin-android), mit großen Kacheln und Knöpfen für
die Bedienung am Autodisplay.

| | |
|---|---|
| ![Übersicht](docs/screenshots/watchify-auto-uebersicht.png) | ![Live TV](docs/screenshots/watchify-auto-live-tv.png) |
| Übersicht – Kacheln frei anordnen | Live TV mit Programm |
| ![ARD Mediathek](docs/screenshots/watchify-auto-ard-mediathek.png) | ![Pluto TV – alle Sender](docs/screenshots/watchify-auto-pluto-sender.png) |
| ARD Mediathek mit Suche | Pluto TV – Sender mit Programm |
| ![Pluto TV – Kategorien](docs/screenshots/watchify-auto-pluto-kategorien.png) | ![TV-Listen](docs/screenshots/watchify-auto-tv-listen.png) |
| Pluto TV – Kategorien | Eigene TV-Listen (M3U) |

### Zwei Einträge in Android Auto
- **„Watchify“** läuft im geteilten Bildschirm neben der Karte, **„Watchify Vollbild“** nutzt das ganze Display.
- Beide teilen sich Übersicht, Einstellungen und Wiedergabe – es spielt immer nur einer.

### Was es im Auto gibt
- **Live TV** vom Jellyfin-Server mit Senderlisten (Tuner-Tags des Servers
  [Jellyfin Tuner-Tags](https://github.com/tbreitha/jellyfin-tuner-tags)), Logos, laufender Sendung und Infoleiste.
- **Eigene TV-Listen (M3U)** ganz ohne Jellyfin-Server, mit Gruppen und EPG aus der Liste (XMLTV).
- **Kostenlose Sender:** Pluto TV, Samsung TV Plus, Rakuten TV – mit Kategorien und Programm.
- **Internetradio:** über 50.000 Sender (radio-browser.info) – Favoriten als große Logo-Kacheln (gedrückt halten zum
  Sortieren), Suche, Genres, beliebte Sender; Radio-Anzeige mit Albumcover, Titel, Interpret und mitlaufenden Lyrics
  (lrclib.net). Auf der Medienkarte von Android Auto: Play/Pause, Weiter/Zurück wechselt zwischen den Favoriten.
- **Radio auf Handy und Tablet:** eigenes Symbol „Watchify Radio“ (auch unter Einstellungen → Radio) mit Favoriten-Raster, Suche,
  Lyrics und Hintergrundwiedergabe (Benachrichtigung, Bluetooth-Tasten) – auch ohne Jellyfin-Server; dazu ein **Widget** für den
  Startbildschirm. Mit Tuner-Tags-Server ab tunertags31 spielt auch die Radio-Seite der Weboberfläche über den Handy-Player.
- **Mediatheken:** ARD, ZDF, RTL+ (mit eigenem Abo), Joyn – Live-Sender und Mediathek, jeweils mit **Suche**.
- **Prime Video** und **Disney+** über den offiziellen Web-Player mit dem eigenen Abo (Anmeldung einmal am Handy).
  Die Entschlüsselung übernimmt Android selbst, es wird nichts umgangen. Netflix geht auf diesem Weg nicht.
- **YouTube** (angemeldet mit dem Google-Konto, Abos und Premium).
- **Netzkino** und **JustWatch TV** (kostenlose Filme).
- **Jellyfin-Mediathek:** Filme, Serien, Musik und Playlists – Weiterschauen, Nächste Folge, Neu, A–Z, Favoriten,
  Suche; Fortschritt wird an den Server gemeldet.
- **Zuletzt gesehen** und **Favoriten** über alle Quellen hinweg.

### Bedienung
- **Aufgeräumte Übersicht:** auf jedem Autodisplay 3 Reihen gleich großer Kacheln, linksbündig; lange Namen werden
  mit „…“ gekürzt, damit alle Logos gleich groß bleiben.
- **Kacheln selbst anordnen:** im geteilten Bildschirm eine Kachel gedrückt halten und ziehen; am Handy unter
  Einstellungen → Android Auto → „Kacheln im Auto anordnen“ auch ausblenden und zurücksetzen.
- **Senderliste halbtransparent** über dem laufenden Bild, das Programm bleibt sichtbar.
- Bedienleiste mit Senderliste, Kanal −/+, letztem Sender, Stopp und Bildformat (Einpassen/Zoom/Strecken);
  Lenkradtasten schalten den Sender.
- **Sprachbefehle:** „Hey Google, spiele ZDF auf Watchify“ – auch Filme und Serien aus der Mediathek.
- **Tonversatz** einstellbar (±2 s), falls Bild und Ton auseinanderlaufen.
- **Funkloch:** automatisches Neuverbinden, abgebrochene Sender starten von selbst wieder.
- Ohne erreichbaren Jellyfin-Server funktioniert alles, was den Server nicht braucht.

**Fahrt-Sperre:** In den Einstellungen gibt es den Schalter „Fahrt-Sperre (Bild nur im Stand)“. Ist er eingeschaltet,
läuft während der Fahrt nur der Ton. Standard ist aus – Video während der Fahrt ist nur für Mitfahrer gedacht,
der Fahrer darf es nicht ansehen (§ 23 Abs. 1a StVO).

**Am Handy:** Einstellungen → Android Auto – Anmeldungen (RTL+, Joyn, YouTube, Prime Video, Disney+), eigene M3U-Listen,
Kachelreihenfolge, Tonversatz, Fahrt-Sperre, Export/Import der Einstellungen und Update über [KingInstaller](https://github.com/fcaronte/KingInstaller) (mit [Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next)).

## Installation

**Fürs Auto:** mit [KingInstaller](https://github.com/fcaronte/KingInstaller) über [Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next), sonst erscheint die App nur mit AAWireless im
Entwicklermodus – Anleitung: [ANDROID-AUTO.md](ANDROID-AUTO.md).
Auf Geräten ohne [KingInstaller](https://github.com/fcaronte/KingInstaller) (z. B. Tablet) wird `Watchify-<version>.apk` aus den
[Releases](https://github.com/tbreitha/watchify-aa/releases) ganz normal installiert. Updates danach direkt aus der App.

Bis Version aa.73 lagen die Releases im Repo [jellyfin-tuner-tags](https://github.com/tbreitha/jellyfin-tuner-tags);
ab aa.74 sucht die App hier.

## Selbst bauen

```sh
git clone https://github.com/tbreitha/watchify-aa.git
cd watchify-aa
REV=<n> ABLAGE=- packaging-tt/baue-apk.sh
```

Benötigt: JDK 21, Android-SDK und einen eigenen Signierschlüssel.

## Grundlage, Marken und Lizenz

Basiert auf [Jellyfin for Android](https://github.com/jellyfin/jellyfin-android) – vielen Dank an das Jellyfin-Team.
Dies ist keine offizielle Jellyfin-App; Fehler bitte hier melden, nicht beim Jellyfin-Projekt.

Screenshots aus der Android-Auto-Testumgebung (Desktop Head Unit). Pluto TV, Samsung TV Plus, Rakuten TV, Prime Video,
Disney+ und die übrigen genannten Dienste sind Marken ihrer jeweiligen Inhaber; Watchify ist kein offizieller Client
dieser Dienste.

Lizenz: GPL-2.0 wie das Original, siehe [LICENSE.md](LICENSE.md).
