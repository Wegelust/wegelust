# <img src="docs/logo/wegelust-icon.svg" alt="" width="40" align="absmiddle"> Wegelust

Wegelust ist ein Routenplaner fürs Fahrrad, von der Feierabendrunde mit dem Rennrad oder Gravelbike bis zur mehrtägigen Bikepacking-Reise. Er ist kostenlos, ohne Werbung und läuft auch auf dem eigenen Rechner.

**[wegelust.de](https://wegelust.de)**: Die Demo braucht kein Konto. Eigene Konten gibt es zurzeit auf Einladung. Die Oberfläche ist für große Bildschirme gemacht.

*Wegelust is a self-hosted bicycle route planner based on OpenStreetMap. Its user interface and documentation are in German.*

| „Neues entdecken“ sucht passende Runden ab dem Startpunkt | Route planen, mit Verpflegung entlang der Strecke |
|---|---|
| ![Karte mit bunten Linien, die sich vom Startpunkt aus zeichnen, während Runden berechnet werden](docs/images/neues-entdecken.webp) | ![Geplanter Rundkurs auf der Karte, mit Verpflegung an der Route, Hinweisen für unterwegs und dem Höhenprofil](docs/images/planen.webp) |

**Wetter entlang der Strecke, für die Zeit, zu der du dort bist**

![Karte mit Regen und Windpfeilen an der Route, darunter der Verlauf von Licht, Wind und Regen](src/main/resources/static/images/wetter.webp)

## Was Wegelust kann

- **Route planen:** von A nach B oder als Rundkurs, für Rennrad, Gravelbike und MTB. Beim MTB lässt sich wählen, wie schwer die Trails sein dürfen.
- **Neues entdecken:** Du gibst Länge und Höhenmeter vor und wie viel neu sein soll, Wegelust schlägt passende Runden vor. Auch für eine fertige Route oder einen Abschnitt davon gibt es andere Wege.
- **Verpflegung finden:** Bäckereien, Supermärkte, Cafés, Trinkwasser, Hütten und mehr entlang der Route, mit einem Klick Teil der Strecke.
- **Wetter und Ankunft:** Du sagst, wann du losfährst. Wegelust zeigt Regen, Wind und Tageslicht für jeden Ort zu der Zeit, zu der du dort bist, und warnt, wenn die Bäckerei dann schon zu hat.
- **Mehrere Tage unterwegs:** Etappen nach Länge und Höhenmetern pro Tag, mit Übernachtungen und Ruhetagen.
- **Fahrten sammeln:** Die Heatmap zeigt, wo du schon warst, Bilder erscheinen an ihrem Ort auf der Karte. „Deine Erfolge“ macht aus deinen Fahrten ein Bergpanorama.
- **Teilen:** Touren und Fahrten per öffentlichem Link, der sich jederzeit beenden lässt. Start und Ziel bleiben verborgen, solange du sie nicht zeigst.

## Import und Export

| Was | Wie |
|---|---|
| GPX | Import und Export |
| FIT | Import gefahrener Strecken, auch als ZIP aus Garmin Connect |
| Garmin-Gerät | Tour per Kabel auf das Gerät kopieren, mit Chrome und verwandten Browsern. Andere laden die Datei herunter ([mehr](docs/GARMIN-SYNC.md)) |
| Garmin Connect | Neue Radfahrten abrufen, mit eigenem API-Key ([mehr](docs/RIDE-SYNC.md#garmin)) |
| Komoot | Eigene Touren mit Bildern aus einem Export mit komootgpx. Wegelust erfährt die Zugangsdaten nicht ([mehr](docs/KOMOOT-IMPORT.md)) |
| Apple Watch | Über eine [App für das iPhone](ios/README.md), bisher nur zum Testen |

Dieselbe Fahrt aus mehreren Quellen erscheint nur einmal.

## Ausprobieren

Auf dem eigenen Rechner braucht Wegelust nur Docker:

```shell
scripts/download-segments.sh                 # Routingdaten, einmalig rund 730 MB
docker compose --profile app up -d --build
docker compose logs app                      # zeigt den Link für den ersten Admin
```

Danach läuft Wegelust unter http://localhost:8080 und ist nur von diesem Rechner aus erreichbar.

- **Platz:** Beim ersten Start lädt Wegelust fast 7 GB mit Verpflegung und Übernachtungen für Deutschland, Österreich, die Schweiz und den Osten Frankreichs. 15 GB müssen dabei frei bleiben. Planen kannst du schon währenddessen.
- **Kleiner anfangen:** Mit `WEGELUST_PLACES_DEFAULT_REGIONS=karlsruhe-regbez` vor `docker compose` ist es beim ersten Start nur eine Region.
- **Suche nach Adressen:** Sie braucht eigene Daten, die ein Skript baut. Ohne sie funktioniert alles andere.

Weitere Gebiete, Nutzer, alle Einstellungen und der Betrieb auf einem Server stehen in [docs/BETRIEB.md](docs/BETRIEB.md).

## Entwickeln

Benötigt Java 25 und ein laufendes Docker. Die Routingdaten kommen wie oben aus `scripts/download-segments.sh`.

```shell
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # starten
./mvnw verify                                           # alle Tests
./mvnw test -Dtest=WaySearchTest                        # ein einzelner Test
```

Wegelust startet die Dienste aus `compose.yaml` selbst und beendet sie wieder. In der IDE genügt es, `WegelustApplication` mit dem Profil `dev` zu starten.

Das Profil `dev` schaltet das Caching von Templates, Skripten und Styles aus, importiert nur den Regierungsbezirk Karlsruhe und legt Konten an: `admin`, `user` und `demo` (mit fertigen Touren), alle mit dem Passwort `wegelust-testen`. Es gehört nicht auf einen Server.

## Aufbau

Eine Anwendung mit Spring Boot liefert Seiten und API aus. Daneben laufen eigene Dienste:

| Teil | Aufgabe |
|---|---|
| Spring Boot, Thymeleaf | Seiten, API und alle Berechnungen |
| JavaScript-Module, MapLibre | Karte und Bedienung im Browser, ohne Node.js und ohne Build |
| PostgreSQL | Touren, Fahrten, Nutzer, Orte und Trails |
| [BRouter](https://brouter.de) | Routenberechnung |
| [Photon](https://github.com/komoot/photon) | Suche nach Adressen und Orten |
| osmium | Liest Orte und Trails aus Auszügen von OpenStreetMap |

Der Code liegt in `src/main/java/de/wegelust`, ein Paket pro Thema:

| Pakete | Thema |
|---|---|
| `routing`, `surface`, `trail` | Routen über BRouter, Untergrund, MTB-Trails |
| `suggestion`, `trip`, `supply`, `search` | Runden und andere Wege, Mehrtagestouren, Verpflegungsstopps, Warteschlange für lange Berechnungen |
| `departure`, `holiday`, `weather`, `advice` | Ankunftszeiten und Tageslicht, Feiertage, Vorhersage, Hinweise für unterwegs |
| `poi`, `region`, `geocoding`, `habit` | Verpflegung und Übernachtungen, Import der Regionen, Ortssuche, Zuhause und häufige Orte |
| `tour`, `recording`, `track`, `picture`, `share` | Geplante Touren, gefahrene Strecken, ihre Linien, Bilder, öffentliche Links |
| `importing`, `export`, `gpx`, `fit`, `garmin` | Import und Export, Dateiformate, Garmin Connect |
| `heatmap`, `achievement`, `analysis` | Heatmap, Erfolge, Höhenprofil und Anstiege |
| `user`, `settings`, `demo`, `storage`, `usage` | Anmeldung und Konten, Einstellungen, Testnutzer, Speicherplatz, Nutzungszahlen |
| `geo`, `map` | Geometrie, Satellitenbilder |
| `web` | Alle Controller. Kein anderes Paket hängt davon ab |

Templates, Skripte, Styles und Migrationen liegen in `src/main/resources`, die App für das iPhone in `ios/`, das Deployment in `deploy/`.

## Dokumentation

| Frage | Datei |
|---|---|
| Wie richte ich Wegelust ein und betreibe es? | [BETRIEB.md](docs/BETRIEB.md) |
| Wie entstehen Runden und Mehrtagestouren? | [VORSCHLAEGE.md](docs/VORSCHLAEGE.md) |
| Welche fremden Dienste und Daten nutzt Wegelust? | [DIENSTE.md](docs/DIENSTE.md) |
| Wie kommen Touren auf das Garmin-Gerät? | [GARMIN-SYNC.md](docs/GARMIN-SYNC.md) |
| Wie kommen Fahrten nach Wegelust? | [RIDE-SYNC.md](docs/RIDE-SYNC.md) |
| Wie funktioniert der Import von Komoot? | [KOMOOT-IMPORT.md](docs/KOMOOT-IMPORT.md) |
| Warum ist etwas so gebaut? (Arbeitsdokumente) | [PLAN.md](docs/PLAN.md), [ONLINE.md](docs/ONLINE.md) |

## Daten und Datenschutz

Routen berechnet und Orte sucht Wegelust selbst, dafür verlässt keine Position und kein Suchtext den Rechner, auf dem es läuft. Die Karte lädt der Browser von fremden Diensten. Diese sehen die IP-Adresse und den Kartenausschnitt. Für das Wetter fragt der Server Open-Meteo nach groben Orten entlang der Route, das lässt sich ausschalten.

Karte, Wege und Orte stammen aus [OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL). Alle Dienste und ihre Bedingungen stehen in [docs/DIENSTE.md](docs/DIENSTE.md).

## Lizenz

Wegelust steht unter der [GNU Affero General Public License, Version 3](LICENSE). Die mitgelieferte Bibliothek `maplibre-contour` hat eine [eigene Lizenz](src/main/resources/static/vendor/maplibre-contour-0.2.0/LICENSE).
