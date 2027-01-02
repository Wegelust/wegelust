# Wegelust betreiben

Einrichtung und Einstellungen, auf dem eigenen Rechner und auf einem Server. Der schnelle Einstieg steht in der [README](../README.md#ausprobieren).

- [Einstellungen](#einstellungen)
- [Routingdaten](#routingdaten)
- [Anmeldung und Nutzer](#anmeldung-und-nutzer)
- [Verpflegung und Übernachtungen](#verpflegung-und-übernachtungen)
- [Suche nach Adressen und Orten](#suche-nach-adressen-und-orten)
- [Satellitenbilder](#satellitenbilder)
- [Version](#version)
- [Auf einem Server](#auf-einem-server)

## Einstellungen

Alle Einstellungen stehen mit ihren Standardwerten in [`application.yaml`](../src/main/resources/application.yaml) und lassen sich mit Umgebungsvariablen überschreiben: `wegelust.brouter.url` wird zu `WEGELUST_BROUTER_URL`. Mit Docker wirken nur die Variablen, die in `compose.yaml` beim Dienst `app` stehen.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_BASE_URL` | `http://localhost:8080` | Adresse im Browser. Links in Einladungen beginnen damit, und Passkeys funktionieren nur dort |
| `WEGELUST_TIME_ZONE` | `Europe/Berlin` | Zeitzone für die Anzeige. Zeiten in GPX-Dateien sind in UTC |
| `WEGELUST_DEMO_USERNAME`, `WEGELUST_DEMO_PASSWORD` | `demo`, leer | [Testnutzer](#anmeldung-und-nutzer), ohne Passwort gibt es ihn nicht |
| `WEGELUST_GARMIN_ENCRYPTION_KEY` | leer | Schaltet den Import aus Garmin Connect ein, siehe [RIDE-SYNC.md](RIDE-SYNC.md#umgang-mit-dem-key) |
| `WEGELUST_MAP_CYCLE_ROUTES_ENABLED` | `true` | Ebene „Radrouten“ |
| `WEGELUST_MAP_SATELLITE_ENABLED` | `false` | [Satellitenbilder](#satellitenbilder) ohne API-Key |
| `WEGELUST_BROUTER_URL` | `http://localhost:17777` | Adresse von BRouter |
| `WEGELUST_BROUTER_SEGMENTS_DIRECTORY` | `data/brouter/segments4` | Verzeichnis der Routingdaten, nur um ihr Alter zu zeigen |
| `WEGELUST_PLACES_…` | | [Verpflegung und Übernachtungen](#verpflegung-und-übernachtungen) |
| `WEGELUST_GEOCODING_…` | | [Suche nach Adressen und Orten](#suche-nach-adressen-und-orten) |
| `WEGELUST_WEATHER_…` | | [Wetter](#wetter) |
| `WEGELUST_LEGAL_…` | | Angaben für [Impressum und Datenschutzerklärung](#auf-einem-server) |
| `WEGELUST_SUPPORT_URL` | leer | Seite, auf der Besucher den Server [unterstützen](#unterstützung) können |
| `WEGELUST_SUGGESTIONS_…`, `WEGELUST_TRIPS_…`, `WEGELUST_BROUTER_PARALLELISM` | | Rechenzeit, siehe [VORSCHLAEGE.md](VORSCHLAEGE.md) |

Wegelust hieß früher Radtour. Umgebungsvariablen mit `RADTOUR_` am Anfang wirken nicht mehr. Auch die Datenbank und die Docker-Volumes heißen jetzt `wegelust`, vorhandene Daten ziehen nicht von selbst um.

## Routingdaten

BRouter braucht Kacheln von 5° × 5°. Ein erneuter Aufruf aktualisiert sie:

```shell
# Fast ganz Deutschland, Schweiz und große Teile Österreichs, rund 730 MB
scripts/download-segments.sh
# Einzelne Kacheln
scripts/download-segments.sh E0_N45
# Die ganze Welt, rund 10 GB
scripts/download-segments.sh --all
```

## Anmeldung und Nutzer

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

## Verpflegung und Übernachtungen

Die Orte kommen aus [OpenStreetMap](https://www.openstreetmap.org/copyright). Wegelust lädt dafür Auszüge von [Geofabrik](https://download.geofabrik.de), sucht mit `osmium` die passenden Orte und die Trails für Mountainbikes heraus und speichert sie in der eigenen Datenbank. Eine Suche verlässt den Rechner deshalb nicht.

Orte mit einem Siegel für Radfahrer (`bettundbike=yes` oder `bike_friend=yes`) werden bei jeder Suche bevorzugt und sind gekennzeichnet. Wo Wegelust selbst einen Ort auswählt, darf eine solche Unterkunft 1 km weiter entfernt sein als andere, Verpflegung 250 m. In OpenStreetMap haben das nur wenige. Ohne Kennzeichnung ist also nichts darüber bekannt. Campingplätze mit Platz für Zelte (`tents=yes`) gehen anderen vor. Weggelassen wird deshalb nichts, auch nicht bei `tents=no`, denn die Angaben können falsch oder veraltet sein.

Beim ersten Start beginnt der Import von selbst:

| Start mit | Regionen | Dauer |
|---|---|---|
| Docker (`--profile app`) | Deutschland, Österreich, Schweiz, Elsass, Lothringen, Franche-Comté | lädt fast 7 GB |
| Profil `dev` | nur Regierungsbezirk Karlsruhe | ein bis zwei Minuten |

Bis der Import einer Region fertig ist, gibt es dort keine Orte. Führt eine Route durch ein Gebiet ohne Daten, sagt Wegelust das. Routen gibt es unabhängig davon überall, wo Routingdaten geladen sind (siehe [Routingdaten](#routingdaten)). Einmal im Monat lädt Wegelust alle Regionen neu, sofern es dann läuft.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_PLACES_DEFAULT_REGIONS` | `dach,alsace,lorraine,franche-comte` | Regionen für den ersten Start, mit den IDs aus dem [Verzeichnis](https://download.geofabrik.de/index-v1-nogeom.json) |
| `WEGELUST_PLACES_RESERVE` | `15GB` | Platz, der nach dem Laden eines Auszugs frei bleiben muss |
| `WEGELUST_PLACES_UPDATE_CRON` | `0 0 3 2 * *` | Zeitpunkt der Aktualisierung, `-` schaltet sie aus |

Mit dem Profil `dev` läuft `osmium` in einem Container (Dienst `osmium` in `compose.yaml`), es muss also nicht installiert sein.

## Suche nach Adressen und Orten

Start, Ziel und Zwischenziele lassen sich beim Planen suchen: Adressen, Straßen, Gebäude, Orte, Berge, Postleitzahlen und Koordinaten wie `49.4797, 8.4699`. Eine neue Planung beginnt am eigenen Standort, wenn der Browser ihn schon freigegeben hat, sonst am Zuhause. Bevor man tippt, stehen dort das Zuhause und häufige Starts oder Ziele. Wegelust erkennt sie aus den Fahrten des letzten Jahres: Zuhause ist, wo von den letzten 30 Tagen mit Fahrten mehr als die Hälfte beginnt und auch endet, ab 10 solchen Tagen. Unter „Einstellungen > Touren“ lässt es sich eintragen oder ändern. Was dort eingetragen ist, gilt immer. Beginnen die Fahrten später meist woanders, fragt Wegelust einmal, ob das das neue Zuhause ist. In einer Tour steht nur der Name der Straße. Unter den Treffern steht, in welchem Bereich gesucht wird. Dafür läuft [Photon](https://github.com/komoot/photon) als eigener Dienst. Seine Datenbank baut ein Skript, für genau die Regionen, die in der Verwaltung stehen:

```shell
brew install zstd
scripts/build-search-data.sh
docker compose up -d photon
```

Die Datenbank von Wegelust muss dabei laufen, denn dort stehen die Regionen. Wie lange es dauert, hängt von ihnen ab: Für Deutschland, Österreich, die Schweiz und das Elsass sind es etwa eine Stunde und vorübergehend bis zu 25 GB, danach bleiben 11 GB in `data/photon`. Geladen werden immer ganze Länder, auch für eine kleine Region. Ohne diese Daten sagt das Suchfeld, dass die Suche nicht erreichbar ist. Außerdem weiß Wegelust dann nicht, in welchem Land oder Bundesland ein Ort liegt und wann dort Feiertag ist. Viele Öffnungszeiten bei der Ankunft sind dann unbekannt. Alles andere funktioniert.

Die Daten werden nicht von selbst neuer, das Skript soll einmal im Monat laufen. Läuft Photon auf diesem Rechner, startet das Skript es danach neu. Die vorige Datenbank löscht es. Wie sie auf den Server kommen, steht in [ONLINE.md](ONLINE.md#daten-für-die-suche-nach-orten). Sind sie älter als zwei Monate oder fehlt ihnen eine Region, erscheint in der Verwaltung ein Hinweis.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_GEOCODING_URL` | `http://localhost:2322` | Adresse von Photon |
| `WEGELUST_GEOCODING_DIRECTORY` | `data/photon` | Verzeichnis mit seinen Daten, nur um zu zeigen, für welche Regionen sie gelten |

## Wetter

Die Vorhersage kommt von [Open-Meteo](https://open-meteo.com). Der kostenlose Zugang braucht keine Anmeldung, ist aber nur für **nicht kommerzielle** Nutzung erlaubt. Wer mit Wegelust Geld verdient, braucht einen bezahlten Zugang oder einen eigenen Server von Open-Meteo, siehe [Bedingungen](https://open-meteo.com/en/terms).

| Variable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_WEATHER_ENABLED` | `true` | `false` blendet das Wetter für alle aus und verhindert jede Abfrage. Abfahrt, Öffnungszeiten und Tageslicht funktionieren weiter |
| `WEGELUST_WEATHER_URL` | `https://api.open-meteo.com` | Für einen eigenen Server von Open-Meteo |
| `WEGELUST_WEATHER_DAILY_LIMIT` | `8000` | Höchstzahl abgefragter Orte am Tag. Open-Meteo erlaubt 10.000, jeder Ort zählt einzeln |

Ist das Limit erreicht, fehlt zuerst das Wetter auf der Karte, dann auch das in „Gut zu wissen“. Die Metrik `wegelust.weather.cells` zählt geladene (`loaded`), fehlgeschlagene (`failed`) und wegen des Limits abgelehnte (`refused`) Orte.

## Satellitenbilder

Die Satellitenbilder von Esri sind ausgeschaltet, bis ein Admin unter „Einstellungen → Verwaltung → Karten“ einen API-Key einträgt. Dort steht auch, wie man ihn bekommt. 30 Tage vor dem Ablauf erscheint in der Verwaltung ein Hinweis.

Ohne Key ist die Nutzung nicht eindeutig erlaubt. `WEGELUST_MAP_SATELLITE_ENABLED=true` schaltet die Bilder trotzdem ein, das Profil `dev` ebenfalls. Bitte prüfe vorher die Nutzungsbedingungen von Esri.

## Version

Die Hilfe (Einstellungen → Hilfe) zeigt, aus welchem Commit Wegelust gebaut ist. Hash und Datum sind Parameter des Maven-Builds, ohne sie ist die Version unbekannt. Beim Entwickeln (IDE oder `spring-boot:run`) sind sie nicht nötig, dann ist es der Commit, auf dem `HEAD` beim Start steht. `%cI` ist der Zeitpunkt der letzten Bearbeitung des Commits:

```shell
# Docker
COMMIT_ID=$(git rev-parse --short HEAD) COMMIT_TIME=$(git log -1 --format=%cI) docker compose --profile app up -d --build
# Maven
./mvnw package -Dcommit.id=$(git rev-parse --short HEAD) -Dcommit.time=$(git log -1 --format=%cI)
```

Darunter steht, wie alt die Daten sind und woher sie kommen: Karte (aus der Adresse der Kacheln von OpenFreeMap), Routenberechnung (Datum der Dateien in `WEGELUST_BROUTER_SEGMENTS_DIRECTORY`, Standard `data/brouter/segments4`), Suche nach Orten (Datum der Daten in Photon) sowie Verpflegung und Unterkünfte (je Region).

Unter „Verfügbare Gebiete“ zeigt die Hilfe auf der Karte, für welche Regionen es Verpflegung und Unterkünfte gibt. Alles andere ist abgedunkelt. Neue Regionen erscheinen dort nach ihrem Import von selbst.

## Auf einem Server

Alles dafür liegt in `deploy/`. Die Einrichtung und was vor der ersten Einladung zu tun ist, steht in [ONLINE.md](ONLINE.md#phase-e-deployment).

Startseite, Impressum (`/impressum`) und Datenschutzerklärung (`/datenschutz`) sind ohne Anmeldung erreichbar. Wer Wegelust selbst betreibt, trägt dafür die eigenen Angaben ein. Sie gehören nicht ins Repository, auf dem Server stehen sie in `.env`:

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_LEGAL_NAME` | leer | Wer verantwortlich ist. Mit `deploy/compose.yaml` Pflicht |
| `WEGELUST_LEGAL_EMAIL` | leer | E-Mail-Adresse. Mit `deploy/compose.yaml` Pflicht |
| `WEGELUST_LEGAL_STREET`, `WEGELUST_LEGAL_CITY` | leer | Anschrift, der Ort mit Postleitzahl |

Prüfe außerdem den Text in `src/main/resources/templates/privacy.html`. Dort steht auch der Anbieter des Servers.

### Unterstützung

Kostet dich der Server Geld, kannst du Besucher um einen Beitrag bitten. Trage dafür die Adresse deiner Seite ein, zum Beispiel bei Ko-fi:

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_SUPPORT_URL` | leer | Vollständige Adresse mit `https://`. Sie erscheint auf der Startseite und unter „Einstellungen → Unterstützen“. Ohne Adresse steht davon nirgends etwas |

Das Geld geht an dich, nicht an das Projekt Wegelust.
