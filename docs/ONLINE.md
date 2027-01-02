# Plan: Wegelust im Internet

Stand: 2026-12-29. Ergänzt den [Umsetzungsplan](PLAN.md). Was davon umgesetzt ist, steht unter [Phasen](#phasen) und [Umsetzung](#umsetzung).

## Ziel

- Wegelust läuft unter https://wegelust.de auf einem netcup VPS Lite 2 G12.5s (4 x86-Kerne, 8 GB RAM, 160 GB) für rund 10 Leute.
- Zugang nur mit Einladung durch den Admin.
- Routen weltweit. Verpflegung und Übernachtungen für DACH und den Osten Frankreichs, weitere Regionen ergänzt der Admin.
- Ein Testnutzer mit Demodaten zum Ausprobieren.
- Deployment per GitHub Action.

Nicht enthalten: Teilen von Touren, Ansicht für kleine Bildschirme und alles unter [Später](#später).

## Entscheidungen

| Thema | Entscheidung | Begründung |
|---|---|---|
| Anmeldung | Benutzername und Passwort, Spring Security | Ohne E-Mail braucht es keine Adresse. Kein Keycloak: Für eine Anwendung mit rund 10 Nutzern wäre es ein weiterer Dienst mit über 1 GB RAM, eigenen Updates und eigener Angriffsfläche. |
| Zweiter Faktor | Passkey (WebAuthn) mit Spring Security, Pflicht für den Admin, freiwillig für alle anderen | Spring Security bringt Passkeys mit, TOTP nicht. Ein Passkey lässt sich außerdem nicht auf einer gefälschten Seite abfangen. |
| Einladung | Einmal-Link, den der Admin selbst weitergibt | Er kennt die Leute. Der Versand per E-Mail folgt später. |
| Erster Admin | Gibt es noch keinen Nutzer, steht beim Start ein Einmal-Link im Log | Kein voreingestelltes Passwort |
| Sitzungen | In der Datenbank (Spring Session JDBC) | Ein Deployment meldet niemanden ab |
| Verschlüsselung in der Datenbank | Vorerst nicht | Sie schützt nur Kopien der Datenbank, nicht den Server selbst, denn dort liegt auch der Schlüssel. Ohne Backups gibt es kaum Kopien. Wird mit dem Backup neu bewertet. |
| Orte | Tabelle in PostgreSQL, Import aus Geofabrik-Auszügen. Overpass entfällt. | In den 5,7 GB des Overpass-Servers für DACH stecken nur rund 520.000 Orte. Nichts geht mehr an fremde Server. |
| Routing | BRouter mit allen 1142 Kacheln, 10,1 GB | Neue Kacheln findet BRouter ohne Neustart (getestet) |
| HTTPS | Caddy | Holt und erneuert Zertifikate selbst |
| Vorhandene Daten | Werden nicht übernommen | Es gibt noch keine. Die Migration bricht ab, wenn `tour` oder `recording` nicht leer ist, damit nichts verloren geht. |

## Benutzerverwaltung

### Einladung

1. Der Admin legt unter „Verwaltung → Nutzer“ eine Einladung an, mit einer Notiz, für wen sie ist.
2. Wegelust zeigt einen Link mit einem zufälligen Token (32 Byte) zum Kopieren. Er gilt 7 Tage und genau einmal. In der Datenbank steht nur der SHA-256-Hash, der Link ist deshalb nur dieses eine Mal zu sehen.
3. Der Link öffnet ein Formular für Benutzername und Passwort.
4. Erst das Absenden legt den Account an und verbraucht das Token. Das bloße Öffnen nicht, denn Messenger rufen Links für eine Vorschau vorab auf.

Wer den Link hat, kann ihn einlösen. Der Admin sieht, welcher Account daraus entstanden ist, und kann offene Einladungen zurückziehen. Eine Registrierung ohne Einladung gibt es nicht. Einzige Ausnahme beim Zugang ist der [Testnutzer](#testnutzer).

**Passwort vergessen:** Der Admin erzeugt auf dieselbe Weise einen Link für ein neues Passwort. Er gilt 24 Stunden.

### Funktionen

| Wer | Was |
|---|---|
| Admin | Einladen, Einladung zurückziehen, Link für ein neues Passwort erzeugen, Nutzer sperren und löschen, Regionen verwalten |
| Alle | Anmelden, abmelden, Passwort ändern, alle eigenen Daten exportieren, Account löschen |

Der Admin sieht in der Oberfläche keine Touren anderer. Den letzten Admin kann niemand sperren oder löschen. Vergisst er sein Passwort, erzeugt ein Befehl auf dem Server einen Link.

### Regeln

- Sperren, Löschen und ein neues Passwort beenden alle Sitzungen des Nutzers.
- Passwörter mindestens 12 Zeichen, gespeichert als Argon2id oder bcrypt. Fehlversuche werden pro Account und IP gebremst.
- Cookies `Secure`, `HttpOnly`, `SameSite=Lax`. CSRF-Schutz bleibt an.
- Links entstehen aus der konfigurierten Adresse (`WEGELUST_BASE_URL`), nie aus dem `Host`-Header.
- Seiten mit Token laden nichts von fremden Servern und senden keinen Referrer.

### Umbau im Code

- **Besitzer:** Jede Abfrage auf Nutzerdaten filtert nach `user_id`. Eine fremde ID ergibt 404. Betroffen sind `TourRepository`, `RecordingRepository`, `SettingsRepository`, `RememberedRepository` und `PoiRepository`.
- **Tabelle `poi`:** Sie gilt heute für alle gemeinsam, und jeder Client kann ihre Einträge überschreiben, auch die Website. Sie wird pro Nutzer geführt.
- **Caches:** `HeatmapService` und `TourOverviewService` halten einen Stand für alle. Künftig pro Nutzer, nach 30 Minuten ohne Nutzung verworfen. `RecordingsChanged` bekommt die `user_id`.
- **Suchen:** `SuggestionService` und `TripService` kennen nur eine laufende Suche. Sie wird pro Sitzung verwaltet, auch für Fortschritt und Abbrechen.
- **Last:** Nur eine große Suche rechnet gleichzeitig, weitere warten mit einem Hinweis. Sie nutzt höchstens 3 der 4 BRouter-Threads, damit das Planen flüssig bleibt.
- **JavaScript:** `api.js` und `views.js` senden das CSRF-Token mit. Bei abgelaufener Sitzung antwortet `/api` mit 401, und die Seite bittet um Anmeldung, ohne die geplante Route zu verwerfen.
- **Import:** Obergrenze für den Speicher pro Nutzer, z. B. 1 GB. Bisher sind 500 MB pro Anfrage erlaubt.

### Schema

| Tabelle | Änderung |
|---|---|
| `app_user` | neu: Benutzername (eindeutig, ohne Groß- und Kleinschreibung), Passwort-Hash, Rolle, Status, Zeitpunkte |
| Passkeys | neu: Tabellen von Spring Security mit den öffentlichen Schlüsseln |
| `one_time_link` | neu: Hash des Tokens, Art (Einladung, neues Passwort), Notiz, Ablauf, Nutzer |
| `tour`, `recording` | `user_id`. `content_hash` ist nur noch pro Nutzer eindeutig. |
| `poi` | `user_id` wird Teil des Schlüssels |
| `settings`, `trip_form` | eine Zeile pro Nutzer statt einer für alle |
| `map_key` | neu: API-Key von Esri mit Ablaufdatum |
| `region`, `place` | neu, ohne Nutzer, siehe unten |

Wird ein Account gelöscht, verschwinden alle seine Zeilen. Logs sind höchstens 14 Tage alt, auch über Deployments hinweg. Sie enthalten weder Koordinaten noch Tokens, das gilt auch für die Fehlermeldungen von BRouter. Einzige Ausnahme ist der Link für den ersten Admin.

## Testnutzer

Jeder kann Wegelust mit fertigen Touren ausprobieren, über den Knopf „Demo ausprobieren“ auf der Startseite. Passwort und Einladung sind dafür nicht nötig. Der Knopf erscheint nur, wenn es den Testnutzer gibt und er nicht gesperrt ist. Ihn zu sperren ist also der Notausschalter.

- `WEGELUST_DEMO_USERNAME` und `WEGELUST_DEMO_PASSWORD` legen den Nutzer beim Start an. Ohne Passwort gibt es ihn nicht. Auf dem Server steht es in der geschützten Konfiguration, ein geändertes Passwort gilt ab dem nächsten Start. Das Profil `dev` bringt eines mit.
- Er ist nie Admin. Der Admin kann ihn sperren wie jeden anderen.

### Ein Konto für mehrere Leute

- **Gesperrt:** Passwort ändern, Account löschen, GPX und Bilder hochladen, Touren öffentlich teilen. Hochgeladene Fahrten könnten Wohnorte verraten, und alle anderen würden sie sehen.
- **Erlaubt:** alles andere, auch eigene Touren planen, ändern und löschen. Jede Stunde werden sie gelöscht und die Einstellungen zurückgesetzt.
- **Mehrtagestouren** kann der Testnutzer nicht planen, speichern oder bearbeiten, nur die fertige ansehen. Der Modus ist ausgegraut, damit zu sehen ist, dass es ihn gibt.
- **Die fertigen Touren und Fahrten** kann niemand umbenennen oder löschen. Wer eine solche Tour bearbeitet, speichert eine neue. Bei jedem Start der Anwendung werden sie neu angelegt.
- Ein Hinweis auf jeder Seite sagt: Andere sehen, was hier gespeichert wird, und jede Stunde wird es gelöscht.
- Suchen werden pro Sitzung verwaltet, nicht pro Nutzer. Sonst würden sich Leute mit demselben Konto die Suche abbrechen.
- Fehlversuche bremsen hier nur die IP, damit niemand das Konto für alle blockiert.
- Alle Sitzungen des Testnutzers zusammen haben höchstens eine große Suche in der Warteschlange, damit Eingeladene Vorrang haben.
- Rechnet gerade eine Suche des Testnutzers, bricht sie ab, sobald jemand mit eigenem Konto sucht. Eine Meldung erklärt das.
- Beim Planen gelten die zwei gleichzeitigen Berechnungen pro Sitzung. Alle Sitzungen zusammen belegen höchstens die Hälfte der Threads für BRouter, auch wenn sie eine Fahrt oder einen Import nachplanen, und haben höchstens 30 offene Berechnungen.
- Die Suche nach POIs, Übernachtungen und Adressen sowie Hinweise und Wetter zur Fahrt teilen sich alle Sitzungen des Testnutzers: Zwei solche Anfragen laufen gleichzeitig, höchstens 14 warten. Dazu kommen höchstens 300 Suchen nach Adressen pro Minute.

### Demodaten

Die Strecken verlaufen auf echten Straßen und Wegen. BRouter hat sie berechnet, Längen und Höhenmeter sind geprüft:

| Tour | Rad | Länge | Höhenmeter |
|---|---|---|---|
| Karlsruhe: Turmberg | Rennrad | 39 km | 235 |
| Karlsruhe: Rheinauen | Gravel | 53 km | 43 |
| Karlsruhe: Hardtwald und Bruchsal | Gravel | 56 km | 11 |
| Karlsruhe: Albtal und Dobel | Rennrad | 78 km | 823 |
| Karlsruhe: Südpfalz | Rennrad | 88 km | 318 |
| Karlsruhe: Kraichgau | Rennrad | 86 km | 553 |
| Karlsruhe: Kaltenbronn | Rennrad | 114 km | 1417 |
| Schweiz: Emmental | Rennrad | 65 km | 612 |
| Schweiz: Klausenpass | Rennrad | 61 km | 1556 |
| Schweiz: Furka, Grimsel, Susten | Rennrad | 121 km | 3687 |
| Österreich: Großglockner | Rennrad | 37 km | 1575 |
| Österreich: Bregenzerwald und Hochtannberg | Rennrad | 79 km | 1688 |
| Österreich: Silvretta | Rennrad | 80 km | 1457 |

- Dazu kommen eine Mehrtagestour ab Karlsruhe und einige gemerkte Orte.
- **Fahrten:** rund 25 über zwei Jahre, die meisten um Karlsruhe und mehrere auf denselben Wegen, damit Heatmap und „neue Wege“ etwas zeigen. Zeiten, Pausen und leichte GPS-Abweichungen sind erzeugt. Es sind also keine wirklich gefahrenen Aufzeichnungen.
- Die Daten liegen fertig im Repository, geplante Touren als JSON, damit sie sich im Planer bearbeiten lassen, Fahrten als GPX. Ein Skript hat sie erzeugt und liegt daneben. Das Anlegen braucht weder BRouter noch Internet.
- Vor dem Übernehmen wird jede Strecke auf der Karte angesehen, z. B. auf Umwege und gesperrte Straßen.

## Orte in der Datenbank

### Import einer Region

1. Der Admin wählt eine Region aus dem [Verzeichnis von Geofabrik](https://download.geofabrik.de/index-v1-nogeom.json) (derzeit 554). Freie Adressen sind nicht möglich.
2. Wegelust prüft den freien Platz: Größe des Auszugs plus 15 GB Reserve.
3. Herunterladen, Prüfsumme vergleichen.
4. `osmium tags-filter` mit den Filtern aus `compose.yaml`, danach `osmium export`. Beides läuft im Container der Anwendung.
5. Java bestimmt Art, Mittelpunkt und Radius und schreibt in eine Zwischentabelle.
6. Eine Transaktion ersetzt die Orte der Region. Bis dahin gilt der alte Stand.
7. Der Auszug wird gelöscht, auch nach einem Fehler.

Es läuft immer nur ein Import. Die Verwaltung zeigt Schritt, Stand der Daten, Anzahl und Fehler. Nach einem Neustart beginnt ein unterbrochener Import von vorn.

### Regionen

| Region | Auszug | |
|---|---|---|
| `dach` | 6,3 GB | automatisch beim ersten Start |
| `alsace` | 133 MB | automatisch beim ersten Start |
| `lorraine`, mit dem Westen der Vogesen | 173 MB | automatisch beim ersten Start |
| `franche-comte`, mit dem französischen Jura | 126 MB | automatisch beim ersten Start |
| übrige Regionen Frankreichs | je 35 bis 540 MB | bei Bedarf, einzeln wählbar |
| `japan` | 2,6 GB | Beispiel für später |

Die Voreinstellung steht in `WEGELUST_PLACES_DEFAULT_REGIONS`. Zum Entwickeln genügt eine kleine Region. Aktualisiert wird monatlich nachts, eine Region nach der anderen.

### Suche

- `place` hat einen Index auf den Kacheln aus `Tile`. Eine neue Implementierung von `PoiProvider` ersetzt `OverpassClient`.
- Regionen überschneiden sich an Grenzen, doppelte Orte werden beim Lesen entfernt.
- Zu jeder Region wird ihr Umriss gespeichert. Führt eine Route durch ein Gebiet ohne Daten, sagt Wegelust das, statt „nichts gefunden“ zu melden.
- Die Erkennung der Arten zieht aus `OverpassClient` in eine eigene Klasse um. IDs wie `way/123` bleiben gleich.
- Das Auslassen von Anfang und Ende der Route entfällt, denn keine Anfrage verlässt mehr den Server.
- Für Japan kommt `shop=convenience` dazu. Es muss vor dem Import im Filter stehen, deshalb gleich zu Beginn.

**Abnahme:** Der vorhandene Overpass-Server für DACH dient als Vergleich. Für mehrere Testgebiete müssen beide dieselben Orte liefern, Unterschiede müssen erklärbar sein. Erst danach entfallen `OverpassClient` und der Dienst in `compose.yaml`.

## BRouter weltweit

- `download-segments.sh` bekommt die Option `--all` und liest die Liste der Kacheln vom Server. Geladen wird nacheinander, um brouter.de zu schonen.
- Auf dem Server läuft das Skript einmal bei der Einrichtung und danach monatlich als systemd-Timer. Es lädt nur geänderte Kacheln und tauscht jede in einem Schritt aus.
- Die Kacheln werden nicht mit deployt.

## Satellitenbilder

Ausgeschaltet, bis der Admin unter „Verwaltung → Karten“ einen API-Key von Esri einträgt. Ein eigener Dienst ist nicht nötig, der Browser lädt die Bilder direkt bei Esri.

- **Account:** ArcGIS Location Platform. 2 Millionen Kacheln pro Monat sind frei, das genügt für 10 Leute bei Weitem. Die Abrechnung darüber hinaus ist anfangs aus und bleibt es, dann entstehen keine Kosten.
- **Adresse:** Mit Key kommen die Bilder von `ibasemaps-api.arcgis.com` statt von `server.arcgisonline.com`, der Key hängt als `token` an.
- **Der Key ist im Browser sichtbar**, das ist bei Esri so vorgesehen. Er wird deshalb bei Esri auf `https://wegelust.de` beschränkt und bekommt nur das Recht für Basiskarten. Damit die Beschränkung wirkt, muss der Browser die Herkunft mitsenden (`Referrer-Policy: strict-origin-when-cross-origin`). Seiten mit Einmal-Link sind davon ausgenommen.
- **Ablauf:** Der Key gilt höchstens ein Jahr. Die Verwaltung speichert das Ablaufdatum und warnt 30 Tage vorher. Lehnt Esri den Key ab, zeigt Wegelust die Standardkarte mit einem Hinweis.
- **Quellenangabe:** Esri verlangt die Nennung von Esri und den Datenquellen. Der genaue Wortlaut ist beim Umsetzen zu prüfen.
- Der Key steht in der Datenbank, nicht in Git. Er wird beim Eintragen mit einer Kachel getestet.
- Zum Entwickeln bleibt `WEGELUST_MAP_SATELLITE_ENABLED` wie bisher.

## Kartendienste

Geprüft am 2026-12-29:

| Dienst | Ergebnis |
|---|---|
| OpenFreeMap | Erlaubt, auch kommerziell. Kein Limit, keine garantierte Verfügbarkeit. |
| [Mapterhorn](https://mapterhorn.com/faq/) | Erlaubt, auch kommerziell. Derzeit kein Limit. Die Quellen müssen genannt werden, ein Link auf die Liste genügt und ist vorhanden. |
| Waymarked Trails | **Nur für nicht kommerzielle Open-Source-Anwendungen**, laut [Beitrag von „Lonvia“](https://community.openstreetmap.org/t/find-cycle-routes-near-you-try-my-android-app-built-on-osm/149188) vom 2026-10-23. Werbung und Affiliate-Links gelten als kommerziell. Zugriffe in Maßen, der Browser muss die Herkunft mitsenden. |

Wegelust ist nicht kommerziell und steht unter der AGPL, aber das Repository ist privat. Bis es öffentlich ist, ist die Bedingung für Waymarked Trails nicht sicher erfüllt. Entschieden: Die Ebene „Radrouten“ bleibt trotzdem an. Sie bekommt einen Schalter in der Konfiguration, um sie bei Einwänden sofort abzuschalten.

## Server

```
Internet ── 80/443 ── Caddy ── app ─┬─ postgres
                                    └─ brouter (Kacheln, nur lesend)
app ── ausgehend ── Geofabrik
```

Nur Caddy ist von außen erreichbar. Alle anderen Dienste haben keine Ports auf dem Host.

| | RAM-Grenze | Platte |
|---|---|---|
| System, Docker-Images | | ca. 10 GB |
| Swap | | 4 GB |
| app, mit `osmium` | 3,75 GB, davon Java 1 GB | |
| brouter | 1,5 GB, davon Java 1 GB | 10,1 GB |
| photon | 1 GB, davon Java 0,5 GB | 11 GB, beim Wechsel der Daten bis 33 GB |
| postgres | 1 GB | ca. 1 GB |
| Import, vorübergehend | in app enthalten | ca. 7 GB |
| **Summe** | **7,25 GB** | **ca. 66 GB von 160** |

Der Speicherbedarf von `osmium` und die Größe der Orte sind gemessen, siehe [Messwerte](#messwerte).

### Einmalig einrichten

1. VPS Lite 2 G12.5s bei netcup mit Debian anlegen.
2. DNS-Einträge (A, AAAA) für `wegelust.de` und `www.wegelust.de` auf den Server. `www` leitet auf `wegelust.de` um.
3. `deploy/setup-server.sh` ausführen. Es richtet Docker, Swap, die Firewall (nur 22, 80 und 443), automatische Sicherheitsupdates, die Nutzer und den Timer ein. SSH nur mit Schlüssel.
4. Auf dem Server das Datenbankpasswort und das Passwort des Testnutzers erzeugen und den Lesezugriff auf die Registry eintragen.
5. BRouter-Kacheln laden.
6. Erstes Deployment starten. Der Import der Regionen beginnt von selbst, der Link für den Admin steht im Log der Anwendung.
7. Daten für die Suche nach Orten bauen und hochladen, siehe [unten](#daten-für-die-suche-nach-orten).

### Daten für die Suche nach Orten

Einmal im Monat, und wenn eine Region dazugekommen ist, auf dem eigenen Rechner:

```shell
scripts/build-search-data.sh --upload
```

Der Server ist der Host `wegelust` aus der eigenen SSH-Konfiguration.

Das Skript lädt die Daten, baut die Datenbank, prüft sie mit Testsuchen und lädt sie hoch. Erst wenn sie vollständig auf dem Server liegt, startet Photon damit neu. Die Suche fällt dafür einige Sekunden aus. Startet Photon nicht, gilt wieder die vorige Datenbank, sie bleibt bis zum nächsten Wechsel liegen.

- **Beim ersten Mal** zuerst deployen, dann hochladen, denn vorher gibt es Photon auf dem Server nicht. Bis dahin sagt das Suchfeld, dass die Suche nicht erreichbar ist.
- **Auf dem Server** muss `rsync` installiert sein. `setup-server.sh` erledigt das. Ist er schon länger eingerichtet, einmal von Hand: `sudo apt-get install rsync`
- **Bricht das Hochladen ab** oder startet Photon nicht, lädt `scripts/build-search-data.sh --only-upload` die fertigen Daten noch einmal hoch, ohne sie neu zu bauen. Warum Photon nicht startet, zeigt auf dem Server `docker compose logs photon` in `/opt/wegelust`.
- **Ein Deployment** gelingt auch, wenn Photon nicht startet. Im Log steht dann eine Warnung.
- **Eine neue Region** in der Verwaltung hinzufügen und den Import abwarten. Dann zeigt die Verwaltung den Hinweis, dass sie der Suche fehlt, bis das Skript noch einmal gelaufen ist. Es fragt den Server, welche Regionen er hat. Die Texte im Suchfeld und in der Hilfe richten sich danach.
- **Außerhalb von Europa** kennt das Skript die Daten nicht. Dafür müssten `DATA`, `OTHER_NAMES` und die Adresse erweitert werden, siehe `scripts/search-data.py`.

Ist die Datenbank älter als zwei Monate, sieht der Admin einen Hinweis.

## Schutz vor Angriffen

### Einbruch

- Ohne Anmeldung erreichbar sind nur Startseite, Demo, Anmeldung, Einmal-Links, geteilte Touren und Fahrten (`/geteilt/…`), Rechtliches und statische Dateien. Alles andere ist standardmäßig gesperrt, ein Test prüft das für jeden Endpunkt.
- Der Admin meldet sich mit Passwort und Passkey an. Er richtet mindestens zwei ein, z. B. Laptop und Handy. Sind alle verloren, setzt ein Befehl auf dem Server sie zurück. Der Testnutzer kann keine Passkeys einrichten.
- SSH nur mit Schlüssel, kein Login als root. Datenbank, BRouter und Photon haben keine Ports auf dem Host.
- Container laufen ohne root und ohne zusätzliche Rechte, soweit die Images das zulassen.
- Sicherheitsupdates: Debian und Docker automatisch (nachts, mit kurzem Neustart), Abhängigkeiten und Images über Dependabot. Sie wirken erst nach einem Deployment.
- Eine Content Security Policy erlaubt nur eigene Skripte und die Kartendienste.
- Suchmaschinen dürfen nur die Startseite aufnehmen. Von allem anderen halten `robots.txt` und `noindex` sie fern. Anmeldung, Rechtliches und geteilte Touren (`/geteilt/…`) dürfen sie lesen, weil sie nur so deren `noindex` sehen. Das ist kein Schutz, bringt aber weniger Besuch.

### Überlastung

- Gegen große Angriffe auf das Netz hilft nur der Anbieter. Was netcup filtert, ist nicht geprüft.
- Anfragen pro IP sind begrenzt, bei Anmeldung und Einmal-Links besonders streng.
- Teure Berechnungen gibt es nur nach der Anmeldung, und nur eine gleichzeitig. Die Warteschlange ist begrenzt.
- RAM-Grenzen pro Container, damit ein Dienst nicht den ganzen Server mitreißt.
- Ein gezielter Angriff kann Wegelust trotzdem lahmlegen. Für 10 Leute ist das hinnehmbar. Notfalls lässt sich ein Dienst wie Cloudflare davorschalten, der dann allerdings den ganzen Verkehr mitliest.

### Zusätzliches Passwort vor der ganzen Seite

Bis Phase F abgeschlossen ist, verlangt Caddy ein gemeinsames Passwort (Basic Auth, wie `.htaccess`). Danach entfällt es: Eingeladene müssten sich sonst zweimal anmelden, und gegen Überlastung hilft es kaum. Es lässt sich mit einer Zeile wieder einschalten, falls eine Sicherheitslücke bekannt wird.

## Deployment

### Dateien

| Datei | Zweck |
|---|---|
| `.github/workflows/ci.yml` | `./mvnw verify` bei jedem Push und Pull Request |
| `.github/workflows/deploy.yml` | Deployment, von Hand gestartet |
| `deploy/compose.yaml` | Dienste auf dem Server |
| `deploy/Caddyfile` | HTTPS, Sicherheits-Header, `/actuator` gesperrt, gespeicherte Seiten, wenn die Anwendung nicht läuft |
| `deploy/save-offline-pages.sh` | Speichert diese Seiten nach jedem Start, aufgerufen von `deploy.sh` |
| `deploy/journald.conf` | Logs aller Container im Journal, nach spätestens 14 Tagen gelöscht |
| `deploy/setup-server.sh` | Einrichtung des Servers |

### Ablauf der Action

Gestartet über „Run workflow“, optional mit einem früheren Commit:

1. Tests ausführen.
2. Images für `app` und `brouter` für `linux/amd64` bauen und mit dem Commit-Hash in die GitHub Container Registry legen.
3. Compose-Datei und Caddyfile per SSH kopieren.
4. Auf dem Server die Datenbank in eine lokale Datei sichern, die letzten 3 bleiben liegen. Das hilft bei einer misslungenen Migration, ersetzt aber kein Backup.
5. `docker compose pull` und `docker compose up -d --wait`.
6. Prüfen, dass die Anmeldeseite über HTTPS antwortet. Sonst schlägt die Action fehl.

Beim Wechsel läuft die Anwendung kurz nicht, laufende Suchen brechen ab. Caddy läuft weiter und überbrückt das:

- **Startseite ohne Anmeldung, Impressum und Datenschutz** kommen sofort aus einer gespeicherten Kopie in `/opt/wegelust/offline`. Auf der Startseite fehlt dann der Knopf für die Demo.
- **Alles andere** wartet bis zu 30 Sekunden auf die Anwendung. Danach erscheint „Gleich wieder da“, und die Seite versucht es alle 10 Sekunden noch einmal. Skripte bekommen 502, das meldet der Planer selbst.

Das gilt auch, wenn die Anwendung abstürzt oder eine neue Version nicht startet. Ist der ganze Server weg, hilft es nicht.

**Zurück zur alten Version:** Action mit dem früheren Commit starten. Das klappt nur, wenn das Schema noch passt. Spalten werden deshalb erst eine Version später gelöscht, als sie überflüssig werden.

**Architektur:** Server und Runner sind beide x86, es muss nichts emuliert werden. Für einen Server mit ARM: in `deploy.yml` `platforms` auf `linux/arm64` ändern und davor `docker/setup-qemu-action` einfügen.

### Geheimnisse

| Wo | Was |
|---|---|
| GitHub Environment `production`, nur für `main` | SSH-Schlüssel, Host-Key und Adresse des Servers |
| Server, nur für root und Docker lesbar | Datenbankpasswort, Passwort des Testnutzers, Lesezugriff auf die Registry |

Wer deployen darf, kontrolliert faktisch den Server und damit alle Daten. GitHub-Accounts mit Schreibrecht brauchen deshalb 2FA.

## Phasen

Jede Phase ist für sich lauffähig und getestet.

### Phase A: CI

- [x] `ci.yml` mit `./mvnw verify`. Läuft zum ersten Mal beim Push, bis dahin nur mit `actionlint` geprüft.

### Phase B: Orte in der Datenbank

- [x] Erkennung der Arten aus `OverpassClient` herauslösen, `shop=convenience` ergänzen
- [x] Tabellen `region` und `place`, Import mit `osmium`
- [x] Neuer `PoiProvider`, Hinweis bei fehlenden Daten
- [x] Vergleich mit Overpass, Speicher und Platz messen
- [x] Overpass entfernen, README und Datenschutz anpassen

### Phase C: Nutzer

- [x] Neues Schema, Repositories mit `user_id`
- [x] Anmeldung, Sitzungen, CSRF, 401 für `/api`
- [x] Caches pro Nutzer, Suchen pro Sitzung, Warteschlange
- [x] Test für jeden Endpunkt mit ID: Nutzer B bekommt für Daten von A 404

### Phase D: Einladung und Verwaltung

- [x] Erster Admin, Einladung, Account anlegen, neues Passwort
- [x] Verwaltung der Nutzer und Regionen
- [x] Satellitenbilder mit API-Key
- [x] Passkey als zweiter Faktor, Pflicht für den Admin
- [x] Eigene Daten exportieren, Account löschen
- [x] Demodaten erzeugen und ansehen
- [x] Testnutzer mit Sperren, Hinweis und nächtlichem Zurücksetzen, Test für jede Sperre

### Phase E: Deployment

- [x] `download-segments.sh --all`
- [x] Dateien unter `deploy/`, `deploy.yml`, Dependabot
- [x] Basic Auth in Caddy, Begrenzung der Anfragen, Sicherheits-Header
- [ ] Server einrichten, erstes Deployment
- [ ] Rückkehr zur alten Version einmal ausprobieren

#### Anleitung: Server einrichten und erstes Deployment

Braucht Benjamin, denn dafür sind Konten bei netcup, beim Domain-Anbieter und bei GitHub nötig.

1. Zwei SSH-Schlüssel erzeugen, einen für sich und einen für die Action: `ssh-keygen -t ed25519 -f wegelust-deploy -N ""`
2. netcup VPS Lite 2 G12.5s bestellen (x86, Mindestlaufzeit 3 Monate, Standort Nürnberg, falls verfügbar). Debian 13 möglichst schlank installieren, eigenen Schlüssel für root hinterlegen, IPv4 und IPv6 prüfen. Die Firewall richtet das Skript in Schritt 4 ein: eingehend nur TCP 22, 80, 443 und UDP 443. Gibt es bei netcup zusätzlich eine, muss sie dieselben Ports durchlassen.
3. DNS: A und AAAA für `wegelust.de` und `www.wegelust.de`. Ohne beide bekommt Caddy kein Zertifikat.
4. Dateien kopieren und das Skript in einer Sitzung als root ausführen, die offen bleibt. Es prüft die Schlüssel und zeigt am Ende, was noch zu tun ist, und einmalig das Passwort für die ganze Seite:

   ```
   scp deploy/setup-server.sh deploy/journald.conf scripts/download-segments.sh root@SERVER:
   ssh root@SERVER
   DOMAIN=wegelust.de ADMIN_KEY="ssh-ed25519 …" DEPLOY_KEY="ssh-ed25519 …" ./setup-server.sh
   ```

5. Den Server in der eigenen `~/.ssh/config` eintragen, alle weiteren Befehle nutzen diesen Namen:

   ```
   Host wegelust
     HostName wegelust.de
     User admin
   ```

   In einem zweiten Terminal `ssh wegelust` testen. Klappt es, dort den Befehl aus der Ausgabe ausführen, der root aussperrt.
6. Kacheln laden (`systemctl start --no-block wegelust-segments`) und warten, bis sie da sind.
7. Token bei GitHub nur mit `read:packages` erzeugen und damit auf dem Server `sudo -u deploy docker login ghcr.io`.
8. GitHub: Environment `production` anlegen, nur für den Branch `main`. **Vorher prüfen:** Für private Repositories geht das laut GitHub nur mit Pro oder Team, nicht mit Free. Ohne Environment bleiben nur Secrets des Repositorys, und dann kommt jeder Workflow auf jedem Branch an den SSH-Schlüssel. Alternative: das Repository vorher öffentlich machen. Secrets: `SSH_KEY` (privater Schlüssel der Action), `SSH_HOST_KEY` (letzte Zeile der Ausgabe des Skripts, ab `wegelust.de ssh-ed25519`), `SSH_HOST` (`wegelust.de`).
9. `online` nach `main` bringen, unter Actions „Deploy“ starten.
10. Link für den Admin: `ssh wegelust`, dann `cd /opt/wegelust && docker compose logs app | grep einladung`

**Danach prüfen:** Zertifikat und Umleitung von `www`, Port-Scan von außen (`nmap -Pn wegelust.de`, nur 22, 80, 443), Neustart des Servers, Tempo der Suche. Auch über IPv6: Nach 11 falschen Anmeldungen von einem Rechner muss ein anderer sich noch anmelden können. Sonst sieht Wegelust nur die Adresse von Docker.

**Alte Version:** „Deploy“ mit dem früheren Commit starten, z. B. direkt nach dem zweiten Deployment einmal ausprobieren.

### Phase F: Vor der ersten Einladung

- [x] Impressum: Name, E-Mail-Adresse und ein Text über Wegelust. Eine Datenschutzerklärung gibt es vorerst nicht, denn die ersten Nutzer sind bekannt (Entscheidung von Benjamin).
- [x] Startseite mit Anmeldung und Demo, Datenschutzerklärung unter `/datenschutz`
- [ ] Datenschutzerklärung rechtlich prüfen. Offen sind:
  - Name, E-Mail-Adresse und Anschrift auf dem Server eintragen: `WEGELUST_LEGAL_NAME`, `WEGELUST_LEGAL_EMAIL`, `WEGELUST_LEGAL_STREET` und `WEGELUST_LEGAL_CITY` in `.env`, nie im Repository
  - Rechtsgrundlagen: Vertrag für ein kostenloses privates Angebot, berechtigtes Interesse für Karten von fremden Servern
  - ob der gemerkte Kartenausschnitt im Browser „unbedingt erforderlich“ ist
  - Sitz der Kartendienste und Übertragung in Länder außerhalb der EU
  - Auftragsverarbeitung durch netcup ergänzen, sobald der Vertrag geschlossen ist
  - zuständige Aufsichtsbehörde
- [x] Startseite für Suchmaschinen freigeben (`robots.txt` und `X-Robots-Tag`) (01.01.2027, auf Wunsch von Benjamin vor Lasttest und Sicherheitsprüfung)
- [ ] Vertrag zur Auftragsverarbeitung mit netcup
- [x] Schalter für die Ebene „Radrouten“ (siehe [Kartendienste](#kartendienste))
- [ ] Nutzungsbedingungen von Esri prüfen, falls Satellitenbilder eingeschaltet werden. Esri gehört dann auch in eine spätere Datenschutzerklärung.
- [ ] Sicherheitsprüfung des Codes und des Servers von außen (offene Ports, TLS, Header)
- [x] Basic Auth abschalten (29.12.2026, auf Wunsch von Benjamin vor den übrigen Prüfungen)
- [ ] Überwachung: Erreichbarkeit und freier Platz, über einen externen Dienst
- [x] Metriken zur Nutzung (`wegelust.usage.*`), getrennt nach Testkonto und eigenen Konten: Aufrufe der Startseite, aktive Nutzer, Anmeldungen, berechnete Routen, gespeicherte Touren. Nur Zahlen, ohne Namen und IP-Adressen. Aktive Nutzer des Testkontos zählen nur, solange ihre Sitzung besteht, also höchstens 4 Stunden. Für längere Zeiträume eignen sich die Anmeldungen
- [x] Metriken der Anwendung auf Port 8081, nur im Docker-Netz `wegelust-metrics` für das private Repository `wegelust-ops`

#### Anleitung: Was vor der ersten Einladung von Benjamin kommen muss

1. **Datenschutz:** Die offenen Punkte oben klären, bevor die Startseite beworben wird.
2. ~~**Puls in GPX-Dateien**~~ erledigt: Der Import entfernt Puls, Gewicht, Alter, Kalorien und andere Körperdaten aus GPX- und FIT-Dateien, eine Migration aus den schon gespeicherten. Bei FIT bleibt nur, was Garmin dokumentiert, siehe `FitBodyData`. Was ein neues Profil von Garmin ergänzt, fehlt also, bis es dort eingetragen ist.
3. **netcup:** Vertrag zur Auftragsverarbeitung in der Verwaltung des Kontos abschließen.
4. **Esri**, nur falls Satellitenbilder gewünscht sind: Bedingungen und Wortlaut der Quellenangabe prüfen, Key auf `https://wegelust.de` und Basiskarten beschränken, unter „Verwaltung → Karten“ eintragen. Dabei testen, ob er angenommen wird und Bilder erscheinen.
5. **Von außen prüfen:** `nmap -Pn wegelust.de` (nur 22, 80, 443), TLS mit einem Test wie SSL Labs, Header mit `curl -I`.
6. **Basic Auth abschalten:** Zeile `import password` im `deploy/Caddyfile` entfernen und deployen.
7. **Überwachung:** einen Dienst auf `https://wegelust.de/anmelden` ansetzen. Er bekommt 401, solange Basic Auth an ist. Für den freien Platz fehlt noch etwas, z. B. ein Timer, der sich bei einem solchen Dienst meldet, solange mehr als 15 GB frei sind.

## Umsetzung

Dieser Abschnitt genügt, um in einer neuen Session weiterzumachen: „Mach mit docs/ONLINE.md weiter, Rahmen wie im Plan notiert.“

### Rahmen

- Branch `online`, Phase A bis F der Reihe nach. Die Entscheidungen oben stehen fest.
- Alles bleibt lokal: nicht pushen, keinen Server anlegen, nichts bei GitHub, netcup oder im DNS ändern. Was einen Server braucht, wird nur vorbereitet.
- Kleine Commits im Stil der Historie (englisch), nach jedem läuft `./mvnw verify` durch.
- Erledigtes hier abhaken. Abweichungen, Messwerte und der nächste Schritt stehen hier. Was einen Server oder Benjamin braucht, bleibt offen und bekommt eine kurze Anleitung.
- Nach jeder Phase prüft ein unabhängiger Agent die Änderungen, bei C und D mit Schwerpunkt auf Anmeldung und Zugriff auf fremde Daten. Bestätigte Fehler werden behoben, bevor es weitergeht.
- Änderungen an der Oberfläche auch im Browser prüfen, nur für den Desktop.
- Nur anhalten, wenn es ohne Benjamin nicht weitergeht. Sonst eine sinnvolle Wahl treffen und hier notieren.
- B: Der neue Import wird mit dem lokalen Overpass-Server verglichen, bevor der entfällt. Das Docker-Volume `wegelust_overpass-data` wird nicht gelöscht. Nie gegen den öffentlichen Overpass-Server testen.
- D: Der Testnutzer mit Demodaten ist mit dem Profil `dev` sofort nutzbar. Von jeder Demo-Strecke entsteht ein Bild der Karte zum Ansehen.
- E: Die Dateien unter `deploy/` lokal mit Docker testen, Caddy mit lokalem Zertifikat. `download-segments.sh --all` nur mit wenigen kleinen Kacheln testen.
- F: Das Impressum ist ohne Anmeldung erreichbar und nennt Name und E-Mail-Adresse, aber keine Anschrift. Beides steht in der Vorlage, nicht in der Konfiguration. Eine Datenschutzerklärung kommt erst, wenn der Kreis der Nutzer größer wird.
- Am Ende bekommt Benjamin: Startbefehl, Adressen, Anmeldung als Admin und als Testnutzer, was anzusehen ist und was vor dem Push und vor dem Livegang noch fehlt.

### Stand

Phase A bis D sind fertig. E und F sind fertig, soweit es ohne Server und ohne Benjamin geht. Alles ist von unabhängigen Agents geprüft. Nächster Schritt: Benjamin probiert alles lokal aus, danach die beiden Anleitungen bei Phase E und F.

### Abweichungen und Entscheidungen beim Umsetzen

- **Actions** sind auf Commit-Hashes festgelegt, weil sich Tags nachträglich verschieben lassen. Dependabot aktualisiert sie.
- **`shop=convenience`** ist eine eigene Art „Minimarkt“ und wird wie die anderen vorausgewählt.
- **`osmium` beim Entwickeln** läuft im Container (`docker/osmium`), damit es nicht installiert sein muss. Im Image der Anwendung ist es enthalten.
- **Kleine Region mit dem Profil `dev`:** Regierungsbezirk Karlsruhe (`karlsruhe-regbez`).
- **Die voreingestellten Regionen** werden nur beim allerersten Start angelegt. Vom Admin entfernte kommen so nicht zurück.
- **Passwörter** werden mit bcrypt (Kosten 12) gespeichert, Argon2id bräuchte eine weitere Bibliothek.
- **Fehlversuche:** In 15 Minuten höchstens 10 pro IP (bei IPv6 pro /64-Netz, dazu 50 pro /48-Netz) und 30 pro Account. Die Zahl pro Account ist höher, damit nicht eine einzelne IP jemanden aussperren kann.
- **Sitzungen** enden nach 14 Tagen ohne Nutzung, die des Testnutzers nach 4 Stunden.
- **CSRF-Token** steht in einem eigenen Cookie, das die Skripte lesen dürfen. So funktioniert eine offene Seite nach einer neuen Anmeldung in einem anderen Tab weiter. Das Cookie der Sitzung bleibt `HttpOnly`.
- **Warteschlange:** Eine Suche rechnet, höchstens eine wartet, dazu eine des Testnutzers, die allen anderen den Vortritt lässt. Mehr würde länger dauern, als ein Browser wartet (5 Minuten), denn eine Suche braucht bis zu 140 Sekunden. Pro Nutzer, beim Testnutzer pro Sitzung, gibt es eine Suche, egal ob Runde oder Mehrtagestour, eine neue ersetzt die alte.
- **Rechenzeit für „Auf gut Glück“ (29.12.2026):** Auf dem Server wurde in 20 Sekunden keine Gravel-Runde von 300 km fertig. Die Zeit wächst jetzt mit der Länge, und ohne passende Runde rechnet die Suche bis zu 110 Sekunden.
- **Eigene Daten je Migration:** `V13` bricht ab, wenn es Touren oder Aufzeichnungen gibt, und lässt dann alles unverändert.
- **Einstellungen zurückgesetzt:** Gemerkte Auswahl und Einstellungen aus der Zeit ohne Nutzer gehören niemandem und werden verworfen.
- **GPX-Dateien mit mehreren Strecken** werden nicht im Original aufbewahrt, sonst läge die ganze Datei bei jeder Strecke. Der Export enthält dann Punkte, Höhen und Zeiten, aber keine weiteren Daten wie die Leistung. Höchstens 500 Strecken und 1000 Orte pro Datei.
- **Offene Seite eines anderen Nutzers:** Die Skripte schicken mit, wem die Seite gehört. Ist inzwischen jemand anderes angemeldet, lehnt der Server mit 412 ab, und die Seite lässt sich nur noch neu laden.
- **Passkeys** laufen über eigene Adressen statt über den Filter von Spring Security, denn der meldet jemanden allein mit dem Passkey an. Hier kommt er erst nach dem Passwort. Einen Passkey hinzuzufügen verlangt das Passwort, außer beim ersten eines Admins direkt nach der Anmeldung.
- **Befehle auf dem Server:** `passwort-link NAME` für ein vergessenes Passwort und `passkeys-entfernen NAME` für ein verlorenes Gerät.
- **Key von Esri:** Der Dienst für die Kacheln liefert auch bei erfundenen Keys Bilder. Deshalb prüft Wegelust einen neuen Key zusätzlich bei einem anderen Dienst von Esri. Mit einem gültigen Key ist das noch nicht getestet, dafür braucht es einen von Benjamin.
- **Demodaten:** `scripts/create-demo-data.py` erzeugt sie mit einer laufenden Anwendung. Beim Ansehen fielen Stichwege auf, weil einige Wegpunkte neben der Strecke lagen, und die Silvretta-Tour fuhr nicht über die Hochalpenstraße. Die Wegpunkte sind verlegt, die Tabelle oben nennt die neuen Werte. Emmental und Kraichgau sind jetzt echte Runden. Ob Straßen gerade gesperrt sind, z. B. Pässe im Winter, ist nicht geprüft.
- **Bilder der Demo-Strecken** liegen in `data/demo-bilder` (nicht in Git).
- **Testnutzer:** Ohne `WEGELUST_DEMO_PASSWORD` gibt es ihn nicht, ein vorhandener wird dann beim Start gelöscht. Gehört der Name schon jemandem, entsteht kein Testnutzer. Zurückgesetzt wird jede Stunde.
- **Prüfung von Phase D:** Behoben sind unter anderem: ein Passkey, der sich aus einer alten Sitzung einem Admin zuordnen ließ, ein unvollständiger Export ohne Fehlermeldung und Anmeldungen, die eine gleichzeitige Sperre überlebten. Bei jeder Anfrage wird jetzt geprüft, ob der Account noch gilt.
- **Begrenzung der Anfragen** macht die Anwendung, denn Caddy kann es nur mit einer Erweiterung und einem eigenen Image: 600 pro Minute und Adresse, 30 bei Anmeldung und Links. Bei IPv6 zählt das /64-Netz als eine Adresse, und für ein ganzes /48-Netz gilt das Fünffache. Skripte und Ähnliches zählen nicht.
- **Content Security Policy** kommt aus der Anwendung, damit sie auch beim Entwickeln gilt. `style-src-attr 'unsafe-inline'` ist für Breiten und Farben nötig, die von Daten abhängen.
- **Einstellungen auf dem Server** stehen in `/opt/wegelust/.env`, das Passwort für die ganze Seite als Hash in `site-password`. Die Versionen der Images schreibt `deploy.sh` in `compose.override.yaml`, deshalb funktioniert `docker compose` dort ohne weitere Angaben.
- **`curl --retry`** meldet in Version 8.14 (Debian 13) auch bei Fehlern Erfolg. `download-segments.sh` wiederholt deshalb selbst.
- **Kacheln:** brouter.de erzeugt sie laut Verzeichnis alle auf einmal neu. Die monatliche Aktualisierung lädt also meist alle 10 GB.
- **Impressum** steht unter `/impressum`, ist auf jeder Seite ohne Karte und in den Einstellungen verlinkt. Name, E-Mail-Adresse und Anschrift kommen aus `WEGELUST_LEGAL_…` in `.env`, auch für die Datenschutzerklärung. Ohne Name und E-Mail-Adresse startet dort nichts. Nach einer Änderung dort `docker compose up -d --wait app` und `./save-offline-pages.sh` ausführen, sonst zeigt die gespeicherte Kopie die alte.
- **Schutz vor Überlastung durch Angemeldete**, auch durch das Testkonto: höchstens 200.000 Punkte und 10.000 km pro Strecke, 5.000 km zwischen den Wegpunkten einer Route, 200.000 km pro Nutzer insgesamt. Anfragen an `/api` sind höchstens 6 MB groß (außer beim Import), und ihre Prüfung endet beim ersten Fehler. Pro Nutzer laufen zwei Berechnungen von Routen zugleich. Dasselbe gilt für die Suche nach POIs, Übernachtungen und Adressen (`WorkLimit`). Eine Route mit vielen Wegpunkten lässt immer einen Platz für andere frei und endet nach zwei Minuten.
- **Vorgemerkte Orte**, die keine Tour mehr verwendet, werden gelöscht. Nicht benutzte Einladungen verschwinden 30 Tage nach ihrem Ablauf.
- **Suche nach Geheimnissen** in der ganzen Historie mit `gitleaks`: ein Treffer, ein erfundener Key in `SatelliteImagesTest`.
- **Radrouten abschalten:** `WEGELUST_MAP_CYCLE_ROUTES_ENABLED=false`. Der Browser darf sich dann auch nicht mehr mit dem Dienst verbinden.
- **PostgreSQL:** Dependabot schlägt keine neue Hauptversion vor. Sie würde mit einer leeren Datenbank starten, der Umzug ist Handarbeit (`pg_dump`, `pg_restore`).
- Schneller testen: `./mvnw verify -DforkCount=3` verteilt die Testklassen auf drei JVMs (10 statt 15 Sekunden).
- **netcup statt Hetzner (29.12.2026):** Die günstigen Server von Hetzner waren nicht bestellbar, die übrigen zu teuer. Die Firewall richtet deshalb `setup-server.sh` mit nftables ein. Images für x86 und der Start auf x86 sind noch nicht getestet.

### Messwerte

**Vergleich mit Overpass (Phase B, 29.12.2026):** sieben Gebiete (Karlsruhe–Freiburg, Berlin, Wien, Klausen–Furka, Tirol, Hamburg–Rügen, Basel), zusammen rund 24.600 Orte.

- Bei allen gemeinsamen Orten sind Art, Name, Öffnungszeiten, Webseite, Mittelpunkt und Radius gleich.
- Nur im neuen Import: 272 Orte, alle im Elsass. Der Overpass-Server kennt nur DACH.
- Nur bei Overpass: 18 Orte (unter 0,1 %). Alle sind Relationen vom Typ `site`, `building` oder `collection`. `osmium export` gibt nur Flächen aus, also `multipolygon` und `boundary`. Hingenommen, denn sie auszuwerten wäre ein eigener Schritt für einzelne Orte.
- Eine Suche dauert 10 bis 140 ms, bei Overpass 90 bis 1200 ms.

**Import auf dem Entwicklungsrechner**, ohne das Herunterladen:

| | DACH | Elsass, Lothringen, Franche-Comté |
|---|---|---|
| Dauer | 92 s | je 2 bis 3 s |
| Orte | 283.519 | je 5.000 bis 7.000 |

- `osmium` braucht bis 2,3 GB, unabhängig von der Größe der Region und der Anzahl der Threads: Es merkt sich benötigte Knoten in einer Bitmap über alle IDs von OpenStreetMap. Zusammen mit Java (1 GB Heap) reichen 3 GB nicht sicher, deshalb 3,75 GB für `app`.
- Alle vier Regionen belegen in der Datenbank 60 MB. Der Plan ging von 520.000 Orten aus, es sind rund 300.000.

**Deployment lokal getestet (Phase E, 29.12.2026)** mit Docker Desktop (ARM64) und Caddy mit eigenem Zertifikat:

- Alle Dienste sind nach 11 Sekunden bereit. RAM im Leerlauf: app 396 MB, brouter 59 MB, postgres 54 MB, caddy 23 MB.
- Geprüft: Umleitung von HTTP und `www`, 401 ohne Passwort, `/actuator` 404, 413 bei zu großen Anfragen, Cookies mit `Secure`, gefälschtes `X-Forwarded-For` ohne Wirkung, kein Token im Log von Caddy, kein Internet für BRouter. Im Browser: Admin mit Passkey, Karte mit Radrouten und Schummerung ohne Verstoß gegen die Content Security Policy.
- `setup-server.sh` lief in einem Container mit Debian 13 zweimal durch. systemd, Swap und Docker waren dabei Attrappen.
- Nicht getestet: `deploy.sh` als Ganzes (nur die Sicherung und der Start der Dienste einzeln), die Action, der Import im Container (lokal zu wenig freier Platz) und IPv6.

## Risiken

| Risiko | Umgang |
|---|---|
| **Kein Backup:** Ein defekter Server oder ein Fehler kostet alle Daten aller Nutzer | Bewusst so entschieden. Eingeladene darauf hinweisen, der Export der eigenen Daten hilft. |
| Zugangsdaten des Testnutzers verbreiten sich | Er sieht nur Demodaten und hat bei Suchen keinen Vorrang. Passwort ändern oder Nutzer sperren. |
| VPS Lite 2 ausverkauft oder zu langsam | Hetzner CX33 (x86, ohne Änderungen) oder CAX21 (ARM, siehe [Deployment](#deployment)). Beide waren am 29.12.2026 nicht bestellbar. |
| Einladungslink gerät in falsche Hände | Nur einmal gültig, Ablauf nach 7 Tagen. Der Admin sieht neue Accounts und kann sie sperren. |
| `osmium` braucht mehr RAM als gedacht | Größere Auszüge auf dem Mac filtern oder kleinere Regionen wählen |

## Später

- **Repository öffentlich machen:** vorher die ganze Historie auf Geheimnisse prüfen (z. B. mit `gitleaks`), danach in der Hilfe auf den Quellcode verlinken. Damit ist auch die Bedingung von Waymarked Trails erfüllt.
- **Backup:** tägliche Kopie der Datenbank auf einen anderen Rechner, vor dem Hochladen verschlüsselt. Der Schlüssel darf nicht nur auf dem Server liegen. Die Wiederherstellung wird geübt. Ohne `region` und `place`, die lassen sich neu importieren.
- **E-Mail:** Einladungen und Links für ein neues Passwort verschicken. Nötig sind eine freiwillige Adresse pro Nutzer und ein externer SMTP-Anbieter über Port 587, denn Hoster sperren 25 und teils 465 oft standardmäßig. Bei netcup ist das nicht geprüft.
- ~~**Touren von Komoot übernehmen**~~ erledigt, siehe [KOMOOT-IMPORT.md](KOMOOT-IMPORT.md)
