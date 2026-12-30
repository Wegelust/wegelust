# Fahrten übernehmen

Wie gefahrene Strecken von Garmin, Apple Watch und anderen Geräten nach Wegelust kommen. Den umgekehrten Weg, Touren auf das Garmin-Gerät, beschreibt [GARMIN-SYNC.md](GARMIN-SYNC.md).
Stand: 29.12.2026. Gebaut sind der Import von FIT-Dateien, die Erkennung doppelter Fahrten und der Abruf von Garmin. Für die Apple Watch gibt es einen Eingang und eine erste App. Die Schnittstelle von Garmin ist mit einem echten Key getestet, der Abruf in Wegelust bisher nur gegen einen nachgebauten Server.

Die Angaben sind so gekennzeichnet:

- **geprüft:** selbst mit einem echten Key gesehen
- **dokumentiert:** steht beim Anbieter
- **berichtet:** steht in einer anderen Quelle
- **Vermutung:** nicht belegt

## Entscheidungen

| Thema | Entscheidung | Begründung |
|---|---|---|
| Komoot | Keine Option | Vorgabe |
| Garmin | Abruf über die Personal API. Der Nutzer aktiviert ihn und trägt seinen API-Key in Wegelust ein. | Kein Antrag bei Garmin nötig (**berichtet**) |
| Start des Abrufs | Von Hand: Der Nutzer öffnet Wegelust und startet ihn dort. Kein Zeitplan im Hintergrund. | Vorgabe |
| Ort des Abrufs | Eigener Block „Aus Garmin Connect importieren“ auf der Importseite, neben dem Upload | Beides bringt Fahrten nach Wegelust. „Auf Garmin-Gerät kopieren“ heißt der Knopf für den umgekehrten Weg. |
| Herkunft | Wegelust speichert zu jeder Fahrt die Quelle und deren ID der Aktivität, siehe [Herkunft einer Fahrt](#herkunft-einer-fahrt) | Bekannte und gelöschte Fahrten erkennen |
| Ort des API-Keys | Neue Seite „Verbundene Dienste“ in den Einstellungen, darin ein Block „Garmin“ | Später können andere Dienste dazukommen |
| Dauer | Erst zählen, dann laden. So lässt sich die Dauer vorhersagen. | Vorgabe |

Vorgeschlagen, noch nicht entschieden: der dauerhafte Weg für die Apple Watch und die Regeln für [doppelte Fahrten](#doppelte-fahrten).

## Garmin

1. Der Nutzer erzeugt den Key in [Garmin Connect](https://connect.garmin.com/app/settings/personalApiToken) und trägt ihn in Wegelust unter „Einstellungen → Verbundene Dienste“ ein. Wegelust prüft ihn beim Speichern mit einer Anfrage.
2. Der Edge lädt Fahrten wie bisher über das Handy zu Garmin Connect hoch.
3. Der Nutzer startet auf der Importseite den Abruf.
4. Wegelust fragt zuerst nur die Liste der Aktivitäten ab und zählt die neuen Radfahrten. Fahrten ohne Startpunkt, z. B. auf der Rolle, lässt es aus.
5. Danach lädt es für jede neue Fahrt die FIT-Datei und speichert sie als Aufzeichnung.
6. Am Ende zeigt es, wie viele Fahrten neu, doppelt oder fehlgeschlagen sind.

Der **erste Abruf** holt alle alten Radfahrten:

- Eine nach der anderen, mit Fortschritt und „Abbrechen“. Das können hunderte Dateien sein.
- Wegelust merkt sich, wie weit es gekommen ist. Nach Abbruch, Fehler oder erreichtem Limit macht der nächste Start dort weiter.
- Das Speicherlimit des Nutzers gilt auch hier. Ist es erreicht, hält der Abruf an und sagt das.
- Die Erkennung [doppelter Fahrten](#doppelte-fahrten) gilt ebenso, auch gegen schon importierte GPX-Dateien.

### Block „Aus Garmin Connect importieren“

| Zustand | Anzeige |
|---|---|
| Kein API-Key | Knopf deaktiviert, dazu ein Hinweis mit Link auf „Verbundene Dienste“ |
| API-Key vorhanden | Knopf aktiv, darunter der Zeitpunkt des letzten Abrufs |
| Zählen | „Suche neue Fahrten …“ |
| Wenige Fahrten, in Sekunden fertig | Keine Vorhersage, direkt das Ergebnis |
| Viele Fahrten | „120 neue Fahrten, das dauert etwa 2 Minuten.“, Fortschritt und „Abbrechen“ |
| Fertig | „Fertig: 12 neu, 3 schon vorhanden.“, nicht lesbare Fahrten einzeln genannt |
| Garmin nimmt keine Anfragen mehr an | Was bis dahin importiert ist, dazu wann Garmin den Import angehalten hat. Weiter geht es erst mit dem nächsten Klick. |
| Key ungültig oder abgelaufen | Meldung mit Link auf „Verbundene Dienste“ |

- Der Abruf läuft auf dem Server weiter, auch wenn der Nutzer die Seite verlässt. Kommt er zurück, sieht er den aktuellen Stand.
- Pro Nutzer läuft höchstens ein Abruf. Ein zweiter Klick, auch in einem anderen Tab, zeigt den laufenden.
- Damit schnell klar ist, ob es länger dauert: Die Antwort auf den Klick wartet bis zu 3 s. Ist der Abruf dann fertig, enthält sie das Ergebnis. Sonst fragt der Browser alle 3 s nach dem Stand, bis „Fertig“ erscheint.
- Die Vorhersage ist Anzahl mal Dauer pro Fahrt. Die Dauer pro Fahrt wird beim Laden gemessen und die Restzeit damit laufend angepasst. Startwert ist 0,7 s mit Pause, siehe [Messung](#messung).
- Der Stand liegt im Speicher. Startet Wegelust neu, bricht der Abruf ab, und der nächste macht dort weiter.
- Einzelne Fahrten, die nicht lesbar sind oder sich nicht laden lassen, versucht der nächste Abruf wieder. Scheitern drei Downloads nacheinander, hält der Abruf an.

### Neue Fahrten erkennen

Wegelust holt bei jedem Abruf die ganze Liste und lässt bekannte Aktivitäts-IDs aus.

- Das dauert bei 325 Fahrten nur wenige Sekunden (**geprüft**).
- Die Liste lässt sich nur nach dem Tag der Fahrt einschränken, nicht nach dem Hochladen (**geprüft**). Mit „seit dem letzten Abruf“ würden Fahrten fehlen, die der Edge erst später hochlädt.
- Auch nach einem abgebrochenen oder fehlgeschlagenen Abruf fehlt nichts.

Die Liste enthält Start, Ende und Startpunkt (`startTimeGMT`, `endTimeGMT`, `startLatitude`, **geprüft**). Fahrten ohne GPS erkennt Wegelust deshalb schon vor dem Download. [Doppelte](#doppelte-fahrten) erkennt es erst danach, denn dafür braucht es den Track.

### Umgang mit dem Key

Der Key wird verschlüsselt gespeichert, nie wieder angezeigt und nicht geloggt. Der Nutzer kann ihn jederzeit entfernen. Einen neuen trägt er erst ein, wenn der alte entfernt ist.

- Verschlüsselt wird mit AES-GCM. Den Schlüssel dafür setzt der Betreiber als `WEGELUST_GARMIN_ENCRYPTION_KEY`, z. B. mit `openssl rand -hex 32`. Er steht nicht in der Datenbank, ein Backup allein verrät also keinen Key.
- Ist er leer, ist der Abruf aus: Der Block auf der Importseite fehlt, und niemand kann einen Key eintragen. Das ist der Normalfall auf dem Server, bis die [Nutzungsbedingungen](#nutzungsbedingungen) geklärt sind.
- Ändert er sich, muss jeder seinen Key neu eintragen.
- Das Ablaufdatum ist freiwillig und steht nur in „Verbundene Dienste“. Dort zeigt ein Icon neben „Garmin“ ab drei Wochen vorher, wann der Key abläuft, und danach, dass er abgelaufen ist. Dasselbe Icon steht in den Einstellungen bei „Verbundene Dienste“, und in der Navigation hat das Zahnrad dann einen Punkt.

Die Personal API liefert Aktivitäten als JSON und FIT, nur per Abruf (**dokumentiert**, [Übersicht](https://developer.garmin.com/gc-developer-program/overview)). Einen Webhook gibt es nur mit den Zugängen für Firmen (Starter, Enterprise).

### Nutzungsbedingungen

Die zusätzlichen Bedingungen der Personal API erlauben den Key nur für Anwendungen, die sein Inhaber „für den eigenen Gebrauch“ entwickelt oder betreibt. Er darf ihn Dritten nicht offenlegen.

- Der eigene Key des Betreibers dürfte gedeckt sein.
- Tragen andere Nutzer ihren Key ein, verstößt das nach unserem Verständnis gegen die Bedingungen. Garmin kann den Key sperren.
- Wer einen Key einträgt, liest deshalb vorher, dass das auf eigene Verantwortung geschieht. Erlaubt ist es damit nicht.
- Das ist vorerst zurückgestellt und **vor der Freigabe für andere Nutzer zu klären**. Auswege: Starter-Zugang beantragen, oder ein Skript, das jeder selbst betreibt und das nur die Dateien an Wegelust schickt.

### Schnittstelle

Aus Garmins [FAQ](https://developer.garmin.com/gc-developer-program/personal/personal-faq/) und dem [offiziellen Python-Client](https://github.com/garmin/connect-personal-api-python) (**dokumentiert**), Adresse `https://personal.connectapi.garmin.com`:

| Zweck | Anfrage |
|---|---|
| Token holen | `POST /personalapitoken-service/personal-api/personal-api-key/token` mit `Authorization: ApiKey …`, die Antwort ist ein JWT als Text |
| Fahrten auflisten | `GET /activitylist-service/activities/search/activities` mit `start`, `limit`, `startDate`, `endDate`, `activityType=cycling` |
| Originaldatei laden | `GET /download-service/files/activity/{id}`, liefert ein ZIP |

- Der Token gilt 24 Stunden. Danach holt Wegelust mit dem Key einen neuen.
- Der Key selbst läuft nach 30, 90, 180 Tagen oder einem Jahr ab, das wählt der Nutzer beim Erzeugen. Danach muss er einen neuen eintragen.
- Eine Liste ohne Dateien gibt es, das Zählen vorab ist also möglich.

### Messung

Mit `scripts/check-garmin-api.py` und einem echten Key am 29.12.2026 (**geprüft**):

| Frage | Ergebnis |
|---|---|
| Alte Fahrten | 325 Radfahrten, zurück bis Juni 2018, alle mit Startpunkt |
| Ganze Liste | 5 Anfragen in 6 bis 7 s, davon etwa 4 s Pausen des Skripts |
| Originaldatei | FIT im ZIP, drei Stichproben mit 2, 32 und 73 KB |
| GPS-Track | Vollständig, mit Höhe und Zeit. Bei höchstens 2 % der Punkte fehlt die Position, sie werden ausgelassen. |
| Download | 0,3 bis 0,9 s pro Fahrt, alle 325 also etwa 3 Minuten ohne Pausen |

Beim Bauen zu beachten:

- Garmin verlangt TLS 1.3. Java 25 kann das.
- Der Download braucht `application/x-zip-compressed` im Header `Accept`, sonst antwortet Garmin mit 406.
- Eine Seite der Liste kann weniger Einträge haben als angefragt. Zu Ende ist sie erst, wenn keine neuen mehr kommen.

### Offen

Die Limits sind nicht dokumentiert. Laut Bedingungen darf Garmin sie jederzeit ändern. Antwortet Garmin mit 429, hält der Abruf an und macht beim nächsten Start weiter.

## Apple Watch

Eine Webanwendung kann Apple Health nicht lesen, eine App auf dem iPhone muss die Fahrten schicken. Für den ersten Test gibt es dafür eine eigene App in [`ios/`](../ios/README.md). Auf der Watch ist nichts zu installieren: Apples Trainings-App zeichnet auf, das Workout landet mit seiner Route in Apple Health auf dem iPhone.

1. Der Nutzer erstellt in Wegelust unter „Einstellungen → Verbundene Dienste → Apple“ einen Token.
2. Er trägt Adresse und Token in der App ein.
3. Die App zeigt die Radfahrten aus Apple Health und schickt die neuen auf Knopfdruck, oder auf Wunsch [von selbst](../ios/README.md#automatisch-senden): beim Öffnen und, wenn iOS sie weckt, im Hintergrund.

### Eingang für Apps

| Anfrage | Antwort |
|---|---|
| `GET /api/rides?source=APPLE_HEALTH` | `{"ids": […]}`, die schon bekannten Fahrten, auch gelöschte |
| `POST /api/rides?source=APPLE_HEALTH&id=…`, Inhalt ist eine GPX- oder FIT-Datei bis 25 MB | `{"outcome": …}` mit `NEW`, `DUPLICATE`, `REPLACED` oder `KNOWN` (ID schon bekannt) |

- Angemeldet wird mit `Authorization: Bearer <Token>`. Eine Sitzung im Browser zählt hier nicht, deshalb ist kein CSRF-Token nötig.
- Der Token kann nur das. Wer ihn hat, kann Fahrten schicken und die IDs der bekannten sehen, sonst nichts.
- Jeder Nutzer hat höchstens einen. Ein neuer ersetzt den alten. In der Datenbank steht nur sein Hash, angezeigt wird er einmal.
- Er läuft nicht ab und gilt auch nach einem neuen Passwort weiter. Widerrufen kann ihn der Nutzer. Bei gesperrten Nutzern gilt er nicht.
- 401 heißt Token ungültig, 413 zu groß, 422 nicht lesbar oder Speicher voll, 429 zu viele Anfragen.
- Eine bekannte ID nimmt Wegelust nicht noch einmal an. Die App muss deshalb warten, bis die Route vollständig von der Watch da ist.
- Fahrten kommen als Rennrad an, das Rad lässt sich danach ändern.

### Alternative Health Auto Export

Nur nötig, wenn die eigene App nicht reicht. Mit einer kostenlosen Apple-ID läuft sie nach jeder Installation 7 Tage.

- Sendet Workouts mit GPS-Route als JSON per POST, ein eigener `Authorization`-Header ist möglich (**dokumentiert**, [REST API](https://help.healthyapps.dev/en/health-auto-export/automations/rest-api)).
- Läuft nur bei entsperrtem iPhone und ohne festen Zeitpunkt (**dokumentiert**, [Automations](https://help.healthyapps.dev/en/health-auto-export/automations)).
- Braucht Premium: 24,99 $ einmalig oder 6,99 $ pro Jahr (**dokumentiert**, [Preise](https://help.healthyapps.dev/en/health-auto-export/purchases/pricing)).
- Ein Filter nach Sportart oder Quelle ist für Workouts nicht dokumentiert. Wegelust muss selbst filtern.
- Wegelust müsste dafür zusätzlich dieses JSON lesen.

## Herkunft einer Fahrt

Eine Fahrt kann mehrere Quellen haben, z. B. Garmin und Apple Health. Die IDs stehen deshalb in einer eigenen Tabelle und nicht an der Aufzeichnung:

| Spalte | Inhalt |
|---|---|
| `user_id` | Nutzer, wird mit dem Konto gelöscht |
| `source` | `GARMIN`, `APPLE_HEALTH` oder `KOMOOT`, später weitere |
| `external_id` | ID der Aktivität bei dieser Quelle |
| `recording_id` | Aufzeichnung in Wegelust, leer nach dem Löschen oder wenn die Fahrt nicht übernommen wurde |

`user_id`, `source` und `external_id` sind zusammen eindeutig. Welche von zwei Fahrten bleibt, hängt nicht von der Quelle ab, sondern davon, ob die Aufzeichnung eine FIT-Datei hat. Die Tabelle heißt `recording_source`. Entfernt der Nutzer seinen Key, bleibt sie erhalten.

Das Wissen dient dazu:

- bekannte Fahrten beim Abruf auszulassen, ohne ihre Datei zu laden. Das macht auch die Vorhersage der Dauer genauer.
- gelöschte Fahrten nicht zurückzuholen
- eine Fahrt später neu laden zu können, z. B. wenn Wegelust mehr aus der FIT-Datei lesen kann
- später in der Detailansicht „Von Garmin“ zu zeigen, möglichst mit Link auf die Aktivität in Garmin Connect

Offen ist, ob die ID der API dieselbe ist wie in der Adresse von Garmin Connect. Sonst entfällt der Link.

## Doppelte Fahrten

Dieselbe Fahrt kann mehrfach ankommen: Garmin Connect schreibt sie auch nach Apple Health, oder Watch und Edge zeichnen gleichzeitig auf. Der bisherige Hash erkennt nur denselben Track mit derselben Startzeit. Andere GPS-Punkte ergeben einen anderen Hash.

Nutzer berichten, dass Garmin Connect Workouts ohne GPS-Route an Apple Health gibt (**berichtet**, [Garmin-Forum](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-ios/352961/garmin-connect-does-not-sync-workout-routes-i-e-gps-data-to-apple-health-app)). Andere Apps wie RunGap können die Route aber übertragen. Wir verlassen uns deshalb nicht darauf.

Regeln, in dieser Reihenfolge:

1. **Ohne Route:** nicht übernehmen, sie bringt der Karte nichts.
2. **Schon bekannt:** [Quelle und ID](#herkunft-einer-fahrt) der Aktivität sind gespeichert. Das gilt auch für gelöschte Fahrten, sonst kämen sie beim nächsten Abruf zurück.
3. **Gleiche Zeit:** Überdecken sich zwei Fahrten eines Nutzers um mindestens die Hälfte der kürzeren und waren sie dabei höchstens 1 km voneinander entfernt, ist es dieselbe. Der Ort zählt mit, weil die Uhr eines Geräts falsch gehen kann. Die Quelle ist egal.
4. **Sonst:** neue Fahrt. Ohne Zeiten bleibt nur der bisherige Hash. Eine früher ohne Zeiten importierte Fahrt kommt deshalb doppelt an.

Bei gleicher Zeit bleibt eine Fahrt übrig:

- Ist eine Strecke mehr als 10 % länger, gewinnt sie. Vielleicht war beim anderen Gerät der Akku leer. Die Dauer zählt nicht, denn oft wird nur das Beenden vergessen.
- Sonst gewinnt die FIT-Datei des Geräts vor allen anderen, z. B. aus Apple Health oder einem früheren GPX-Import von Komoot.
- Passt eine Fahrt zu mehreren vorhandenen, bleiben diese. Es könnten ihre Teile sein.
- Die Reihenfolge der Ankunft ist egal. Kommt die bessere später, ersetzt sie Track und Werte. Name und Rad bleiben.

Die Grenzen (die Hälfte, 1 km, 10 %) sind Startwerte und an echten Fahrten zu prüfen. Health Auto Export kann je Workout die Quelle nennen (`source`, **dokumentiert**, aber optional). Das hilft bei der Anzeige, die Erkennung hängt nicht davon ab.

## Reihenfolge

1. ~~Mit einem echten Key die offenen Fragen zu Garmin klären~~ erledigt, siehe [Messung](#messung)
2. ~~FIT-Dateien lesen und doppelte Fahrten erkennen~~ erledigt, auch für den Upload von Hand
3. ~~Seite „Verbundene Dienste“ mit dem API-Key, danach der Block „Aus Garmin Connect importieren“~~ erledigt, der erste Abruf mit einem echten Key steht aus
4. ~~Eingang mit Token, danach eine erste App für das iPhone~~ erledigt, auf einem iPhone mit kostenloser Apple-ID getestet. Das Senden im Hintergrund ist dort noch zu prüfen.
5. Entscheiden, ob die eigene App bleibt oder Health Auto Export sie ersetzt
