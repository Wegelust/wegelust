# Wegelust fürs iPhone

Die App liest Radfahrten aus Apple Health und sendet sie an dein Wegelust. Aufgezeichnet wird mit Apples Training-App auf der Watch, eine eigene Watch-App gibt es nicht. Hintergrund: [Fahrten übernehmen](../docs/RIDE-SYNC.md#apple-watch).

Gesendet wird, wenn du es antippst, oder auf Wunsch [automatisch](#automatisch-senden).

Mit **ungeprüft** markierte Angaben konnten ohne echtes iPhone oder ohne Apple-Konto nicht ausprobiert werden.

## Installieren

Du brauchst einen Mac mit Xcode 26 oder neuer (geprüft mit 27.3), ein iPhone ab iOS 18, ein Kabel und eine Apple-ID. Ein bezahltes Entwicklerkonto ist nicht nötig.

1. `ios/Wegelust.xcodeproj` in Xcode öffnen.
2. Unter „Xcode → Settings → Apple Accounts“ mit deiner Apple-ID anmelden (**ungeprüft**, in älteren Versionen „Accounts“).
3. iPhone mit dem Kabel anschließen, entsperren und dem Mac vertrauen.
4. Auf dem iPhone unter „Einstellungen → Datenschutz & Sicherheit → Entwicklermodus“ den Entwicklermodus einschalten und neu starten. Der Punkt erscheint erst, wenn das iPhone mit Xcode verbunden war (**ungeprüft**).
5. In Xcode links das Projekt „Wegelust“ wählen, dann das Target „Wegelust“ und „Signing & Capabilities“. Bei „Team“ dein „Personal Team“ wählen.
6. Meldet Xcode, dass die Bundle-ID vergeben ist, dort eine eigene eintragen, z. B. `de.wegelust.rides.` und ein Wort von dir.
7. Oben in der Leiste das Schema „Wegelust“ und dein iPhone wählen und mit ⌘R starten.
8. Beim ersten Mal blockiert das iPhone die App. Unter „Einstellungen → Allgemein → VPN & Geräteverwaltung“ deiner Apple-ID vertrauen und noch einmal starten (**ungeprüft**).

Mit einer kostenlosen Apple-ID läuft die App **7 Tage**. Danach das iPhone wieder anschließen und ⌘R drücken. Adresse und Token bleiben dabei erhalten (**ungeprüft**).

### Team und Bundle-ID ohne Änderung am Projekt

Was du in Xcode einträgst, landet in `project.pbxproj` und gehört nicht in Git. Stattdessen kannst du `ios/Config/Local.xcconfig` anlegen, die Git ignoriert:

```
DEVELOPMENT_TEAM = ABCDE12345
PRODUCT_BUNDLE_IDENTIFIER = de.wegelust.rides.meins
```

Die ID deines Teams steht nach Schritt 5 in `project.pbxproj` hinter `DEVELOPMENT_TEAM`. Danach die Änderung dort zurücknehmen. Eine eigene Bundle-ID nur eintragen, wenn du eine brauchst.

## Einrichten

1. Beim ersten Start fragt das iPhone nach dem Zugriff auf Health. Erlaube beide Themen: Trainings und Trainingsstrecken. iOS 27 fragt danach, wie weit zurück die Daten gehen dürfen. Für alte Fahrten „Alle Dateneinträge“ wählen, sonst fehlt alles, was älter als 30 Tage ist.
2. „Server und Token eintragen“ antippen:
   - **Adresse:** z. B. `https://wegelust.example.org`. Läuft Wegelust auf deinem Mac, dessen Adresse im WLAN, z. B. `http://192.168.1.20:8080`. `localhost` wäre das iPhone selbst. Wegelust ist normalerweise nur auf dem Mac erreichbar, starte es für den Test mit der Umgebungsvariable `SERVER_ADDRESS=0.0.0.0`. Dann kommt jeder im selben WLAN bis zur Anmeldung, und der Token geht unverschlüsselt durchs WLAN. Nimm sie danach wieder heraus.
   - **Token:** erstellst du in Wegelust unter „Einstellungen → Verbundene Dienste → Apple Watch“. Die App speichert ihn im Schlüsselbund und zeigt ihn nicht wieder an.
3. „Verbindung testen“, dann „Speichern“. Bei einem Server im WLAN fragt das iPhone, ob Wegelust Geräte im lokalen Netzwerk finden darf. Das musst du erlauben. Schlägt der erste Versuch dabei fehl, noch einmal testen (**ungeprüft**).

`http` geht nur im eigenen Netz, sonst ginge der Token ungeschützt durchs Internet.

## Benutzen

Tippe zuerst eine einzelne Fahrt an. Dort siehst du, wie gut die Aufzeichnung ist: Zahl der Punkte, größte Lücke, Länge im Vergleich zu Health und ob die Höhe dabei ist. Eine große Lücke kann auch eine Pause sein. „Diese Fahrt senden“ schickt nur diese, der Knopf in der Übersicht alle neuen.

| Status | Bedeutung |
|---|---|
| neu | Wegelust kennt die Fahrt noch nicht |
| gesendet | Gerade übernommen |
| schon vorhanden | Wegelust kennt sie, auch wenn du sie dort gelöscht hast oder ein anderes Gerät sie aufgezeichnet hat |
| ohne GPS | Keine Route in Health. Sie kann noch von der Watch kommen, deshalb später noch einmal nachsehen. |
| nicht geprüft | Der Server war nicht erreichbar |
| Fehler | Der Grund steht darunter |

Zum Aktualisieren die Liste nach unten ziehen. Lass die App beim Senden offen und das iPhone entsperrt.

## Automatisch senden

In den Einstellungen der App „Neue Fahrten automatisch senden“ einschalten. Das gilt für Fahrten, die danach enden. Ältere sendest du mit dem Knopf in der Übersicht.

- **Beim Öffnen der App** gehen neue Fahrten von selbst raus.
- **Im Hintergrund** weckt iOS die App, wenn Health ein neues Training bekommt, und zusätzlich ab und zu von sich aus. Den Zeitpunkt bestimmt iOS. Das iPhone muss dafür entsperrt sein (**ungeprüft**, der Simulator kann das nicht).
- Dafür muss „Einstellungen → Allgemein → Hintergrundaktualisierung“ für Wegelust an sein. Wischst du die App in der Übersicht der Apps weg, weckt iOS sie nicht mehr, bis du sie wieder öffnest (**ungeprüft**).
- Fehlt noch das Ende der Route, wartet die App bis zu einen Tag auf den Rest von der Watch. Von Hand kannst du die Fahrt trotzdem senden.
- Ist Wegelust nicht erreichbar, kommt die Fahrt beim nächsten Mal dran.
- Die Einstellungen zeigen, wann die App zuletzt im Hintergrund lief und was dabei herauskam.

## Fehlende Fahrten

Fehlen Fahrten, prüfe den Zugriff unter „Einstellungen → Apps → Health → Datenzugriff & Geräte → Wegelust“ (**ungeprüft**). Die App selbst kann nicht erkennen, ob du ihn abgelehnt hast.

## Entwickeln

```
xcodebuild test -project ios/Wegelust.xcodeproj -scheme Wegelust -destination 'platform=iOS Simulator,name=iPhone 17e'
```

Im Simulator ist Health leer. Debug-Builds zeigen mit diesen Startargumenten erfundene Fahrten:

```
-demo -serverAddress http://localhost:8080 -demoToken <Token>
```

Achtung: „Senden“ überträgt sie wirklich an diesen Server.
