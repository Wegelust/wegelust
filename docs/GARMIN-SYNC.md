# Garmin Sync

Wie Touren aus Wegelust auf den Garmin kommen: was gebaut ist, was versucht wurde und was wir dabei gelernt haben.
Stand: 29.12.2026, Gerät: Edge 530 mit Firmware 9.75, MacBook mit macOS und Chrome.

Die Angaben sind so gekennzeichnet:

- **geprüft:** selbst am Gerät, im Browser oder im Quellcode gesehen
- **berichtet:** steht in einer Quelle, nicht selbst nachgeprüft
- **Vermutung:** nicht belegt

## Entscheidungen

| Thema | Entscheidung | Begründung |
|---|---|---|
| Vom Laptop | FIT-Datei per USB-Kabel, der Browser schreibt sie auf das Laufwerk | Kein Entkoppeln vom Handy, keine Garmin-Zugangsdaten, nur dokumentierte Wege. |
| Bluetooth vom Laptop | Verworfen | Der Edge müsste jedes Mal vom Handy entkoppelt werden. Das ist kein brauchbarer Weg. |
| Vom Handy | Offen | Siehe [Später: vom Handy aus](#später-vom-handy-aus). Die Kopplung mit Garmin Connect muss erhalten bleiben. |

## Was gebaut ist

Der Knopf „Auf Garmin-Gerät kopieren“ in der Ansicht einer geplanten Tour.

| Teil | Aufgabe |
|---|---|
| `de.wegelust.fit.FitCourse` | Schreibt die Tour als FIT-Strecke |
| `GET /touren/{id}/fit` | Liefert die FIT-Datei |
| `static/js/garmin-drive.js` | Findet den Ordner `NewFiles`, merkt sich das Laufwerk (IndexedDB), schreibt die Datei |
| `static/js/garmin-sync.js` | Knopf, Dateiname und Meldungen |

Ablauf:

1. Edge per Kabel anschließen und warten, bis das Laufwerk `GARMIN` erscheint.
2. „Auf Garmin-Gerät kopieren“ klicken. Beim ersten Mal das Laufwerk `GARMIN` auswählen, danach merkt es sich der Browser. Er kann aber erneut um Erlaubnis fragen.
3. Wegelust kopiert die Datei nach `Garmin/NewFiles`.
4. Laufwerk auswerfen, Kabel abziehen. Der Edge übernimmt die Datei, sie steht dann unter Navigation → Strecken.

Der Browser schreibt selbst auf das Laufwerk (File System Access API). Deshalb klappt das auch, wenn Wegelust auf einem Server läuft. Voraussetzungen sind Chrome oder ein verwandter Browser und HTTPS oder `localhost`. Andere Browser laden die Datei herunter.

Der Dateiname enthält die Nummer der Tour. Erneutes Kopieren ersetzt die Datei, solange sie noch in `NewFiles` liegt.

### Stand der Prüfung

- **geprüft:** Alle 68 damals gespeicherten Touren ergeben FIT-Dateien mit gültigen Prüfsummen, von einem unabhängigen Decoder gelesen.
- **geprüft:** Kopieren, erneutes Kopieren, falsches Laufwerk und „nicht angeschlossen“ in Chrome. Statt des Laufwerks diente ein Ordner im privaten Dateisystem des Browsers.
- **offen:** Der ganze Weg mit dem echten Edge: Auswahl des Laufwerks in Chrome, Übernahme aus `NewFiles`, Navigation mit der Strecke.
- **offen:** Wie der Edge die Orte anzeigt, und wie viel er von ihrem Namen zeigt.
- **offen:** Ob der Edge eine schon übernommene Strecke beim nächsten Mal ersetzt oder doppelt anlegt. Jede Datei hat einen neuen Zeitpunkt der Erstellung (`time_created`).

## FIT-Strecken

- Vorbild war eine Strecke, die Garmin Connect auf den Edge übertragen hatte. Aufbau: `file_id`, `file_creator`, `course`, `lap`, `event` (Start), viele `record`, `event` (Stopp).
- Unsere Datei lässt `file_creator` weg. In `file_id` stehen Hersteller 1 und Produkt 65534, wie bei Garmin Connect.
- Positionen sind „Semicircles“ (Grad × 2³¹ / 180), Höhen `(m + 500) × 5`, Strecken in Zentimetern. Die Zeit zählt ab 31.12.1989 00:00 UTC.
- Jeder Punkt braucht eine Zeit. Sie ergibt sich aus dem Tempo der Tour, ohne eigenes gilt das übliche des Rads aus den Einstellungen.
- Der Name hat höchstens 49 Bytes in UTF-8.
- Der Stopp steht hinter allen Punkten. Laut Gadgetbridge frieren manche Geräte sonst ein (**berichtet**).
- Größe: 11 bis 174 KB. Die Strecken von Garmin Connect auf dem Edge waren bis 255 KB groß.
- Vorgemerkte Orte und Übernachtungen stehen als `course_point` in der Datei, dieselben wie im GPX. Sie gehören zu einer Stelle auf der Strecke. Ein Ort abseits davon bekommt deshalb die nächstgelegene Stelle, und sein Name nennt die Entfernung: „Bäckerei, 200 m abseits“. Bis 30 m gilt er als an der Strecke.
- Führt die Strecke mehrmals gleich nah an einem Ort vorbei, zählt das erste Mal.
- Genutzt werden nur die Typen Wasser, Essen und Allgemein. Es gibt neuere, z. B. für Campingplätze, aber es ist offen, ob der Edge 530 sie kennt.

## Bluetooth vom MacBook (verworfen)

Ziel war, dass der Browser per Web Bluetooth die Rolle der App Garmin Connect übernimmt. Garmin dokumentiert das Protokoll nicht. Das Wissen stammt aus [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0, wie Wegelust). Dort ist der Edge 530 eingetragen, aber als ungetestet.

Es wurde **keine Strecke übertragen**. Die Verbindung kam bis zur Authentifizierung.

### Was der Edge zeigt (geprüft)

- Mit „Smartphone koppeln“ wartet er auf ein Telefon („Auf Telefon warten“) und sendet per Bluetooth Low Energy den Dienst `6a4e3e10-667b-11e3-949a-0800200c9a66`, meist **ohne Namen**. Ein Filter nach „Edge“ findet ihn nicht. Chrome nennt ihn „Unbekanntes oder nicht unterstütztes Gerät“, das ist keine Fehlermeldung.
- `(BT)Edge 530` ist der Eintrag für klassisches Bluetooth, mit seriellem Port und Garmins Dienst `deab91e4-670f-11e1-9ace-30bc4824019b`. Web Bluetooth kann damit nichts anfangen.
- Er bietet den Dienst `6a4e2800-…` („Multi-Link“) mit den Paaren `2810`/`2820`, `2811`/`2821` und `2812`/`2822` (empfangen/senden).

### Wie weit der Ablauf kam (geprüft)

1. Verbinden, Benachrichtigungen auf `2810` einschalten.
2. Alle Dienste schließen (`CLOSE_ALL`), dann den Nachrichtendienst anmelden. Der Edge vergibt eine Nummer, mit der jede Nachricht beginnt.
3. Der Edge schickt `AUTH_NEGOTIATION` (5101) mit den Werten `01 01 00 00 00`.
4. Die Antwort entscheidet:

| Antwort | Verhalten |
|---|---|
| Nicht unterstützt (Status 2) | Fragt alle 5 s erneut, trennt nach etwa 14 s |
| Angenommen, gleiche Werte zurück (wie Gadgetbridge) | Trennt nach etwa 5 s |
| Angenommen, abgelehnter Unterstatus, Werte 0 | Fragt nach 5 s erneut |
| Angenommen, Werte 0 (wie [garmin-bridge](https://github.com/wh1le/garmin-bridge)) | Fragt nicht mehr, bleibt still |

5. Danach müsste `DEVICE_INFORMATION` (5024) kommen, es kam aber nichts. Lesezugriffe ließ der Edge unbeantwortet und trennte nach einigen Sekunden. Am Display stand durchgehend „Auf Telefon warten“.

Einige Male trennte er schon in der ersten Sekunde, ohne erkennbaren Grund.

**Vermutung:** Der Edge wartet auf die Kopplung durch das Betriebssystem. Gadgetbridge startet sie unter Android selbst. In Chrome auf dem Mac gibt es dafür keine Funktion, und im Protokoll von macOS war kein Versuch einer Kopplung zu sehen.

### Irrwege

- Der Fehler `4803` im Protokoll von macOS heißt nur, dass das Gerät nicht gekoppelt ist. Ein alter Schlüssel war nicht die Ursache, `(BT)Edge 530` aus den Einstellungen zu entfernen hat nichts geändert.
- Bei angeschlossenem Kabel ist der Edge im Speichermodus. Für Bluetooth muss es ab.

### Die Kopplung

Der Edge 530 merkt sich wohl nur ein Telefon (**berichtet**, [Garmin-Forum](https://forums.garmin.com/sports-fitness/cycling/f/edge-530/315601/connect-more-then-one-phone-to-edge-530)). Für den Versuch musste das Handy vergessen werden. Zurück geht es so: Edge am Handy aus Bluetooth und Garmin Connect entfernen, am Edge „Smartphone koppeln“ öffnen und in Garmin Connect neu hinzufügen.

### Aufbewahrter Code

In [`garmin-bluetooth`](garmin-bluetooth) liegt der Stand des Versuchs. Er gehört nicht zur Anwendung.

- `garmin-protocol.js`, `garmin-device.js`: Nachrichten und Übertragung für Web Bluetooth, übersetzt aus Gadgetbridge. Nur gegen einen simulierten Edge erfolgreich.
- `simulated-edge.test.js`: der simulierte Edge, Start mit `node docs/garmin-bluetooth/simulated-edge.test.js`.
- `handshake.swift`: stellt den Ablauf ohne Browser nach und zeigt jede Nachricht. Start mit `swiftc -o /tmp/handshake docs/garmin-bluetooth/handshake.swift && /tmp/handshake none`.

Das Protokoll von macOS zeigt `/usr/bin/log show --last 2m --info --debug --predicate 'process == "bluetoothd"'`. In der zsh ist `log` ohne Pfad ein anderer Befehl.

## Später: vom Handy aus

Das Handy ist schon mit dem Edge gekoppelt. Aussichtsreich sind deshalb Wege, die **durch die App Garmin Connect** führen und die Kopplung nicht anfassen. Nichts davon ist getestet.

| Weg | Ablauf | Haken |
|---|---|---|
| Datei teilen | Wegelust lädt FIT oder GPX aufs Handy, dort mit Garmin Connect öffnen, dann „An Gerät senden“ | Einige Handgriffe pro Tour. Der Import am Handy ist nur aus [Anleitungen Dritter](https://maptogps.com/garmin) bekannt (**berichtet**). Kein Code nötig, deshalb zuerst ausprobieren. |
| Eigene Connect-IQ-App auf dem Edge | Die App lädt die FIT-Datei von Wegelust, die Anfrage läuft über Garmin Connect auf dem Handy | Wegelust braucht eine HTTPS-Adresse mit gültigem Zertifikat und Schutz durch ein Token. Eigene App in Monkey C. |
| Courses API von Garmin | Wegelust legt die Strecke in Garmin Connect ab | Nur mit Starter-Zugang, siehe unten. |
| Inoffizielle Schnittstelle | [python-garminconnect](https://github.com/cyberjunky/python-garminconnect) hat `import_course(file_path)` für GPX, TCX und FIT (**geprüft** in der README) | Braucht den Garmin-Login und kann jederzeit ausfallen, zuletzt im März 2026 (**berichtet**). |

Offen ist bei den beiden letzten Wegen, ob die Strecke von selbst auf den Edge kommt oder in Garmin Connect noch gesendet werden muss.

### Connect IQ

- Der Edge 530 unterstützt [`PersistedContent`](https://developer.garmin.com/connect-iq/api-docs/Toybox/PersistedContent.html). Eine App kann damit gespeicherte Strecken auflisten und die Navigation starten.
- Eine App kann empfangene Bytes nicht selbst als Strecke speichern. Das geht nur mit `makeWebRequest` und `HTTP_RESPONSE_CONTENT_TYPE_FIT`. Edge-Geräte unterstützen laut Garmin in der Regel FIT, nicht GPX.
- Vorbild ist [gimporter](https://github.com/gimportexportdevs/gimporter) (Apache 2.0). Der Edge 530 steht in seinem Manifest. Er lädt die Dateien von `http://127.0.0.1` aus einer Android-App auf dem Handy, für iOS gibt es nur einen experimentellen Ersatz.
- Für den Server mit eigener Domain passt dieser Weg. Lokal bräuchte man einen Tunnel, z. B. `cloudflared`. Ein Konto dafür (wie bei Tailscale) ist nicht gewünscht.

### Offizielle API von Garmin

Stand Oktober bis Dezember 2026, [Übersicht von Garmin](https://developer.garmin.com/gc-developer-program/overview):

| Tarif | Strecken senden | Kosten |
|---|---|---|
| Personal | Nein, nur Daten abrufen | Keine |
| Starter | Ja | Keine, bis 1000 Nutzer (**berichtet**, [DC Rainmaker](https://www.dcrainmaker.com/2026/10/garmin-connect-api-revamps-connect-developer.html)) |
| Enterprise | Ja | 1000 $ zu Beginn, werden mit den Kosten pro aktivem Nutzer verrechnet (**berichtet**) |

Der [Antrag für Starter](https://www.garmin.com/en-US/forms/StarterGarminConnectDeveloperAccess/) fragt nach Firma, Website, Datenschutzerklärung, Geschäftsmodell und erwarteten Nutzern (**berichtet**). Garmin nennt „individual developers“ als Zielgruppe, das Formular richtet sich aber an Organisationen. Ob ein privates Open-Source-Projekt angenommen wird, ist offen.

## Nächste Schritte

1. „Auf Garmin-Gerät kopieren“ mit dem echten Edge am Kabel testen und die offenen Punkte oben ergänzen.
2. Handy wieder mit dem Edge koppeln.
3. Am Handy ausprobieren, ob Garmin Connect eine FIT- oder GPX-Datei über „Teilen“ annimmt.
