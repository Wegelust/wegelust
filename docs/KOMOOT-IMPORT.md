# Highlights, Bilder und Import von Komoot

Stand: 29.12.2026. Alle Schritte sind gebaut.

Ziel: alle geplanten und gefahrenen Touren von Komoot übernehmen, mit Bildern und Highlights. Wegelust erfährt dabei nie die Zugangsdaten zu Komoot.

## Begriffe

| Begriff | Bedeutung |
|---|---|
| POI | Was ist an einem Punkt? Supermarkt, Hütte, Hotel |
| Highlight | Warum lohnt sich ein Punkt? Die Empfehlung eines Nutzers. Ein Highlight kann gleichzeitig ein POI sein, z. B. ein Supermarkt, muss aber nicht. |
| Ort | Eine Fläche auf der Karte. In der Oberfläche steht „Ort“ bisher oft für einen POI. |

## Entschieden

- Der Nutzer exportiert seine Touren auf dem eigenen Rechner mit [komootgpx](https://github.com/timschneeb/KomootGPX) und wählt danach den Ordner in Wegelust aus oder zieht ihn in das Fenster. Das Passwort gibt er nur im Terminal ein.
- Ein Highlight ist kein `PoiType`, denn ein POI hat nur einen Typ. Es wird eigenständig gespeichert.
- Ein Highlight ist Wegpunkt der Route oder liegt lose bei der Tour, wie vorgemerkte POIs. Importierte Strecken haben keine Wegpunkte, dort liegt es immer lose.
- Am Highlight steht nichts von Komoot, auch kein Link. Beim Import wird es an den Koordinaten wiedererkannt.
- Nutzer können Highlights selbst erstellen und mit anderen teilen.
- Ein Highlight, das ein POI ist, folgt diesem. Schließt der Laden, wird es nicht mehr angeboten. Gefahrene Touren behalten den Punkt.
- Ob ein Highlight bleibt, umzieht oder wegfällt, entscheidet ein Mensch. OpenStreetMap nennt keinen verlässlichen Grund für eine Änderung. Ein Link zur Historie des Objekts bei OpenStreetMap reicht als Hilfe, Wegelust fragt dort nichts ab.

## Vorschläge, noch nicht bestätigt

So ist es gebaut, soweit es die Schritte 1 bis 6 betrifft. Zu Schritt 7 hat der Nutzer entschieden, dass der Ersteller sichtbar ist und freigegebene Highlights sein Konto überdauern.

- Gleiche Koordinaten (5 Nachkommastellen, etwa 1 m) beim selben Nutzer sind dasselbe Highlight. Was nur in der Nähe liegt, bleibt getrennt. Der Name zählt nicht, er hängt von der Sprache des Exports ab.
- Bis 50 m wandert ein Highlight mit seinem POI automatisch mit, darüber fragt Wegelust nach.
- Highlights sind privat, bis der Ersteller sie freigibt. Man sieht sie auf der Seite „Highlights“ und, wenn die Ebene „Highlights“ an ist, auch beim Planen.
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
| Highlights | Wegpunkte (`wpt`) mit `<type>Highlight</type>`, ohne Angabe, ob es z. B. eine Hütte ist | Als Highlight ohne POI übernehmen |
| Tipps und Fotos der Highlights | Texte und Links zu Bildern, meist von anderen Nutzern | Nicht übernehmen, wegen Urheberrecht und Datenschutz |
| Bilder | JPEG in `<ID>_images`, 2048 × 1536, etwa 0,6 MB. Die Position passt auf 4 m zur Strecke. | Nach Position einordnen |
| Zeit der Bilder | Liegt nach dem Ende der Fahrt, wahrscheinlich die des Hochladens. Im EXIF ohne Zeitzone, es ist UTC. | Nicht verwenden, die Zeit kommt vom nächsten Punkt der Strecke |

Noch offen: ob dasselbe Highlight in zwei Touren genau dieselben Koordinaten hat, und die Nutzungsbedingungen von Komoot. komootgpx nutzt eine interne Schnittstelle, die sich jederzeit ändern kann.

## Schritte

### Schritt 1: Dateien von Komoot richtig erkennen

- [x] Mit Link auf eine Tour von Komoot entscheidet „ (Completed)“ im Namen über gefahren oder geplant, sonst wie bisher die Zeiten. Das betrifft `GpxImportService.preview` und `import-files.js`.
- [x] „ (Completed)“ nicht in den Namen übernehmen
- [x] Tests mit gekürzten Dateien ohne Namen, IDs und Texte echter Nutzer

### Schritt 2: Highlights, nur für den eigenen Nutzer

- [x] Eigene Tabelle `highlight`: Ersteller, Name, Beschreibung, Koordinaten, Verweis auf einen POI (optional), Sichtbarkeit (zunächst immer privat) und die Position beim Import. Diese bleibt, wenn der Nutzer das Highlight verschiebt, damit der nächste Import es wiedererkennt.
- [x] Geplante Touren verweisen auf das Highlight und zeigen seinen aktuellen Stand
- [x] Gefahrene Touren behalten Name und Position von damals als Kopie. Andere Wegpunkte einer Fahrt verwirft der Import weiterhin.
- [x] `Gpx` liest den Typ der Wegpunkte. Der Export schreibt `<type>Highlight</type>` und die Art des POI in `<desc>`, damit beim erneuten Import beides erhalten bleibt.
- [x] Eigenes Icon auf der Karte, in der Liste und im Höhenprofil
- [x] Ein importiertes Highlight verschwindet, sobald keine Tour es mehr enthält. Was der Nutzer selbst erstellt oder geändert hat, bleibt.
- [x] „Sonstiger POI“ statt „Ort“. Ältere GPX-Dateien von Wegelust mit „Ort“ werden weiter erkannt.

### Schritt 3: Bilder

- [x] Bilder an Touren und Aufzeichnungen, auf der Karte an ihrer Position. Position und Titel sind optional.
- [x] Einordnung über den nächsten Punkt der Strecke. Führt sie mehrmals dort vorbei, bleibt die Zeit leer. Nur bei Bildern direkt aus einer Kamera zählt die Zeit im EXIF, deshalb wird die Herkunft gespeichert. Weiter als 200 m von der Strecke entfernt bleibt die Zeit ebenfalls leer.
- [x] Speicherplatz: Wegelust speichert Bilder mit höchstens 1600 Pixeln Kantenlänge und ein kleines Vorschaubild, nicht das Original. `StorageUsage` zählt sie mit. Die EXIF-Daten fallen dabei weg.
- [x] Ein gelöschtes Bild von Komoot kommt beim nächsten Import nicht zurück
- [x] Bilder an Highlights, beim Erstellen oder Bearbeiten

### Schritt 4: Import von Komoot

- [x] ID der Tour speichern: für Aufzeichnungen als Quelle `KOMOOT` in `recording_source` (siehe [RIDE-SYNC.md](RIDE-SYNC.md#herkunft-einer-fahrt)), für geplante Touren in `tour_source`
- [x] Ordner auswählen, Vorschau mit Art und Rad. Einzelne lassen sich abwählen. Als Rad gibt es hier auch „MTB“ und „Tour“, das Planen kennt sie noch nicht. Die Liste steht rechts neben dem Import und zeigt Länge, Höhenmeter und bei Fahrten den Schnitt ohne Pausen, damit sich das Rad leichter zuordnen lässt. Eine Miniatur zeigt die Form der Strecke, ein Klick darauf öffnet sie auf einer Karte daneben.
- [x] Der Browser lädt eine Tour nach der anderen hoch, erst das GPX, dann ihre Bilder, mit Fortschritt. Ein abgebrochener Import lässt sich fortsetzen: Den Ordner noch einmal wählen, Bekanntes wird übersprungen.
- [x] Gibt es die Fahrt schon, z. B. von Garmin, kommen Bilder und Highlights an die vorhandene Aufzeichnung. Die [Erkennung doppelter Fahrten](RIDE-SYNC.md#doppelte-fahrten) gilt auch hier. In Komoot kann dieselbe Fahrt zweimal stehen. Dann bleibt das Rad der ersten, deshalb kommen Touren mit dem Rad „Tour“ zuletzt an die Reihe.
- [x] In Komoot geänderte und in Wegelust gelöschte Touren kommen nur auf Wunsch neu. Der eigene Name bleibt beim Ersetzen erhalten.

### Schritt 5: Anleitung in der Anwendung

- [x] Installation von `uv` und Befehl zum Kopieren, mit fester, vorher geprüfter Version:

  ```sh
  mkdir komoot
  uvx komootgpx@1.6.2 -l | tee komoot/touren.txt
  uvx komootgpx@1.6.2 -a -I -i -S -L de -o komoot
  ```

- [x] `-S` statt `-s`: `-s` überspringt jede vorhandene Datei, auch wenn die Tour in Komoot geändert wurde.
- [x] Hinweise: Das Passwort nicht mit `-p` übergeben, sonst steht es in der Historie der Shell. komootgpx merkt sich ein Token auf dem Rechner, `--clear-cache` löscht es. `--all-images` lädt auch Bilder anderer Nutzer und kommt in der Anleitung nicht vor.

### Schritt 6: Highlights erstellen und aktuell halten

- [x] Highlights erstellen und bearbeiten, an einer freien Stelle oder an einem POI: auf der Seite „Highlights“, beim Planen mit Rechtsklick auf die Karte oder am gefundenen POI
- [x] Highlights zur Route hinzufügen oder vormerken. Eine Tour verweist auf sie. Wird eins gelöscht, bleibt der Name am Wegpunkt.
- [x] Nach jedem Import einer Region die verknüpften POIs vergleichen. Fehlt einer, ist er weit verschoben oder heißt er anders, steht am Highlight „Bitte prüfen“. Es bleibt sichtbar.
- [x] Geschlossene Läden an Tags wie `disused:shop` erkennen. Der Import merkt sich ihre IDs in `closed_place`. Bis zur nächsten Aktualisierung einer Region fehlen sie dort.
- [x] Der Ersteller wählt „Bleibt“, „Umgezogen“ oder „Gibt es nicht mehr“, mit Link zur Historie bei OpenStreetMap. Ein fehlender POI kann auch nur neu eingezeichnet sein und eine andere ID haben, deshalb schlägt Wegelust bis zu drei gleichartige im Umkreis von 500 m vor. Nach „Bleibt“ fragt es zum selben Grund nicht noch einmal.
- [x] Was es nicht mehr gibt, wird archiviert statt gelöscht
- [x] Zieht ein Highlight um, das Wegpunkt einer geplanten Tour ist, ändert sich die Route nicht von selbst. Ein Hinweis bietet die neue Berechnung an.

### Schritt 7: Highlights teilen

- [x] Einzeln und bewusst freigeben, nur der Ersteller ändert sie. Andere sehen, von wem ein Highlight kommt. Das steht direkt am Haken zum Freigeben und soll davon abhalten, Quatsch zu verteilen.
- [x] Die gespeicherte Position der Bilder nicht mit weitergeben. EXIF-Daten enthalten sie schon jetzt nicht mehr.
- [x] Wird ein Highlight gelöscht oder nicht mehr geteilt, behalten die Touren anderer Name und Position
- [x] Andere melden, dass etwas nicht stimmt. Der Admin kann geteilte Highlights entfernen und entscheidet, wenn der Ersteller nicht reagiert.
- [x] Wird das Konto des Erstellers gelöscht, bleiben seine freigegebenen Highlights mit Bildern, „von einem ehemaligen Nutzer“. Danach kümmern sich die Admins darum.
- Eine Meldung sehen der Ersteller und die Admins, aber nicht, von wem sie ist. Sie ist erst erledigt, wenn auch ein Admin sie geprüft hat.
- Das Testkonto sieht keine freigegebenen Highlights und kann keine freigeben, weil jeder es benutzen kann.

## Verworfen

- komootgpx auf dem Server ausführen: Das Passwort ginge durch Wegelust.
- Anmeldung bei Komoot im Browser: Das Passwort würde trotzdem auf einer Seite von Wegelust eingegeben.
