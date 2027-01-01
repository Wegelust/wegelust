# <img src="docs/logo/wegelust-icon.svg" alt="" width="40" align="absmiddle"> Wegelust

Mein Tool zum Planen und verwalten von Fahrrad Touren.
Von der schnellen Rennrad Feierabend Runde, oder kurze gemütliche Gravel Feierabend Runde bis hin zu mehrtätigen Bikepacking Touren.

- Eine Heatmap welche bereits gefahrene Routen kennzeichnet, hilft beim Entdecken der Umgebung.
- Bilder zu Orten sind schnell auf der Landkarte zu sehen und Touren zugeordnet
- Supermärkte, Bäckereien, Cafés, Eisdielen, Friedhöfe, Hütten, Trinkwasser - Verpflegungsstellen nahe der Route schnell erkennen und zur Route hinzufügen, oder mit einem Rechtsklick im sichtbaren Teil der Karte suchen, auch Übernachtungen
- Mit dem MTB lässt sich wählen, wie schwer die Trails sein dürfen, und Karte und Route zeigen ihre Schwierigkeit
- „Deine Erfolge“ zeigt die eigenen Fahrten als Bergpanorama, mit dem höchsten Punkt, dem längsten Anstieg und einem Titel, der zur Fahrweise passt
- Touren und Fahrten lassen sich mit einem öffentlichen Link teilen. Start und Ziel bleiben verborgen, solange du sie nicht zeigst. Der Link lässt sich jederzeit beenden
- Übernachtungsmöglichkeiten bei mehrtägigen Bikepacking Reisen werden vorgeschlagen und in der Route beachtet

| „Neues entdecken“ sucht passende Runden ab dem Startpunkt | Route planen, mit Verpflegung entlang der Strecke |
|---|---|
| ![Karte mit bunten Linien, die sich vom Startpunkt aus zeichnen, während Runden berechnet werden](docs/images/neues-entdecken.webp) | ![Geplanter Rundkurs auf der Karte, mit Bäckereien, Hütten und Trinkwasser an der Route und dem Höhenprofil](docs/images/planen.webp) |

## Integration

- Import von GPX Tracks
- „Touren von Komoot holen“ übernimmt einen Ordner, den der Nutzer mit komootgpx exportiert hat, mit Bildern
  - Wegelust erfährt die Zugangsdaten nicht, siehe [KOMOOT-IMPORT.md](docs/KOMOOT-IMPORT.md)
- Import gefahrener Strecken als FIT-Datei, auch als ZIP aus Garmin Connect
- „Aus Garmin Connect importieren“ lädt neue Radfahrten aus Garmin Connect, mit einem eigenen API-Key
  - nur wenn `WEGELUST_GARMIN_ENCRYPTION_KEY` gesetzt ist, siehe [RIDE-SYNC.md](docs/RIDE-SYNC.md#umgang-mit-dem-key)
- Fahrten der Apple Watch kommen über eine [App für das iPhone](ios/README.md), bisher nur zum Testen
  - dieselbe Fahrt aus mehreren Quellen erscheint nur einmal
- Export von GPX Tracks
  - zum Übertragen auf das Garmin Navi 
- „Auf Garmin-Gerät kopieren“ kopiert eine Tour als FIT-Strecke auf ein Gerät, das per Kabel angeschlossen ist
  - nur mit Chrome und verwandten Browsern, andere laden die Datei herunter
  - beim ersten Mal das Laufwerk `GARMIN` auswählen, danach merkt es sich der Browser

## Planen der Route

Das Planen der Route geschieht auf Basis grundlegender Informationen wie

- Startpunkt
- gewünschte Länge der Strecke
  - einstellbare Spielraum: z. B. 100km gewünscht mit 5km Abweichung
- gewünschte Höhenmeter der Strecke
  - mit einstellbarem Spielraum: z. B. 2000hm gewünscht mit 100hm Abweichung

Weitere Kriterien zum detaillierten Planen:

- POIs wie Supermarkt, Tankstelle, Bäcker (und andere Verpflegungsstellen) sollen z. B.
  - alle 20km direkt auf der Route liegen, oder maximal 500m von der Route entfernt
  - etwa zur Hälfte der Tour angefahren werden
- Heatmaps beachten
  - Entdeckermodus: ich will neue Strecken kennenlernen
  - Bekanntes: ich will einfach nur Fahren, verbinde ggfs. oft befahrene Abschnitte

### Modi

- von A nach B
  - manuell gesetzte Wegpunkte auf der Karte
- Rundkurs
  - manuell festgelegter Startpunkt und Wegpunkte routet zurück zum Startpunkt
  - erweiterbar mit manuell gesetzten Wegpunkten
  - „Neues entdecken“ schlägt Runden vor, solange es nur den Startpunkt gibt
  - Kriterien angeben, auch wie viel neu sein soll, die Richtung ergibt sich daraus: Höhenmeter führen z. B. von selbst in die Berge
  - Vorschläge auf Basis der Kriterien für die Runde im Heimatgebiet
  - Manuelle Auswahl eines Vorschlags zum Verfeinern der Route
- Andere Wege, von A nach B und im Rundkurs
  - „Neues entdecken“ schlägt bis zu drei andere Wege für die ganze Route vor. Für einen Abschnitt geht das mit dem Würfel, der erscheint, wenn man ihn im Höhenprofil mit der Maus auswählt. Der Abschnitt lässt sich danach verschieben
  - daneben steht, wie viel der Route neu für dich ist
- Mehrtagestour
  - Start, Ziel, Anzahl Tage und Ruhetage angeben, dazu Länge und Höhenmeter pro Tag
  - der direkte Weg und bis zu drei Vorschläge, die sich den Höchstwerten nähern, mit einer Übernachtung an jeder Tagesgrenze und einer Alternative im Umkreis von 5 km
  - danach Tage kürzer oder länger machen, Übernachtungen tauschen und Ruhetage verschieben

## Technikstack

- Java
- Spring Boot
- Thymeleaf
- WebJars
- Importmap, kein NodeJS Build
- CSS Tokens und BEM
- BRouter (Routenberechnung)
- Photon (Suche nach Adressen und Orten)
- MapLibre (Darstellung der Karte)

## Starten

Voraussetzung ist Docker. Die Routingdaten (rund 730 MB) werden einmalig geladen, ein erneuter Aufruf aktualisiert sie:

```shell
scripts/download-segments.sh
docker compose --profile app up -d --build
```

Danach läuft Wegelust unter http://localhost:8080. Die Anwendung ist nur vom eigenen Rechner aus erreichbar. Den Link für den ersten Admin zeigt `docker compose logs app` (siehe [Anmeldung und Nutzer](#anmeldung-und-nutzer)).

`scripts/download-segments.sh --all` lädt die ganze Welt (rund 10 GB). Weitere Gebiete lassen sich als Kacheln von 5° × 5° nachladen, z. B. `scripts/download-segments.sh E0_N45`.

#### Version

Die Hilfe (Einstellungen → Hilfe) zeigt, aus welchem Commit Wegelust gebaut ist. Hash und Datum sind Parameter des Maven-Builds, ohne sie ist die Version unbekannt. Beim Entwickeln (IDE oder `spring-boot:run`) sind sie nicht nötig, dann ist es der Commit, auf dem `HEAD` beim Start steht. `%cI` ist der Zeitpunkt der letzten Bearbeitung des Commits:

```shell
# Docker
COMMIT_ID=$(git rev-parse --short HEAD) COMMIT_TIME=$(git log -1 --format=%cI) docker compose --profile app up -d --build
# Maven
./mvnw package -Dcommit.id=$(git rev-parse --short HEAD) -Dcommit.time=$(git log -1 --format=%cI)
```

Darunter steht, wie alt die Daten sind und woher sie kommen: Karte (aus der Adresse der Kacheln von OpenFreeMap), Routenberechnung (Datum der Dateien in `WEGELUST_BROUTER_SEGMENTS_DIRECTORY`, Standard `data/brouter/segments4`), Suche nach Orten (Datum der Daten in Photon) sowie Verpflegung und Unterkünfte (je Region).

Unter „Verfügbare Gebiete“ zeigt die Hilfe auf der Karte, für welche Regionen es Verpflegung und Unterkünfte gibt. Alles andere ist abgedunkelt. Neue Regionen erscheinen dort nach ihrem Import von selbst.

### Entwickeln

Benötigt Java 25 und ein laufendes Docker.

```shell
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
./mvnw verify
```

Beim Start fährt Wegelust die Dienste aus `compose.yaml` selbst hoch und beim Beenden wieder herunter. In der IDE genügt es deshalb, `WegelustApplication` mit dem Profil `dev` zu starten.

Das Profil `dev` schaltet das Caching von Templates, Skripten und Styles aus und importiert nur eine kleine Region (siehe [Verpflegung und Übernachtungen](#verpflegung-und-übernachtungen)). Ohne das Profil behalten Browser die Dateien ein Jahr lang. Ihre Adressen enthalten einen Hash des Inhalts, geänderte Dateien werden deshalb trotzdem sofort geladen.

Einstellungen stehen in `src/main/resources/application.yaml` und lassen sich mit Umgebungsvariablen überschreiben, z. B. `WEGELUST_BROUTER_URL`. Wegelust hieß früher Radtour. Umgebungsvariablen mit `RADTOUR_` am Anfang wirken nicht mehr, sie beginnen jetzt mit `WEGELUST_`. Auch die Datenbank und die Docker-Volumes heißen jetzt `wegelust`, vorhandene Daten ziehen nicht von selbst um.

Zeiten aus GPX-Dateien sind in UTC und erscheinen in der Zeitzone `WEGELUST_TIME_ZONE` (Standard: `Europe/Berlin`).

#### Anmeldung und Nutzer

Ohne Anmeldung ist nur eine Startseite zu sehen, und jeder sieht nur die eigenen Touren und Aufzeichnungen.

**Beim Entwickeln:** Mit dem Profil `dev` gibt es diese Konten sofort. Für `admin` und `user` genügt ein Klick auf der Anmeldeseite.

| Benutzername | Passwort | Rolle | Besonderheit |
|---|---|---|---|
| `admin` | `wegelust-testen` | Admin | braucht keinen Passkey |
| `user` | `wegelust-testen` | Nutzer | anfangs ohne Touren und Fahrten |
| `demo` | `wegelust-testen` | Testnutzer | mit fertigen Touren und Fahrten, siehe unten |

Die Konten bleiben in der Datenbank, das Profil gehört deshalb nicht auf einen Server. Die Anwendung startet damit nur, wenn `WEGELUST_BASE_URL` auf `localhost` zeigt.

- **Erster Admin:** Solange es keinen Admin gibt, steht nach jedem Start ein Link im Log der Anwendung („There is no admin yet“). Er gilt 7 Tage und genau einmal, ein Neustart ersetzt ihn.
- **Weitere Nutzer** lädt ein Admin unter „Einstellungen → Verwaltung“ ein. Eine Registrierung ohne Einladung gibt es nicht.
- **Passkey:** Admins brauchen neben dem Passwort einen Passkey, z. B. mit Touch ID. Andere richten ihn freiwillig unter „Einstellungen → Konto“ ein. Er funktioniert nur unter der Adresse in `WEGELUST_BASE_URL` (Standard: `http://localhost:8080`), auch `127.0.0.1` ist eine andere.
- **Konto:** Dort lassen sich das Passwort ändern, alle Touren und Aufzeichnungen herunterladen und das Konto löschen.

**Testnutzer:** Ein gemeinsames Konto mit fertigen Touren und Fahrten zum Ausprobieren. Der Knopf „Demo ausprobieren“ auf der Startseite braucht kein Passwort. Es entsteht beim Start, wenn `WEGELUST_DEMO_PASSWORD` gesetzt ist, der Name steht in `WEGELUST_DEMO_USERNAME` (Standard: `demo`). Ein geändertes Passwort gilt ab dem nächsten Start, ohne Passwort verschwindet das Konto. Beim Profil `dev` heißt das Passwort `wegelust-testen`. Dateien und Bilder hochladen, das Passwort ändern und das Konto löschen geht dort nicht. Die fertigen Touren und Fahrten lassen sich nicht ändern, alles andere wird jede Stunde gelöscht.

Kommt kein Admin mehr hinein, helfen zwei Befehle auf dem Server. Sie laufen neben der Anwendung:

```sh
# Link für ein neues Passwort, gilt 24 Stunden
docker compose exec app java -jar /app/wegelust.jar passwort-link BENUTZERNAME
# Entfernt alle Passkeys, zum Beispiel nach dem Verlust der Geräte
docker compose exec app java -jar /app/wegelust.jar passkeys-entfernen BENUTZERNAME
```

#### Verpflegung und Übernachtungen

Die Orte kommen aus [OpenStreetMap](https://www.openstreetmap.org/copyright). Wegelust lädt dafür Auszüge von [Geofabrik](https://download.geofabrik.de), sucht mit `osmium` die passenden Orte und die Trails für Mountainbikes heraus und speichert sie in der eigenen Datenbank. Eine Suche verlässt den Rechner deshalb nicht.

Orte mit einem Siegel für Radfahrer (`bettundbike=yes` oder `bike_friend=yes`) werden bei jeder Suche bevorzugt und sind gekennzeichnet. Wo Wegelust selbst einen Ort auswählt, darf eine solche Unterkunft 1 km weiter entfernt sein als andere, Verpflegung 250 m. In OpenStreetMap haben das nur wenige. Ohne Kennzeichnung ist also nichts darüber bekannt. Campingplätze mit Platz für Zelte (`tents=yes`) gehen anderen vor. Weggelassen wird deshalb nichts, auch nicht bei `tents=no`, denn die Angaben können falsch oder veraltet sein.

Beim ersten Start beginnt der Import von selbst:

| Start mit | Regionen | Dauer |
|---|---|---|
| Docker (`--profile app`) | Deutschland, Österreich, Schweiz, Elsass, Lothringen, Franche-Comté | lädt fast 7 GB |
| Profil `dev` | nur Regierungsbezirk Karlsruhe | ein bis zwei Minuten |

Bis der Import einer Region fertig ist, gibt es dort keine Orte. Führt eine Route durch ein Gebiet ohne Daten, sagt Wegelust das. Routen gibt es unabhängig davon überall, wo Routingdaten geladen sind (siehe [Starten](#starten)). Einmal im Monat lädt Wegelust alle Regionen neu, sofern es dann läuft.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_PLACES_DEFAULT_REGIONS` | `dach,alsace,lorraine,franche-comte` | Regionen für den ersten Start, mit den IDs aus dem [Verzeichnis](https://download.geofabrik.de/index-v1-nogeom.json) |
| `WEGELUST_PLACES_RESERVE` | `15GB` | Platz, der nach dem Laden eines Auszugs frei bleiben muss |
| `WEGELUST_PLACES_UPDATE_CRON` | `0 0 3 2 * *` | Zeitpunkt der Aktualisierung, `-` schaltet sie aus |

Mit dem Profil `dev` läuft `osmium` in einem Container (Dienst `osmium` in `compose.yaml`), es muss also nicht installiert sein.

#### Suche nach Adressen und Orten

Start, Ziel und Zwischenziele lassen sich beim Planen suchen: Adressen, Straßen, Gebäude, Orte, Berge, Postleitzahlen und Koordinaten wie `49.4797, 8.4699`. Eine neue Planung beginnt am eigenen Standort, wenn der Browser ihn schon freigegeben hat, sonst am Zuhause. Bevor man tippt, stehen dort das Zuhause und häufige Starts oder Ziele. Wegelust erkennt sie aus den Fahrten des letzten Jahres: Zuhause ist, wo von den letzten 30 Tagen mit Fahrten mehr als die Hälfte beginnt und auch endet, ab 10 solchen Tagen. Unter „Einstellungen > Touren“ lässt es sich eintragen oder ändern. Was dort eingetragen ist, gilt immer. Beginnen die Fahrten später meist woanders, fragt Wegelust einmal, ob das das neue Zuhause ist. In einer Tour steht nur der Name der Straße. Unter den Treffern steht, in welchem Bereich gesucht wird. Dafür läuft [Photon](https://github.com/komoot/photon) als eigener Dienst. Seine Datenbank baut ein Skript, für genau die Regionen, die in der Verwaltung stehen:

```shell
brew install zstd
scripts/build-search-data.sh
docker compose up -d photon
```

Die Datenbank von Wegelust muss dabei laufen, denn dort stehen die Regionen. Wie lange es dauert, hängt von ihnen ab: Für Deutschland, Österreich, die Schweiz und das Elsass sind es etwa eine Stunde und vorübergehend bis zu 25 GB, danach bleiben 11 GB in `data/photon`. Geladen werden immer ganze Länder, auch für eine kleine Region. Ohne diese Daten sagt das Suchfeld, dass die Suche nicht erreichbar ist. Alles andere funktioniert.

Die Daten werden nicht von selbst neuer, das Skript soll einmal im Monat laufen. Läuft Photon auf diesem Rechner, startet das Skript es danach neu. Die vorige Datenbank löscht es. Wie sie auf den Server kommen, steht in [docs/ONLINE.md](docs/ONLINE.md#daten-für-die-suche-nach-orten). Sind sie älter als zwei Monate oder fehlt ihnen eine Region, erscheint in der Verwaltung ein Hinweis.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_GEOCODING_URL` | `http://localhost:2322` | Adresse von Photon |
| `WEGELUST_GEOCODING_DIRECTORY` | `data/photon` | Verzeichnis mit seinen Daten, nur um zu zeigen, für welche Regionen sie gelten |

#### Satellitenbilder

Die Satellitenbilder von Esri sind ausgeschaltet, bis ein Admin unter „Einstellungen → Verwaltung → Karten“ einen API-Key einträgt. Dort steht auch, wie man ihn bekommt. 30 Tage vor dem Ablauf erscheint in der Verwaltung ein Hinweis.

Ohne Key ist die Nutzung nicht eindeutig erlaubt. `WEGELUST_MAP_SATELLITE_ENABLED=true` schaltet die Bilder trotzdem ein, das Profil `dev` ebenfalls. Bitte prüfe vorher die Nutzungsbedingungen von Esri.

#### Rechenzeit für „Neues entdecken“

Wegelust berechnet Runden, bis die Zeit um ist, und zeigt die besten der bis dahin fertigen. Ein langsamer Rechner vergleicht also weniger Runden. Lange Runden bekommen mehr Zeit, z. B. 60 Sekunden bei 300 km. Passt bis dahin keine zu Länge und Höhenmetern, rechnet Wegelust weiter, bis es eine gibt oder die Höchstzeit erreicht ist.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_SUGGESTIONS_TIME_BUDGET` | `20s` | Zeit für die Berechnung der Runden bis 100 km, bei längeren entsprechend mehr. Andere Wege für eine Route oder einen Abschnitt unter 60 km bekommen weniger, mindestens 30 % |
| `WEGELUST_SUGGESTIONS_MAX_TIME_BUDGET` | `110s` | Höchstzeit, wenn noch keine Runde passt |
| `WEGELUST_SUGGESTIONS_MAX_CANDIDATES` | `150` | Höchstzahl berechneter Runden, oder Wege für einen Abschnitt |
| `WEGELUST_SUGGESTIONS_SUPPLY_BUDGET` | `30s` | Zusätzliche Zeit für die Suche nach Verpflegung |
| `WEGELUST_BROUTER_PARALLELISM` | `0` | Gleichzeitige Berechnungen, höchstens 4. `0` richtet sich nach den CPU-Kernen |

#### Wie Mehrtagestouren entstehen

1. **Raster:** Wegelust legt Punkte in ein Raster um die Luftlinie zwischen Start und Ziel. Je mehr Kilometer pro Tag erlaubt sind, desto breiter ist es, höchstens 42 % der Luftlinie auf jeder Seite. Jeder Punkt ist bei jeder Berechnung zufällig etwas verschoben, deshalb führen die Wege durch andere Täler und Orte.
2. **Abschnitte:** BRouter berechnet die Strecken zwischen benachbarten Punkten, passend zu Rad und Wegen.
3. **Wege:** Aus den Abschnitten setzt Wegelust ganze Wege zusammen: kurze, flache und solche mit vielen Höhenmetern. Punkte rücken dabei ins Tal oder auf die Höhe, und überflüssige fallen weg. Jeder Abschnitt führt Richtung Ziel, deshalb gibt es keine Schleifen.
4. **Vorauswahl:** Bis zu 3 kurze oder flache Wege bleiben übrig, dazu bis zu 5 zufällige aus allen, die in Summe den Höchstwerten nahe kommen. Nahe heißt: mindestens 85 % so nah wie der beste. Reichen diese nicht, füllen die nächstbesten auf.
5. **Tage:** Für diese Wege sucht Wegelust Übernachtungen und teilt die Tage ein. Fahrradfreundliche dürfen dabei etwas weiter vom Weg entfernt sein. Wege ohne passende Übernachtungen scheiden aus. Wege mit zu bergigen Tagen auch, solange es andere gibt.
6. **Auswahl:** „Direkt“ ist der kürzeste Weg. Dazu kommen bis zu 3 Vorschläge aus den zufälligen Wegen, deren Tage den Höchstwerten nahe kommen, mindestens drei Viertel so nah wie der beste. Wege, die zu mehr als 80 % gleich sind, erscheinen nur einmal. Vorschlag 1 liegt den Höchstwerten am nächsten. Länge und Höhenmeter zählen gleich viel, ähnliche Tage sind ein kleiner Vorteil.

Geplant wird mit bis zu 10 % über den Höchstwerten. Erst danach entsteht die endgültige Route über die Übernachtungen, deshalb kann sie etwas stärker abweichen: bei der Länge höchstens 15 %, bei den Höhenmetern ohne feste Grenze. Abweichungen sind markiert.

Dieselben Angaben noch einmal zu berechnen bringt deshalb andere Vorschläge. Auch „Direkt“ kann sich leicht ändern. Gibt es nur wenige gute Wege, etwa bei knappen Höchstwerten oder in engen Tälern, ähneln sich die Vorschläge trotzdem.

#### Rechenzeit für Mehrtagestouren

Auch hier vergleicht ein langsamer Rechner weniger Wege.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_TRIPS_TIME_BUDGET` | `60s` | Zeit für die Berechnung, drei Viertel davon für den Vergleich der Wege |
| `WEGELUST_TRIPS_POI_BUDGET` | `40s` | Längste Wartezeit auf Übernachtungen und auf Verpflegung |

Der Umsetzungsplan steht in [docs/PLAN.md](docs/PLAN.md).

## Auf einem Server

Alles dafür liegt in `deploy/`. Die Einrichtung und was vor der ersten Einladung zu tun ist, steht in [docs/ONLINE.md](docs/ONLINE.md#phase-e-deployment).

Startseite, Impressum (`/impressum`) und Datenschutzerklärung (`/datenschutz`) sind ohne Anmeldung erreichbar. Wer Wegelust selbst betreibt, ändert Name, E-Mail-Adresse und Anbieter des Servers in `legal-notice.html` und `privacy.html`.

`WEGELUST_MAP_CYCLE_ROUTES_ENABLED=false` schaltet die Ebene „Radrouten“ ab.

## Fremde Dienste und Daten

Wegelust nutzt Dienste und Daten von anderen. Für sie gelten eigene Lizenzen und Nutzungsbedingungen.

| Dienst | Wofür | Zugriff |
|---|---|---|
| [OpenStreetMap](https://www.openstreetmap.org/copyright) | Daten für Karte, Routen und Orte (ODbL) | über die folgenden Dienste |
| [OpenFreeMap](https://openfreemap.org) | Standardkarte, Ebene „MTB-Trails“ | Browser |
| [Waymarked Trails](https://cycling.waymarkedtrails.org) | Ebene „Radrouten“ | Browser, wenn eingeblendet |
| [Mapterhorn](https://mapterhorn.com/attribution) | Höhendaten für „Relief“, „Höhenlinien“ und „3D-Gelände“ | Browser, wenn eingeblendet |
| [Esri World Imagery](https://www.arcgis.com/home/item.html?id=10df2279f9684e4a9f6a7f08febac2a9) | Satellitenbilder | Browser, wenn eingeschaltet und ausgewählt |
| [Geofabrik](https://download.geofabrik.de) | Auszüge von OpenStreetMap für Verpflegung, Übernachtung und Trails | Server, nur beim Import |
| [Photon](https://github.com/komoot/photon) | Suche nach Adressen und Orten | läuft lokal, nur die Daten werden geladen (von [GraphHopper](https://download1.graphhopper.com/public/)) |
| [BRouter](https://brouter.de) | Routenberechnung | läuft lokal, nur die Routingdaten werden geladen |

Dienste, auf die der Browser zugreift, sehen die IP-Adresse und den Kartenausschnitt. Orte und Routen berechnet und sucht Wegelust selbst, dafür verlässt keine Position und kein Suchtext den Rechner.

## Lizenz

Wegelust steht unter der [GNU Affero General Public License, Version 3](LICENSE). Die mitgelieferte Bibliothek `maplibre-contour` hat eine [eigene Lizenz](src/main/resources/static/vendor/maplibre-contour-0.2.0/LICENSE).
