# Bilder und Import von Komoot

Stand: 29.12.2026. Alles hier ist gebaut.

Ziel: alle geplanten und gefahrenen Touren von Komoot übernehmen, mit Bildern. Wegelust erfährt dabei nie die Zugangsdaten zu Komoot.

## Begriffe

| Begriff | Bedeutung |
|---|---|
| POI | Was ist an einem Punkt? Supermarkt, Hütte, Hotel |
| Ort | Eine Fläche auf der Karte. In der Oberfläche steht „Ort“ bisher oft für einen POI. |

## Entschieden

- Der Nutzer exportiert seine Touren auf dem eigenen Rechner mit [komootgpx](https://github.com/timschneeb/KomootGPX) und wählt danach den Ordner in Wegelust aus oder zieht ihn in das Fenster. Das Passwort gibt er nur im Terminal ein.
- Die POIs aus dem Export übernimmt Wegelust nicht. Namen, Tipps und Fotos stammen meist von anderen Nutzern. `--no-poi` steht nicht in der Anleitung, weil komootgpx damit auch eigene Bilder weglässt, die an einem solchen Punkt hängen.

## Vorschläge, noch nicht bestätigt

So ist es gebaut.

- Wurde eine schon importierte Tour in Komoot geändert, überschreibt der Import sie nicht. Er zeigt „geändert“ an und lässt den Nutzer wählen.
- `OTHER` heißt „Sonstiger POI“ statt „Ort“. Wo die Oberfläche mit „Orte“ Punkte meint, steht „POIs“.

## Was ein Export enthält

Geprüft am 29.12.2026 an zwei gefahrenen und zwei geplanten Touren:

| Thema | Befund | Folge |
|---|---|---|
| Zeiten | Auch geplante Touren haben an jedem Punkt eine Zeit, von Komoot berechnet | Nur nach den Zeiten kämen sie als gefahren in die Heatmap |
| Name | Bei gefahrenen Touren endet er auf „ (Completed)“ | Daran sind sie zu erkennen, danach wird es entfernt |
| ID der Tour | Im Dateinamen (mit `-I`) und als Link auf `komoot.de/tour/…` | Tour wiedererkennen, Bilder zuordnen |
| Sportart | Fehlt im GPX, steht aber in der Tourenliste (`-l`) | Rad daraus vorschlagen: `racebike` ist Rennrad, `mtb_easy` ist Gravel, `mtb` ist MTB, andere Räder sind Tour. Anderes wie `hike` ist abgewählt. Ohne die Liste wählt der Nutzer das Rad, und eine Meldung sagt, wie er sie nachholt. |
| POIs | Wegpunkte (`wpt`) mit Texten und Links zu Bildern, meist von anderen Nutzern | Nicht übernehmen, wegen Urheberrecht und Datenschutz |
| Bilder | JPEG in `<ID>_images`, 2048 × 1536, etwa 0,6 MB. Die Position passt auf 4 m zur Strecke. | Nach Position einordnen |
| Zeit der Bilder | Liegt nach dem Ende der Fahrt, wahrscheinlich die des Hochladens. Im EXIF ohne Zeitzone, es ist UTC. | Nicht verwenden, die Zeit kommt vom nächsten Punkt der Strecke |

Noch offen: die Nutzungsbedingungen von Komoot. komootgpx nutzt eine interne Schnittstelle, die sich jederzeit ändern kann.

## Schritte

### Schritt 1: Dateien von Komoot richtig erkennen

- [x] Mit Link auf eine Tour von Komoot entscheidet „ (Completed)“ im Namen über gefahren oder geplant, sonst wie bisher die Zeiten. Das betrifft `GpxImportService.preview` und `import-files.js`.
- [x] „ (Completed)“ nicht in den Namen übernehmen
- [x] „Sonstiger POI“ statt „Ort“. Ältere GPX-Dateien von Wegelust mit „Ort“ werden weiter erkannt.
- [x] Tests mit gekürzten Dateien ohne Namen, IDs und Texte echter Nutzer

### Schritt 2: Bilder

- [x] Bilder an Touren und Aufzeichnungen, auf der Karte an ihrer Position. Position und Titel sind optional.
- [x] Einordnung über den nächsten Punkt der Strecke. Führt sie mehrmals dort vorbei, bleibt die Zeit leer. Nur bei Bildern direkt aus einer Kamera zählt die Zeit im EXIF, deshalb wird die Herkunft gespeichert. Weiter als 200 m von der Strecke entfernt bleibt die Zeit ebenfalls leer.
- [x] Speicherplatz: Wegelust speichert Bilder mit höchstens 1600 Pixeln Kantenlänge und ein kleines Vorschaubild, nicht das Original. `StorageUsage` zählt sie mit. Die EXIF-Daten fallen dabei weg.
- [x] Ein gelöschtes Bild von Komoot kommt beim nächsten Import nicht zurück

### Schritt 3: Import von Komoot

- [x] ID der Tour speichern: für Aufzeichnungen als Quelle `KOMOOT` in `recording_source` (siehe [RIDE-SYNC.md](RIDE-SYNC.md#herkunft-einer-fahrt)), für geplante Touren in `tour_source`
- [x] Ordner auswählen, Vorschau mit Art und Rad. Einzelne lassen sich abwählen. Neue Touren stehen oben, bekannte darunter in einer Gruppe, die nur aufgeklappt ist, wenn es keine neuen gibt. Als Rad gibt es hier auch „MTB“ und „Tour“, das Planen kennt sie noch nicht. Die Liste steht rechts neben dem Import und zeigt Länge, Höhenmeter und bei Fahrten den Schnitt ohne Pausen, damit sich das Rad leichter zuordnen lässt. Eine Miniatur zeigt die Form der Strecke, ein Klick darauf öffnet sie auf einer Karte daneben.
- [x] Der Browser lädt eine Tour nach der anderen hoch, erst das GPX, dann ihre Bilder, mit Fortschritt. Ein abgebrochener Import lässt sich fortsetzen: Den Ordner noch einmal wählen, Bekanntes wird übersprungen.
- [x] Gibt es die Fahrt schon, z. B. von Garmin, kommen ihre Bilder an die vorhandene Aufzeichnung. Die [Erkennung doppelter Fahrten](RIDE-SYNC.md#doppelte-fahrten) gilt auch hier. In Komoot kann dieselbe Fahrt zweimal stehen. Dann bleibt das Rad der ersten, deshalb kommen Touren mit dem Rad „Tour“ zuletzt an die Reihe.
- [x] In Komoot geänderte und in Wegelust gelöschte Touren kommen nur auf Wunsch neu. Der eigene Name bleibt beim Ersetzen erhalten.

### Schritt 4: Anleitung in der Anwendung

- [x] Installation von `uv` und Befehl zum Kopieren, mit fester, vorher geprüfter Version:

  ```sh
  mkdir komoot
  uvx komootgpx@1.6.2 -l | tee komoot/touren.txt
  uvx komootgpx@1.6.2 -a -I -i -S -o komoot
  ```

- [x] `-S` statt `-s`: `-s` überspringt jede vorhandene Datei, auch wenn die Tour in Komoot geändert wurde.
- [x] Hinweise: Das Passwort nicht mit `-p` übergeben, sonst steht es in der Historie der Shell. komootgpx merkt sich ein Token auf dem Rechner, `--clear-cache` löscht es. `--all-images` lädt auch Bilder anderer Nutzer und kommt in der Anleitung nicht vor.

## Verworfen

- komootgpx auf dem Server ausführen: Das Passwort ginge durch Wegelust.
- Anmeldung bei Komoot im Browser: Das Passwort würde trotzdem auf einer Seite von Wegelust eingegeben.
