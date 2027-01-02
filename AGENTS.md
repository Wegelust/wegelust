# Regeln für den Code

Start, Tests, Aufbau und Pakete stehen in der [README](README.md#entwickeln), Einstellungen in [docs/BETRIEB.md](docs/BETRIEB.md). Hier steht nur, was man dem Code nicht sofort ansieht.

## Sprache

- Oberfläche und Dokumentation sind deutsch, mit „du“.
- Code, Kommentare und Commits sind englisch.

## Backend

- Fachliche Entscheidungen (auswählen, sortieren, gewichten, begrenzen) gehören nach Java. Der Browser zeigt nur das Ergebnis, Regeln werden nicht in JavaScript wiederholt.
- Datenzugriff mit `JdbcClient` und eigenem SQL, kein JPA.
- `ArchitectureTest` prüft die Pakete: keine Zyklen, nichts hängt von `web` ab, `gpx` und `fit` kennen nur `track` und `geo`.
- Jede Abfrage nach Daten eines Nutzers ist auf ihn beschränkt. Was anderen gehört, antwortet mit 404. Neue Endpunkte mit ID gehören in `AccessTest`.
- Lange Berechnungen laufen über die `SearchQueue` und sind durch Zeit begrenzt, nicht durch eine feste Anzahl.

## Datenbank

- Migrationen liegen in `src/main/resources/db/migration`, solche in Java in ihrem Paket (z. B. `importing/V37__Remove_body_data.java`). Vor der nächsten Nummer beide Orte prüfen.
- Ein Feature bringt höchstens eine Migration mit. Migrationen, die auf `main` sind, nie ändern.
- Spalten erst eine Version später löschen, als sie überflüssig werden, damit ein Deployment zurückgenommen werden kann.

## Frontend

- Kein Node.js und kein Build. Skripte sind ES-Module in `static/js`, die Import Map entsteht in `ImportMap.java`. Bibliotheken kommen als WebJar.
- CSS nach BEM in `components.css`, Farben und Abstände als Tokens in `tokens.css`.
- Die Startseite ohne Anmeldung ist von der Anwendung unabhängig, damit sie schnell lädt und ihre Dateien im Cache bleiben. Ihr CSS steht samt Tokens allein in `landing.css`, Änderungen an gemeinsamen Farben oder dem Logo dort nachziehen. Importiert `landing.js` ein weiteres Skript, gehört es in die Liste in `LandingPage.java`.
- Die Content Security Policy erlaubt Skripte nur aus eigenen Dateien oder mit Nonce. Ein neuer fremder Dienst muss in `ContentSecurityPolicy.java`, in die Datenschutzerklärung und in `docs/DIENSTE.md`.
- Die Oberfläche ist für den Desktop gemacht, kleine Bildschirme kommen später.

## Datenschutz

- Positionen und Suchtexte gehen nicht an fremde Dienste und nicht ins Log.
- Der Import entfernt Körperdaten wie Puls und Gewicht aus GPX- und FIT-Dateien.
- Keine Geheimnisse, Anschriften oder echten Fahrten ins Repository, auch nicht in Tests.

## Vor dem Commit

- `./mvnw verify` muss durchlaufen, Docker muss dafür laufen. Mit `-DforkCount=3` geht es schneller.
- Änderungen an der Oberfläche auch im Browser ansehen, mit dem Profil `dev`.
- Ändern sich Einstellungen oder Verhalten, die Dokumentation mit anpassen.
