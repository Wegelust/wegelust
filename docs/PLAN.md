# Umsetzungsplan

Arbeitsdokument aus der Entwicklung, Stand: 2026-12-30. Es hält Entscheidungen und ihre Gründe fest. Einen Überblick über Wegelust gibt die [README](../README.md).

## Umfang der ersten Lieferung

Phasen 0 bis 4. Phase 5 ist danach dazugekommen. Die Phasen 6 und 7 folgen später, ihre Anforderungen werden vorher gemeinsam geklärt.

## Entscheidungen

| Thema | Entscheidung | Begründung |
|---|---|---|
| Nutzung | Eine Person, lokal, ohne Login | Einfachster Start. Konfiguration über Umgebungsvariablen und keine absoluten Pfade in der Datenbank, damit ein Serverbetrieb möglich bleibt. |
| Datenbank | PostgreSQL ohne PostGIS | Die App speichert nur eigene Touren und Tracks. PostGIS ist nachrüstbar, falls räumliche Abfragen nötig werden. |
| Datenzugriff | JDBC, kein JPA. Spring Data JDBC ist erlaubt. | Vorgabe. Aktuell reicht `JdbcClient` mit eigenem SQL. |
| Routing | BRouter als eigener Container, Zugriff per HTTP | Keine fremden Limits, eigene Profile, der Startpunkt bleibt lokal. |
| Gebiet | BRouter-Segmente `E5_N45`, `E5_N50`, `E10_N45`, `E10_N50` | Fast ganz Deutschland, Schweiz, große Teile Österreichs. Erweiterbar durch weitere Segmentdateien. |
| POIs | Eigene Datenbank, gefüllt aus Auszügen von Geofabrik. Anfangs die öffentliche Overpass API. | Keine Anfrage verlässt den Server, und niemand weist sie ab. Einzelheiten stehen in [ONLINE.md](ONLINE.md#orte-in-der-datenbank). |
| Suche nach Orten | Photon als eigener Dienst, für die Regionen aus der Verwaltung. Die Datenbank baut ein Skript einmal im Monat auf dem eigenen Rechner. | Schnell genug für Vorschläge beim Tippen, und kein Suchtext verlässt den Server. Der öffentliche Nominatim verbietet Vorschläge beim Tippen. Eine eigene Suche in PostgreSQL müsste die Reihenfolge der Treffer selbst lösen. |
| Kartenkacheln | OpenFreeMap, URL konfigurierbar | Kostenlos und ohne API-Key. Der Kartenstil beschriftet englisch, der Browser stellt ihn auf deutsche Namen um. |
| Weitere Karten | Satellit von Esri (standardmäßig ausgeschaltet), darauf Orts- und Straßennamen, Straßennummern sowie Länder- und Bundeslandgrenzen aus den Daten der Standardkarte. Ausgeschilderte Radrouten (Waymarked Trails), Relief (Schattierung) und Höhenlinien als eigene Ebenen, dazu 3D-Gelände, alle drei aus Höhendaten von Mapterhorn. URLs konfigurierbar | Die Ebenen lassen sich auf jeder Karte anzeigen. Ihre Deckkraft ist neben dem Namen aufklappbar, weil das Relief in den Alpen sonst Straßen verdeckt. Höhenlinien berechnet der Browser mit maplibre-contour. Dafür gibt es kein WebJar, die Datei liegt unter `static/vendor`. Das 3D-Gelände ist um 30 % überhöht, damit auch Mittelgebirge zu erkennen sind. Beim Einschalten kippt die Karte. |
| Gemerkte Auswahl | In der Datenbank: Karte, Ebenen mit Deckkraft, Heatmap, Verpflegung und die Formulare von „Neues entdecken“ und der Mehrtagestour. Nur der Kartenausschnitt bleibt im Browser. | Daten im Browser lassen sich nicht migrieren. Der Ausschnitt ändert sich ständig, und sein Verlust stört nicht. |
| Import | Upload von GPX und FIT (auch als ZIP aus Garmin Connect), mehrere Dateien auf einmal | Komoot bietet keinen offiziellen Massen-Export, siehe [KOMOOT-IMPORT.md](KOMOOT-IMPORT.md). |
| Datenmodell | Geplante Route und gefahrene Aufzeichnung sind getrennt | Nur Aufzeichnungen gehören in die Heatmap. |
| Betrieb | Auf einem Server mit 4 Kernen und 8 GB RAM für rund 10 Leute, siehe [ONLINE.md](ONLINE.md) | Knapp ist die Rechenzeit von BRouter, nicht der Speicher. Die Suche nach Runden ist deshalb durch Zeit begrenzt und nicht durch eine feste Anzahl, und berechnete Abschnitte geplanter Routen bleiben im Speicher. |
| Name | Wegelust, bis Ende 2026 Radtour. Package, Klassen, Maven, Konfiguration (`WEGELUST_*`), Datenbank und Docker-Volumes heißen `wegelust`. Nur die Schlüssel im Browser behalten `radtour`. | Der Name lädt zum Entdecken ein. Kartenausschnitt und gemerkter Garmin-Ordner bleiben im Browser erhalten. |
| Logo | Ein Herz auf zwei Rädern, 12° nach vorn geneigt, in der Navigation (`layout.html`) als `favicon.svg` und in der Vorschau von Links (`social-preview.png`) | Das Rad fehlt im Namen, deshalb zeigt es das Logo. |
| Technik | Java 25 LTS, Spring Boot 4.2, Maven Wrapper, Flyway, Testcontainers | UI auf Deutsch, Code auf Englisch. |

## Phasen

### Phase 0: Fundament

- [x] Spring-Boot-Projekt mit Thymeleaf, WebJars, Importmap und CSS Tokens
- [x] Docker Compose mit PostgreSQL und BRouter, Skript zum Laden der Segmente
- [x] Startseite mit MapLibre-Karte und OSM-Attribution

### Phase 1: Route planen

- [x] Wegpunkte setzen, verschieben und löschen
- [x] Wegpunkte einfügen, indem die Route an einer beliebigen Stelle gezogen wird
- [x] Eine gestrichelte Linie am Mauszeiger zeigt vor dem Klick, mit welchen Wegpunkten der neue verbunden wird
- [x] Umschalter unten auf der Karte: „Anhängen“ verlängert die Route mit jedem Klick, „Einfügen“ setzt den Wegpunkt dorthin, wo der Umweg am kleinsten ist. Neue Routen beginnen mit Anhängen, gespeicherte Touren mit Einfügen. Esc wechselt zwischen beiden. Bei Mehrtagestouren fügt ein Klick immer ein.
- [x] Beim Ziehen zeigt eine gedimmte Vorschau die neue Route. Nur die Abschnitte vor und nach dem Wegpunkt werden dafür berechnet.
- [x] Die Karte bewegt sich mit, wenn ein Wegpunkt an ihrem Rand gehalten wird
- [x] Die Karte hebt Radwege, Feld- und Waldwege hervor, unbefestigte gestrichelt. Straßen für Autos sind blasser, Autobahnen bleiben zur Orientierung orange. Die Daten stehen ab Zoom 12 in den Kacheln von OpenFreeMap. Unter „Einstellungen → Karte“ lässt sich das klassische Aussehen wählen.
- [x] Scrollen zoomt die Karte. Unter „Einstellungen → Karte“ lässt sich wählen, dass es sie verschiebt (mit Shift horizontal), zum Beispiel um mit der Maus einen Wegpunkt zu halten und mit dem Touchpad die Karte zu bewegen. Strg/Cmd + Mausrad und Pinch zoomen immer. Maus und Touchpad verhalten sich gleich, weil Browser sie nicht unterscheiden.
- [x] Modi A nach B und Rundkurs
- [x] Rennrad: ruhig (Standard, meidet Landstraßen) oder schnell
- [x] Gravel: mehr Schotter (Standard) oder schnell
- [x] Distanz, Höhenmeter und Höhenprofil, in dem die Anstiege hinterlegt sind. Der Mauszeiger auf der Route zeigt die Stelle im Höhenprofil und umgekehrt, auch unter „Touren“.
- [x] Beim Planen stehen Länge, Höhenmeter, Dauer und stärkste Steigung über dem Höhenprofil, Untergrund und Trails darunter. Seine Linie hat die Farben der Steigung wie die Route auf der Karte, daneben steht die Legende. Im Panel bleibt nur, was man einstellt.
- [x] Untergrund aus OpenStreetMap: als Band unter dem Höhenprofil und als Liste nach Anteil sortiert, beim Planen und unter „Touren“, dort zum Aufklappen nach den Anstiegen. Zugeklappt nennt der Block den größten Anteil, und den zweiten ab 10 %. Zeigt der Mauszeiger auf einen Untergrund in der Liste, sind seine Abschnitte im Band und auf der Karte hervorgehoben. Bei importierten Strecken und Fahrten sucht Wegelust ihn nach dem Import im Hintergrund: Es berechnet die Strecke in Stücken von 1 km nach und übernimmt den Untergrund, wo die Route höchstens 20 m entfernt ist. Alle anderen Berechnungen gehen vor, und wer eine Strecke öffnet, bekommt ihren Untergrund als Nächstes.
- [x] Stärkste Steigung mit ihrer Länge, gemittelt über mindestens 200 m
- [x] Die geplante Route zeigt auf der Karte, wo es bergauf geht: drei Farben ab 3 %, 6 % und 10 %, gemittelt über 200 m. Sie gehen ineinander über. Flache Abschnitte und Abfahrten behalten die Farbe der Route.
- [x] Dauer aus einstellbarer Geschwindigkeit, gespeichert pro Tour. Ohne eigene gilt die des Rads aus den Einstellungen (Standard: Rennrad 25 km/h, Gravel 18 km/h, MTB 13 km/h).
- [x] Reihenfolge der Wegpunkte im Menü per Drag and drop oder Tastatur ändern
- [x] Änderungen rückgängig machen und wiederholen, mit Knöpfen oder Strg/Cmd + Z, sobald es eine Route gibt. Beim Bearbeiten lässt sich die gespeicherte Route wiederherstellen.
- [x] Verständliche Fehlermeldung, wenn BRouter keine Route findet oder nicht erreichbar ist

### Phase 2: Touren und GPX

- [x] Geplante Routen speichern, auflisten, bearbeiten und löschen
- [x] GPX-Export für Garmin
- [x] „Auf Garmin-Gerät kopieren“ kopiert eine Tour als FIT-Strecke in den Ordner `Garmin/NewFiles` eines per Kabel angeschlossenen Geräts. Der Browser schreibt selbst auf das Laufwerk, deshalb geht das auch, wenn Wegelust auf einem Server läuft. Vorgemerkte Orte und Übernachtungen sind als Streckenpunkte dabei. Einzelheiten stehen in [GARMIN-SYNC.md](GARMIN-SYNC.md).
- [x] GPX-Import mit mehreren Dateien, Auswahl geplant oder gefahren, Erkennung von Duplikaten
- Importierte Planungen behalten ihren Verlauf und haben keine Wegpunkte. Sie lassen sich umbenennen, aber nicht umplanen.
- [x] „Neue Tour daraus planen“ öffnet den Planer mit einer Route entlang einer importierten Strecke oder einer Fahrt, um sie zu ändern. Wegelust sucht dafür Wegpunkte, mit denen die berechnete Route der Strecke folgt. Wo das nicht geht, zum Beispiel weil ein Weg in der Karte fehlt, verläuft sie anders, und die ursprüngliche Strecke ist grau zu sehen. Das Original bleibt, wie es ist, und gespeichert wird erst mit „Speichern“.

### Phase 3: Heatmap

- [x] Gefahrene Tracks als ein- und ausschaltbare Kartenebene
- [x] Häufig befahrene Abschnitte sind stärker hervorgehoben
- [x] Eigener Knopf neben den Kartenebenen. Ein Popover wählt alle Fahrten, nur Rennrad, nur Gravel, nur MTB oder keine.
- [x] Jede Fahrt und jede Tour kennt ihr Rad. Beim Import wird es gewählt (Vorschlag aus dem Typ im GPX, falls vorhanden) und lässt sich später ändern. „Tour“ gibt es nur beim [Import von Komoot](KOMOOT-IMPORT.md).

### Phase 4: POIs

- [x] Supermärkte, Bäckereien, Cafés, Eisdielen, Tankstellen und Friedhöfe bis 500 m neben der Route. Ein Schalter blendet sie ein, dann bleiben sie auch, wenn sich die Route ändert. Darunter klappt die Auswahl der Arten auf, und von dort öffnet sich die Liste daneben. Beides ist gemerkt.
- [x] Bewirtschaftete Hütten, auch Almen und Jausenstationen, die in OpenStreetMap nur als Restaurant erfasst sind (erkannt am Namen). Unbewirtschaftete zählen nicht.
- [x] Trinkwasser: Brunnen, Quellen und Wasserhähne, aber nur wenn sie in OpenStreetMap als trinkbar erfasst und öffentlich sind
- [x] Hotels, Pensionen, Hostels und Campingplätze als zweite Gruppe mit eigener Suche (Standard: 2 km Abstand, Lücken ab 50 km). Die Karte zeigt die Lücken der letzten Suche.
- [x] Unterkünfte und Verpflegung mit dem Siegel „Bett+Bike“ oder `bike_friend` bevorzugen und kennzeichnen, auch bei Runden und Mehrtagestouren. Die Regel steht in `PoiPreference`. Ausgewählt und sortiert wird nur auf dem Server, auch für die Nacht auf der Linie und beim Verschieben einer Nacht (`NightService`). Campingplätze mit Platz für Zelte anderen vorziehen, aber keine weglassen.
- [x] POI als Wegpunkt zur Route hinzufügen
- [x] Hover oder Auswahl hebt einen POI auf der Karte und in der Liste hervor. Es ist immer nur ein Popover offen. Ein weiterer Klick oder Esc beendet die Auswahl, ohne die Karte zu bewegen.
- [x] POIs vormerken, ohne dass die Route dorthin führt. Sie werden mit der Tour gespeichert, lassen sich später zur Route hinzufügen und stehen im GPX als einzelne Punkte (`wpt`) neben dem Track. Wie ein Garmin sie anzeigt, hängt vom Gerät ab.
- [x] Die Karte zeigt zu jedem vorgemerkten POI, wie die Route mit ihm verlaufen würde, mit Umweg und zusätzlichen Höhenmetern. Beides steht auch in der Liste der vorgemerkten POIs. Hover oder Auswahl hebt diesen Verlauf hervor.
- [x] Die Detailansicht einer Tour zeigt ihre vorgemerkten POIs genauso, auf der Karte und über den Anstiegen, nur ohne sie ändern zu können. Importierte Strecken haben keine Wegpunkte, dort steht statt des Umwegs die Entfernung zur Strecke.
- [x] Jeder POI ist einmal gespeichert, Touren verweisen nur auf ihn, vorgemerkt wie als Wegpunkt. So hat er überall dieselben Angaben, und die zuletzt gespeicherten gelten für alle Touren. Orte aus GPX-Dateien gehören nur zu ihrer Datei.
- [x] POIs, die Wegpunkte sind, haben auf der Karte ihr Icon mit der Nummer des Wegpunkts, auch in der Detailansicht. Ein Klick zeigt ihre Angaben. Vorgemerkte haben stattdessen eine Stecknadel.
- [x] Das Höhenprofil zeigt vorgemerkte POIs mit Stecknadel und solche, die Wegpunkte der Route sind, in der Farbe der Route. Alle anderen Wegpunkte haben beim Planen ihre Nummer, außer bei Mehrtagestouren. Gefundene Verpflegung an der Route erscheint auch, solange genug Platz ist, andere Suchtreffer zeigt nur die Karte. Hover nennt den Namen, ein Klick wählt den POI aus. Wo es zu eng wird, bleibt nur ein Punkt. Start und Ziel gehen vor, dann Orte, zuletzt Wegpunkte, die nur eine Nummer haben.
- [x] Öffnungszeiten und Webseite im Popover anzeigen, soweit sie in OpenStreetMap eingetragen sind
- [x] Die Liste der Verpflegung an der Route zeigt, wann ein Ort üblicherweise offen hat und an welchen Tagen nicht, und unter den Kilometern die Entfernung zur Route.
- [x] Verpflegung und Übernachtung einzeln ausblenden. Ihre Treffer verschwinden, vorgemerkte POIs bleiben.
- [x] Übernachtung ist unter den Wegpunkten eine Zeile wie Verpflegung, mit Schalter. Sie ist anfangs immer zu und aus, das wird nicht gemerkt. Eine Nacht lässt sich auf einer Linie vom Start bis zum Ende der Route verschieben. Angeboten werden die 8 nächsten Unterkünfte bis 2 km neben der Route und 10 km davor oder danach, sonst die letzte davor und die erste danach. Punkte auf der Linie zeigen, wo es welche gibt.

### Phase 5: Neues entdecken

War bis Ende 2026 ein eigener Modus „Auf gut Glück“. Jetzt ist es ein Block im Rundkurs über den Wegpunkten, zugeklappt, solange ihn niemand braucht. Hat die Runde nur einen Start, schlägt er ganze Runden vor. Sobald es eine Route gibt, auch von A nach B, sucht er andere Wege für sie oder einen Abschnitt.

- [x] Rundkurse ab einem Startpunkt vorschlagen, nach Länge und optional Höhenmetern mit Spielraum
- [x] Start ist der erste Wegpunkt der Planung. Bei jeder neuen Planung, auch einer Mehrtagestour, ist er schon gesetzt: der eigene Standort, wenn der Browser ihn schon freigegeben hat, sonst das Zuhause. In allen Modi setzt „Mein Standort“ in der Zeile des Starts ihn mit einem Klick.
- [x] Richtung automatisch finden: erst eine Runde in jede Richtung, danach werden die besten variiert
- [x] Ein Regler sagt, wie viel neu sein soll: Bekannt, Etwas neu, Viel neu, Möglichst neu. Die Stufen dazwischen richten sich danach, was in der Gegend geht, denn wo man fast alles kennt, ist ein Drittel schon viel. Bei „Möglichst neu“ liegen die Punkte der Runden dort, wo ringsum am wenigsten gefahren wurde. Gemessen ab Karlsruhe mit gut 1.000 Fahrten, 60 km mit dem Rennrad, je 6 Runden: im Schnitt 18 % neu bei „Etwas neu“, 25 % bei „Viel neu“ und 34 % bei „Möglichst neu“, dort die besten bis 49 %.
- [x] Neue Wege haben öfter Schotter. Beim Rennrad zählt er als Nachteil, und was übrig bleibt, steht am Vorschlag.
- [x] Ist Verpflegung eingeschaltet, stehen unter der Länge der Runde die Stopps auf einer Linie vom Start bis zum Ende, jeder mit einer Stelle und einer Art. Neue verteilen sich gleichmäßig, bis einer verschoben wird. Runden mit passender Verpflegung am Weg werden bevorzugt, und nur die besten 6 werden zu ihr geführt
- [x] Passt keine Runde, erscheinen die nächstbesten mit markierter Abweichung
- [x] Rechenzeit begrenzt und konfigurierbar, Anzahl paralleler Berechnungen nach CPU-Kernen
- [x] Vorschlag auswählen und als Rundkurs verfeinern. „Rückgängig“ führt zurück zu den Vorschlägen.
- [x] Jeder Vorschlag hat eine eigene Farbe. Hover hebt ihn auf der Karte und in der Liste hervor, ein Klick wählt ihn aus und lässt die anderen verblassen. Die Liste öffnet sich in einem Panel neben der Planung, ein Knopf im Block holt sie nach dem Schließen zurück. Erst „Zum Planen übernehmen“ öffnet ihn als Rundkurs. Ein Klick daneben verwirft die Vorschläge nicht, der Startpunkt lässt sich dann nur noch ziehen. Danach beginnt sofort eine neue Suche. Zugeklappt setzt ein Klick auf die Karte wieder Wegpunkte.
- [x] Wird Verpflegung beachtet, führt jede vorgeschlagene Runde zu den gewünschten Stopps, höchstens 10 % der Länge früher oder später (2 bis 10 km). Fehlt einer, steht das am Vorschlag. Sie stehen als Icons im Höhenprofil des Vorschlags und auf der Karte, und sind nach der Übernahme gewöhnliche Wegpunkte.
- [x] Nach der Übernahme zeigt die Planung auch die anderen Orte an der Route, mit den Arten, die dort gewählt sind. So lässt sich ein anderer nehmen.
- [x] Jeder Vorschlag zeigt in der Liste ein kleines Höhenprofil, alle im selben Maßstab, und darunter seinen Untergrund als Streifen, beides über die ganze Breite. Text und „Übernehmen“ stehen darüber. Andere Wege sehen genauso aus, auch sie listen ausgewählt ihren Untergrund und die Trails auf. Der ausgewählte hat das große Höhenprofil mit Untergrund, Trails und der Verpflegung, zu der die Runde führt. Ein Klick auf diese, im Profil oder auf der Karte, zeigt Angaben wie die Öffnungszeiten.
- [x] Zu jedem Stopp gibt es eine Alternative der gleichen Art im Umkreis von 1 km, wenn es eine gibt. Stopps mit Alternative werden bevorzugt. Die Runde führt nicht hin. Nach der Übernahme ist sie vorgemerkt.
- [x] Während der Berechnung zeichnet die Karte erfundene Runden ab dem Startpunkt, und der Rand des Fensters leuchtet

Mit einer Route:

- [x] Rad, Verpflegung und „Neues entdecken“ gleich aufgebaute Zeilen über den Wegpunkten, mit dem aktuellen Wert. Jede klappt nach unten auf, immer nur eine. Bei der Mehrtagestour kommen Tage und Übernachtung dazu.
- [x] In der Zeile steht, wie viel der Route neu ist. Ohne eigene Fahrten fehlt das.
- [x] Ziehen über das Höhenprofil wählt einen Abschnitt ab 1 km. Seine Enden lassen sich verschieben, auch mit den Pfeiltasten, und Escape oder ein Klick daneben hebt die Auswahl auf. Über ihm erscheint ein Würfel, der den Regler und „Würfeln“ aufklappt. Der Block „Neues entdecken“ gilt immer für die ganze Route. Ein Klick auf die Route setzt weiterhin einen Wegpunkt. Bei Mehrtagestouren geht das auch, siehe Phase 7.
- [x] Bis zu drei andere Wege für die ganze Route oder nur für diesen Abschnitt, mit dem Anteil neuer Wege und dem Unterschied in Länge und Höhenmetern, ebenfalls im Panel daneben. Der Rest der Route bleibt. Orte mit Namen, z. B. eine Bäckerei, bleiben auch auf dem Abschnitt, andere Wegpunkte dort nicht.
- [x] Beim Rennrad kommen Wege mit deutlich mehr Schotter als bisher nicht infrage. Lieber gibt es keinen Vorschlag.
- [x] „Übernehmen“ macht daraus gewöhnliche Wegpunkte, „Rückgängig“ nimmt sie zurück. Die Vorschläge werden vorher wie beim Planen berechnet, damit sich die Route danach nicht mehr ändert.
- [x] Die ganze Route bleibt etwa so lang und hügelig wie geplant: bis 80 km höchstens 12 km mehr oder weniger, darüber 15 %. Flacher zählt genauso als Abweichung wie steiler.
- [x] Rechtsklick auf die Karte, auch ohne Route: eine Art von Verpflegung oder Übernachtung im sichtbaren Ausschnitt suchen, oder alle Unterkünfte zusammen, höchstens 1.000. Die Übernachtungen sind im Menü zugeklappt, weil sie seltener gesucht werden. Alle stehen auf der Karte, 8 davon auch über den Wegpunkten (fahrradfreundliche zuerst, dann die nächsten zum Klick), bis die Liste geschlossen wird. Der Schalter für die Verpflegung ändert sich dadurch nicht.
- [x] Gefundene Orte, die sich auf der Karte verdecken würden, teilen sich einen Kreis mit ihrer Anzahl. Ein Klick darauf zoomt heran, ab Zoomstufe 16 steht jeder für sich. Ein ausgewählter oder vorgemerkter Ort bleibt immer sichtbar und trägt dann die Anzahl. Unterkünfte und Verpflegung werden getrennt gebündelt.

Gemessen mit gut 1.000 Fahrten um Karlsruhe, Rennrad, Abschnitt von 20 km im Albtal: 7 s, der beste Vorschlag ist je nach Stufe zu 2, 21, 24 oder 36 % neu. Die ganze Runde von 75 km dauert 21 s und wird von 14 auf 24 bis 31 % neu.

### Touren anschauen und Route planen trennen

Anschauen und Planen sind zwei Modi. Wer das Planen verlässt, bricht es ab. Eine Route bleibt nicht im Hintergrund aktiv.

Schritt 1: Modi trennen

- [x] `/touren/{id}` zeigt eine Tour an, `/touren/{id}/bearbeiten` bearbeitet sie, `/` plant immer eine neue Route
- [x] Aktionen (Bearbeiten, GPX, Löschen) nur am ausgewählten Eintrag. Importierte Touren lassen sich umbenennen.

Schritt 2: Planen verlassen

- [x] Abfrage bei ungespeicherter Route: speichern, verwerfen oder weiter planen. Sie erscheint bei jedem Ausstieg, auch bei der Zurück-Taste. Beim Neuladen oder Schließen warnt nur der Browser.
- [x] Keine Abfrage ohne Änderungen oder mit weniger als 2 Wegpunkten. Nicht übernommene Vorschläge verfallen.
- [x] „Speichern“ fragt in demselben Dialog nach dem Namen der Tour, dort ohne „Verwerfen“.
- [x] „Abbrechen“ neben „Speichern“. „Verwerfen“ im Dialog danach bleibt in der Planung: Eine neue Route beginnt von vorn, eine gespeicherte Tour hat wieder ihren gespeicherten Stand.
- [x] Ändert sich eine Route, während sie berechnet wird, endet die alte Berechnung auch auf dem Server. BRouter lässt sich nicht stoppen, deshalb nutzt die neue Route die Abschnitte mit, die schon berechnet werden.
- [x] Nach einer Änderung berechnet BRouter nur die neuen Abschnitte zwischen zwei Wegpunkten. Die anderen merkt sich der Server bis zehn Minuten nach der letzten Nutzung, zusammen höchstens eine Million Punkte (rund 65 MB).
- [x] Nach dem Speichern erscheint die Tour ausgewählt unter Touren

Schritt 3: Touren auf der Karte

- [x] Alle geplanten Touren als Linien, soweit der Ausschnitt sie zeigt
- [x] Klick auf Linie oder Eintrag wählt die Tour aus. Inzwischen sind Vorschau und Auswahl getrennt, siehe unten.

Schritt 4: Hervorheben

- [x] Hover über Eintrag hebt die Linie hervor und umgekehrt, ohne die Karte zu bewegen. Gilt auch für den Tastaturfokus.
- [x] Gefahrene Strecken erscheinen bei Hover oder Auswahl in der Liste. Inzwischen haben sie eigene Linien, siehe unten.

Schritt 5: Touren unterscheiden

- [x] Vier Farben, verteilt so dass sich Touren auf derselben Straße möglichst unterscheiden. Pläne derselben Tour (zu 80 % gleich) haben dieselbe Farbe.
- [x] Auf gemeinsamen Straßen liegt die am häufigsten gefahrene Tour oben. Gezählt werden Aufzeichnungen, die mindestens 80 % der Tour abdecken, und weitere Pläne derselben Tour. Bei Gleichstand liegt die kürzere oben.
- [x] Die Tour unter dem Mauszeiger und die ausgewählte liegen immer ganz oben, in ihrer eigenen Farbe.

### Touren unterscheiden und im Detail ansehen

- [x] Geplante (`/touren`) und gefahrene Touren (`/aufzeichnungen`) sind getrennte Listen mit Umschalter und Suche. Die Karte zeigt die Linien der jeweiligen Liste.
- [x] Linien erscheinen schnell, auch bei 1000 Fahrten. Was auf derselben Strecke liegt und welche Farbe eine Linie hat, steht in der Datenbank (`line_relations`), verglichen werden nur neue und geänderte Linien. Ändert sich der Vergleich selbst, muss die Version in `LineRelationsRepository` erhöht werden. Für die Übersicht weichen die Linien bis zu 20 m vom Weg ab. Der Browser behält sie und lädt sie nur nach einer Änderung neu.
- [x] Fahrten auf derselben Strecke haben in der Liste je Monat einen gemeinsamen Eintrag, der sich aufklappen lässt. Neue Fahrten stehen einzeln, bis ihre Linie verglichen ist.
- [x] Suche und Auswahl nach Jahr und Rad gelten für Liste und Karte.
- [x] Herausgezoomt sind die Linien dünn und leicht durchsichtig. Wo mehrere auf derselben Straße liegen, fragt ein Klick, welche gemeint ist. Bei sehr vielen zoomt er erst hinein.
- [x] Fahrten auf derselben Strecke (zu 80 % gleich) teilen sich Linie und Farbe. Ein Klick darauf reduziert die Liste auf diese Fahrten.
- [x] Klick auf eine Linie hebt sie und ihren Eintrag nur hervor (Vorschau), die Liste und die anderen Linien bleiben. Die Karte zeigt dabei die ganze Tour. Klick ins Leere oder Esc schließt die Vorschau, der Ausschnitt bleibt.
- [x] Auswahl in der Liste zeigt nur diese Tour. Ein Klick auf die Karte beendet das nicht, er wählt höchstens den Anstieg oder die Pause ab, ohne die Karte zu bewegen. „Ganze Tour zeigen“ bei den Zoom-Knöpfen richtet die Karte wieder aus.
- [x] Gefahrene Touren nach Monat mit Summen
- [x] Die Detailansicht ersetzt die Liste im Panel. Sie ist der Platz für spätere Bilder, POIs und Kommentare. Vorgemerkte POIs, Pausen, Anstiege, Fahrten und Pläne sind zuerst zugeklappt.
- [x] Fahrzeit, Standzeit, Reisezeit, Schnitt und Pausen, falls das GPX Zeiten enthält
- [x] Anstiege und steilste Stelle, auch für Pläne. Auswahl zeigt sie auf der Karte und im Höhenprofil.
- [x] Einstellungen: ab wann ein Stopp eine Pause und eine Steigung ein Anstieg ist. Berechnet wird beim Anzeigen, deshalb gelten sie auch für vorhandene Touren.
- [x] Einstellungen aufgeteilt in „Karte“ (Bedienung, wirkt sofort), „Touren“ (Pausen, Anstiege, Geschwindigkeit), „Fahrrad und Zubehör“ (noch ohne Inhalt) und „Hilfe“, jeweils mit eigener Seite. Sie öffnet sich neben den Einstellungen, in schmalen Fenstern darüber, und schließt mit Esc.
- [x] Hilfe in den Einstellungen: Commit und dessen Datum als Version, wie das Kopieren auf ein Garmin-Gerät funktioniert und wie Touren importiert werden. Hash und Datum sind Parameter des Maven-Builds, beim Entwickeln gilt `HEAD`.
- [x] Import schlägt pro Datei gefahren oder geplant vor, erkannt an den Zeiten. Die Originaldatei bleibt gespeichert.
- [x] Eine GPX-Datei lässt sich jederzeit in das Fenster ziehen. Sie erscheint als Vorschau wie eine geplante Route, mit Steigungen, Höhenprofil und den Orten aus der Datei, und wird als gefahren oder geplant gespeichert. Mehrere Dateien oder Strecken landen ohne Vorschau in der Importliste.
- [x] Fahrten und Pläne sind verknüpft, wenn sie sich gegenseitig zu 80 % abdecken. Eine Fahrt lässt sich als Plan übernehmen.

### Phase 7: Mehrtagestour (fertig)

Eigener Modus neben „Von A nach B“ und „Rundkurs“. Entwürfe liegen auf dem Radtour-Canvas, Seite „Mehrtagestour“.

Entschieden:

- Eine Reise hat Start und Ziel, eine Anzahl Tage und Höchstwerte pro Tag für Länge und Höhenmeter. Ein oder mehrere Ruhetage sind möglich.
- „Direkt“ ist der kürzeste Weg, der die Höchstwerte einhält, auf der Karte gestrichelt. Dazu kommen „Vorschlag 1“ bis „Vorschlag 3“: verschiedene Wege, deren Tage den Höchstwerten nahe kommen und etwas darüber liegen dürfen, der beste zuerst. Zufall sorgt bei jeder Berechnung für andere: Die Punkte des Rasters sind verschoben, und gewählt wird unter allen guten Wegen. Länge und Höhenmeter zählen gleich viel. Alle haben Übernachtungen und lassen sich übernehmen.
- Das ersetzt seit dem ersten Ausprobieren die schnellste Route zum Vergleich und die Varianten „Flach“ und „Gleichmäßig“. Sie behandelten die Höchstwerte nur als Obergrenze, von Karlsruhe nach Freiburg führten deshalb alle durch die Rheinebene.
- Berechnet wird immer die ganze Reise. Jeder Tag hat seine eigene Farbe, das GPX enthält die komplette Strecke als einen Track.
- Qualität geht vor Geschwindigkeit: Eine Reise von 500 km darf etwa 1 Minute rechnen.
- An jeder Tagesgrenze ist eine Übernachtung Wegpunkt, und mindestens eine weitere liegt im Umkreis von 5 km (Luftlinie).

Vorschläge, die noch geändert werden können:

- Bis 10 % über einem Höchstwert ist erlaubt und wird markiert.
- Die Anzahl der Tage bleibt fest. Ist schon die kürzeste Route dafür zu lang, nennt eine Meldung die passende Anzahl und übernimmt sie auf Klick.
- Liegen nur die Höhenmeter überall mehr als 10 % darüber, erscheinen die nächstbesten Varianten mit markierter Abweichung.
- Ist die Strecke kurz, werden die Tage kurz. Die Vorschläge nehmen längere und bergigere Wege, aber keine Schleifen.
- Ruhetage zählen zu den Tagen: 6 Tage mit 1 Ruhetag sind 5 Fahrtage. Vorgeschlagen werden sie gleichmäßig verteilt, danach lassen sie sich auf eine andere Übernachtung verschieben.
- Bis 15 % Länge sind möglich, wenn erst die endgültige Route zu den Übernachtungen einen Tag verlängert und es nicht genauer geht.
- Sind sich Varianten zu ähnlich oder passt nur ein Weg zu den Höhenmetern, erscheinen weniger als drei Vorschläge.
- Rundreisen, bei denen Start und Ziel gleich sind, kommen später. Dafür bräuchte es eine Gesamtlänge.

Schritt 1: Moduswahl mit Icons

- [x] Icon mit kurzem Text darunter (Variante A), der vollständige Name für Screenreader
- [x] „Mehrtägig“ als vierter Punkt

Schritt 2: Tage im Datenmodell

- [x] `RouteMode.MULTI_DAY`, geroutet wie `A_TO_B`. Stellen, die im Browser auf `A_TO_B` prüfen, fragen stattdessen, ob die Route zum Start zurückführt.
- [x] `Waypoint` bekommt `nights`: 0 ohne Übernachtung, 1 mit, jede weitere Nacht ist ein Ruhetag. Die Tage ergeben sich daraus. Wegpunkte sind JSON, ohne Angabe gilt 0.
- [x] Die Höchstwerte pro Tag werden mit der Tour gespeichert, damit die Markierungen beim Bearbeiten bleiben (Migration, leer bei allen anderen Touren). Auch die fertigen Tage stehen dort, für Detailansicht und GPX.
- [x] `/api/routes` liefert auch die Höhenmeter jedes Abschnitts zwischen zwei Wegpunkten, daraus entstehen die Werte pro Tag

Schritt 3: Tagesliste und Tagesfarben

- [x] Die Wegpunkte stehen unter ihrem Tag, mit Länge, Höhenmetern und Dauer. Dazwischen stehen Übernachtung und Ruhetag. Werte über dem Höchstwert sind markiert.
- [x] Jeder Tag hat auf der Karte, in der Liste und im Höhenprofil dieselbe Farbe. Die sechs Farben der Vorschläge wiederholen sich bei längeren Reisen, aufeinanderfolgende Tage unterscheiden sich immer.
- [x] Die Farben der Steigungen zeigt nur der ausgewählte Tag, umrandet mit seiner Tagesfarbe. Die anderen Tage verblassen.
- [x] Auch die Detailansicht unter „Touren“ zeigt die Tage
- [x] Setzen, Verschieben, Ziehen, Entfernen und Rückgängig funktionieren wie bisher. Wird eine Übernachtung entfernt, verschmelzen die beiden Tage.
- [x] GPX: ein Track über die ganze Strecke, Übernachtungen als einzelne Punkte (`wpt`)

Schritt 4: Varianten berechnen

- [x] Formular: Start und Ziel auf der Karte, Tage (2 bis 21), davon Ruhetage, Länge und Höhenmeter pro Tag, Arten und Abstand der Übernachtung, Verpflegung
- [x] Eigene Suche (`WaySearch`): ein Gitter aus Punkten links und rechts der Luftlinie, zwischen denen kurze Abschnitte berechnet werden. Aus ihnen setzt sich eine kürzeste, flachste oder dazwischen liegende Strecke zusammen. Danach rücken die Punkte in Täler, und Abschnitte ohne den Punkt dazwischen machen die Strecke natürlicher. Das findet mehr als das Variieren einzelner Strecken wie bei `LoopSearch`, zum Beispiel den flachen Weg durch die Rheinebene statt durch den Schwarzwald.
- [x] Vor jedem Abschnitt prüfen, ob sein Ziel erreichbar ist: Liegt es auf einem isolierten Weg, etwa auf einem Truppenübungsplatz, rechnet BRouter sonst eine Minute und bricht ab. In Gegenrichtung scheitert es sofort.
- [x] Tagesgrenzen so legen, dass kein Tag über den Höchstwerten liegt, und wenn das nicht geht, so wenig wie möglich darüber
- [x] Übernachtungen nur rund um die möglichen Tagesgrenzen suchen, mit einer Anfrage für alle Varianten
- [x] Hat eine Variante für eine Nacht keine Übernachtung mit Alternative, scheidet sie aus. Bleibt keine übrig, sagt eine Meldung, wo es fehlt. Die Regel wird nie stillschweigend verletzt.
- [x] Verpflegung mit `SupplyStops`, danach die Route durch alle Wegpunkte neu berechnen und Höchstwerte und Alternativen noch einmal prüfen
- [x] Übersicht: eine Farbe pro Variante, „Direkt“ gestrichelt. Tagesfarben erst nach „Zum Planen übernehmen“.
- [x] „Andere Variante“ führt ohne neue Berechnung zurück zur Übersicht
- [x] Animation während der Berechnung, mit Fortschritt und „Abbrechen“, weil sie bis zu einer Minute dauert
- [x] Muss eine Suche auf die von anderen warten, steht das neben der Navigation, auch bei „Neues entdecken“ und während man etwas anderes plant. Kurzes Warten unter etwa 5 s wird nicht erwähnt, und was erscheint, bleibt mindestens 3 s.

Schritt 5: Tage anpassen

- [x] „Kürzer“ und „Länger“ am Tag verschieben sein Ende zur vorigen oder nächsten Übernachtung an der Route. Die Knöpfe zeigen vorher Länge und Höhenmeter. Nur der folgende Fahrtag ändert sich mit.
- [x] Am letzten Tag verschieben sie seinen Anfang, denn sein Ende ist das Ziel
- [x] Tagesgrenze im Höhenprofil ziehen, sie rastet an Übernachtungen ein. Tastatur: Pfeiltasten.
- [x] Übernachtung gegen eine Alternative tauschen, Ruhetag verschieben, einlegen und entfernen
- [x] Einen Abschnitt im Höhenprofil auswählen und neu würfeln, wie bei den anderen Routen. Übernachtungen auf dem Abschnitt bleiben, auch die ohne Unterkunft. Wird ein Tag dadurch länger oder hügeliger als gewünscht, steht das am Vorschlag.
- [x] Oder den Abschnitt als Tag festlegen, mit dem Kalender neben dem Würfel. Die Nächte liegen genau an seinen Enden, auch ohne Unterkunft, zum Beispiel zum Zelten. Vorausgewählt ist „Neuer Tag“: Nächte auf dem Abschnitt rücken an seine Enden oder fallen weg, alle anderen bleiben. Mit „Nächte verschieben“ bleibt die Anzahl der Tage möglichst gleich, dafür rücken auch die Nächte davor und danach an die Enden. Die Auswahl fehlt, wenn beides dasselbe ergibt. Ruhetage ziehen mit um. Vorher steht dort, wie lang der Tag und seine Nachbarn werden und welche Unterkunft entfällt. Ein Tag hat mindestens 5 km.
- [x] Eine hinzugefügte Unterkunft ersetzt die nächste Nacht ohne Unterkunft bis 10 km entlang der Route, sonst ist sie eine weitere Nacht
- [x] Wird ein Rundkurs zur Mehrtagestour, ist sein Start auch das Ziel, und umgekehrt fällt dieses Ziel wieder weg. So bleibt die Route gleich.
- [x] Jede dieser Änderungen ist ein Schritt für „Rückgängig“

Rechenzeit, gemessen am 29.12.2026 auf dem Entwicklungsrechner für eine Strecke von etwa 300 km:

| Berechnung | Dauer |
|---|---|
| Am Stück, `fastbike` | 13 s |
| Am Stück, `fastbike-lowtraffic` | 16 s |
| Alternativen von BRouter (`alternativeidx` 1 bis 3), gleichzeitig | 34 s, 51 s, über 70 s |
| In 8 Abschnitten über Zwischenpunkte, 4 gleichzeitig | 1,1 bis 1,7 s |

Die Alternativen von BRouter sind damit zu langsam, eigene Zwischenpunkte dagegen schnell: fünf Wege hatten 335 bis 399 km und 2171 bis 3559 hm. Die Suche bekommt eine eigene, konfigurierbare Rechenzeit (Standard: 60 s, unabhängig von „Auf gut Glück“) und nutzt sie, um mehr Wege zu vergleichen und die besten weiter zu verbessern.

Die ganze Berechnung dauerte 36 bis 50 s, auch für Karlsruhe–Hamburg in 8 Tagen. Auf dem Server ist noch nichts gemessen.

Tests: Wahl der Tagesgrenzen, der Ruhetage und der Alternativen als Unit-Tests ohne Netz, `/api/trips` und das Speichern der Tage im `WebIntegrationTest`.

### Erfolge (fertig)

Fahrten sollen guttun. Deshalb hebt Wegelust hervor, was jemand geschafft hat, ohne zu bewerten oder mit anderen zu vergleichen.

- Der Kasten „Deine Erfolge“ steht über der Liste der gefahrenen Touren und bleibt beim Scrollen oben, dann etwas flacher. Er öffnet die Seite `/erfolge`, einen Eintrag in der Navigation gibt es nicht.
- Bis zu fünf Fahrten erscheinen als Bergketten, gezeichnet aus ihrem Höhenprofil: die mit dem höchsten Punkt, der größten Entfernung, den meisten Höhenmetern, dem größten Anstieg am Stück, der steilsten Stelle und der größten Anstrengung. Fehlen welche, ergänzen andere Fahrten das Bild.
- Anstrengung: 100 Höhenmeter zählen so viel wie 5 km im Flachen.
- Stellen mit mehr als 25 % Steigung zählen nicht. In Galerien und Tunneln stammt die Höhe vom Berg darüber, das sieht wie eine Rampe aus.
- Der Titel, z. B. „Bergverliebte Asphaltseele“, passt unabhängig vom Geschlecht und nennt immer seinen Grund. Er entsteht aus den letzten zwölf Monaten, oder aus allen Fahrten, wenn es im letzten Jahr weniger als zehn waren.
- Bewusst nicht dabei: Medaillen, Serien, Höchstgeschwindigkeit und Hinweise, wie viel bis zu einem Ziel fehlt.
- Berechnet wird nur, wenn Fahrten dazukommen, ersetzt oder gelöscht werden, im Hintergrund und bei vielen Dateien erst nach der letzten. Das Ergebnis steht in der Datenbank und ist Teil der Seite, deshalb sind die Berge sofort zu sehen. Bis neu gerechnet ist, bleibt das alte Bild. Ändert sich die Berechnung selbst, muss die Version in `AchievementRepository` erhöht werden.
- Die Animation lässt sich anhalten, das merkt sich Wegelust für das Konto.

### MTB (fertig)

Wegelust plant auch für Mountainbikes. Wichtiger als das Tempo ist dabei, wie schwer die Trails sind. Grundlage ist `mtb:scale` aus OpenStreetMap, von S0 (leicht) bis S6.

Entschieden:

- Unter „Wege“ wählt man bei MTB das Können: „Leicht“ (bis S1), „Mittel“ (bis S2) oder „Schwer“ (bis S3).

Vorschläge, die noch geändert werden können:

- „Mittel“ ist der Standard.
- Bergauf bevorzugt die Route Forstwege, bergab Trails.
- Wege ohne Angabe gelten als unbekannt, nie als leicht. Die Route darf sie nutzen, zeigt sie aber an.
- Wege, auf denen Radfahren laut OpenStreetMap verboten ist, sind gesperrt und nicht nur teurer. Das gilt auch für Wege nur für Land- oder Forstwirtschaft, außer sie sind für Räder freigegeben.
- Ohne eigene Angabe gelten 13 km/h.

Schritt 1: Ebene „MTB-Trails“

- [x] Trails als Linien, gefärbt nach Schwierigkeit, mit Legende und Deckkraft, auf der Standardkarte und auf Satellit. Die Daten stehen als `mtb_scale` schon in den Kacheln von OpenFreeMap, in Stichproben ab Zoom 12.
- [x] Pfade ohne Angabe neutral darstellen. In Stichproben (Heidelberg, Bad Wildbad, Finale Ligure) hatten bei Zoom 13 und 14 nur etwa 15 bis 55 % der Pfade und Forstwege eine.
- [x] Auswahl und Deckkraft merken (Migration)

Schritt 2: Mit MTB planen

- [x] Eigenes BRouter-Profil `docker/brouter/wegelust-mtb.brf`. Das mitgelieferte kennt keine Grenze nach Können und nimmt bergauf dieselben Trails wie bergab.
- [x] Drei Werte in `BikeProfile`, dazu „MTB“ als drittes Rad im Planer
- [x] Untergrund und Trails von Fahrten und importierten Strecken finden, ohne Grenze der Schwierigkeit. Wer eine Fahrt nachplant, bekommt „Schwer“, über S4 und gesperrte Wege führt die Route also außen herum.
- [x] Eigene Geschwindigkeit in den Einstellungen (Migration)
- [x] Heatmap nur mit MTB-Fahrten
- [x] MTB beim Import und beim Ändern immer anbieten und in GPX, FIT und beim Abruf von Garmin erkennen.
- [x] Die Stufen stehen in den Knöpfen: „Leicht S1“, „Mittel S2“, „Schwer S3“. Einen Hinweis auf Verbote, die in OpenStreetMap fehlen, gibt es bewusst nicht.

Schritt 3: Schwierigkeit der Route

- [x] `BRouterClient` liest neben dem Untergrund auch `mtb:scale`
- [x] Band unter dem Höhenprofil und Liste nach Anteil wie beim Untergrund, beim Planen und unter „Touren“, dazu die schwerste Stelle mit ihrer Länge
- [x] Mit der Tour speichern, für importierte Strecken und Fahrten im Hintergrund suchen

Schritt 4: Runden vorschlagen

- [x] Kürzere Standardlänge für MTB: 30 km. Was man selbst eingetragen hat, bleibt.
- [x] Trails mit den Orten aus den Auszügen von Geofabrik in die eigene Datenbank importieren (Tabelle `trail`): alle Wege mit `mtb:scale`, auf denen Radfahren nicht verboten ist, ohne Forstwege mit S0. Vorhandene Regionen werden nach dem Update von selbst neu importiert.
- [x] Runden planen wie jemand, der die Gegend kennt: zu einem Berg mit guten Trails, dort mehrere davon hinunter und dazwischen wieder hinauf, dann heim. Das gilt für MTB immer, ohne Schalter. Je näher ein Trail an der gewählten Stufe liegt, desto mehr zählt er, und solche für Räder zählen zusätzlich mehr.
- [x] Aus den Teilen in OpenStreetMap ganze Trails zusammensetzen, nach Name und Richtung. Auf jedem liegen so viele Wegpunkte, dass die Route ihm folgt. Unnötige fallen am Ende weg.
- [x] Sind in der Nähe keine Trails bekannt, zum Beispiel ohne importierte Region, verteilt die Suche ihre Punkte wie bei den anderen Rädern und merkt sich, wo sie unterwegs Trails findet.
- [x] Führt deshalb keine Runde zu Trails, steht der Grund bei den Vorschlägen: Die Region fehlt, sie wird gerade importiert, oder in der Nähe gibt es keine passenden.
- [x] Bei „Rundkurs“ und „A nach B“ bleiben die Punkte des Nutzers, wie sie sind. Dazwischen nimmt die Route bergab lieber Trails, am liebsten solche der gewählten Stufe.

Gemessen am 30.12.2026 mit den mitgelieferten Profilen von BRouter 1.7.11, Anteil der Pfade an der Strecke:

| Strecke | `gravel` | `mtb` | `mtb`, `MTB_factor=1` |
|---|---|---|---|
| Königstuhl–Heidelberg | 0 % | 42 % | 42 % |
| Roßkopf–Freiburg | 4 % | 77 % | 77 % |
| Karlsruhe–Bad Herrenalb | 1 % | 7 % | 23 % |

Für 77 km von Karlsruhe nach Freudenstadt brauchte `mtb` 2,6 s, `gravel` 1,2 s. Das eigene Profil brauchte dafür 1,2 s.

Vorgeschlagene Runde, 30 km mit „Schwer“ ab Durlach: Die beste Runde fährt den Strommasten-Downhill (S3) und „From DACHS Till Dawn“ (S2) ganz, zusammen rund 11 km auf Trails ab S1. Vorher kam keiner der beiden vor. Ab Bad Herrenalb mit „Mittel“ stieg der Anteil ab S1 im Schnitt von 17 auf 30 %. Die Suche vergleicht 450 Runden in 9 bis 16 Sekunden.

Im Regierungsbezirk Karlsruhe gibt es 5.240 Trails, sie belegen 1,4 MB.

Tests: Jede Stufe hält ihre Grenze ein, wo es einen leichteren Weg gibt, und bergauf und bergab ergeben am Königstuhl verschiedene Wege.

### Später

- Im Suchfeld auch beliebte Orte unterwegs vorschlagen, z. B. ein Café, in dem oft Pause ist. Zuhause, häufige Starts und Ziele gibt es schon.
- Abfahrt, Öffnungszeiten bei der Ankunft und Wetter entlang der Route sind gebaut, aber noch nicht auf echten Fahrten geprüft. Was noch fehlt, steht in [WETTER.md](WETTER.md).
- Eigenen Orten einen Namen geben, z. B. „Büro“.
- Betrieb im Internet für eingeladene Nutzer und eigene Daten für Orte. Der Plan steht in [ONLINE.md](ONLINE.md).
- Touren vom Handy aus auf den Garmin übertragen. Mögliche Wege und der verworfene Versuch mit Bluetooth stehen in [GARMIN-SYNC.md](GARMIN-SYNC.md).
- Gefahrene Strecken der Apple Watch ohne Handgriff übernehmen. Der Abruf von Garmin und eine erste App für das iPhone sind gebaut. Beides steht in [RIDE-SYNC.md](RIDE-SYNC.md).
- Rad einer Fahrt zuordnen, mit Zubehör wie Kette und Kettenblatt, um die Abnutzung zu verfolgen.
- Expertenmodus, z. B. mit feineren Höhenlinien. Die Anwendung zeigt sonst nur das Wesentliche.
- Satellitenbilder mit API-Key von Esri laden. Der Zugriff ohne Key funktioniert, ist aber nicht eindeutig erlaubt. Deshalb ist der Satellit standardmäßig ausgeschaltet (`WEGELUST_MAP_SATELLITE_ENABLED`).
- Beim Planen zwischenspeichern, ohne das Planen zu verlassen.
- Gespeicherte Touren beim Planen einblenden, als Knopf neben den gefahrenen Strecken.
- Zu Phase 5: Zwischenstände anzeigen, während weitere Runden berechnet werden, und die Berechnung abbrechen können.
- Importierte Pläne mit eigener Geschwindigkeit. Bisher gilt für sie immer die des Rads aus den Einstellungen.
  - Enthält die Datei Zeiten, den Schnitt daraus berechnen (Strecke durch Fahrzeit ohne Stopps, wie bei Fahrten) und mit der Tour speichern. Beim Import als Plan werden die Zeiten bisher verworfen.
  - Wird eine Fahrt als Plan übernommen, ihren Schnitt mitnehmen.
  - Ohne Zeiten, oder wenn der Schnitt nicht zwischen 5 und 60 km/h liegt, bleibt es bei der Geschwindigkeit des Rads.
  - Eingabefeld in der Detailansicht, weil sich importierte Pläne nicht im Planer bearbeiten lassen.
- Phase 6: Bilder und der Import von Komoot sind fertig, siehe [KOMOOT-IMPORT.md](KOMOOT-IMPORT.md).
- Zu Phase 7: Rundreisen über mehrere Tage.

## Teilen

- [x] Touren und Fahrten bekommen auf Wunsch einen öffentlichen Link. Wer ihn kennt, sieht die Strecke ohne Konto und kann sie als GPX herunterladen.
- [x] „Teilen“ lässt sich bei der Tour aufklappen, bei Fahrten unter der Zeit. Auch zugeklappt steht dort, ob nur du sie siehst.
- [x] Es gibt immer nur einen Link. Endet er, gilt er nie wieder, ein neuer lautet anders. Er endet auch mit der Tour, und solange das Konto gesperrt ist.
- [x] Das Formular fragt, was zusätzlich sichtbar sein soll. Ein Haken gibt also immer etwas frei, anfangs ist keiner gesetzt. Start und Ziel sind einzeln wählbar. Um sie liegt ein Kreis mit 1200 m Radius, dessen Mitte zufällig um bis zu 500 m versetzt ist. Die Linie beginnt erst, wo sie ihn verlässt. Er gilt für alle Links, sonst ließe sich der Ort aus den Überschneidungen ableiten. Gespeichert ist nur die versetzte Mitte. Auslaufende Punkte am Ende der Linie zeigen, dass dort etwas fehlt. Geschnitten wird auf dem Server, auch Zahlen, Anstiege, Orte und Bilder verraten nichts. Führt die Strecke unterwegs noch einmal am Start vorbei, bleibt das sichtbar.
- [x] Bilder sind anfangs verborgen. Werden sie gezeigt, dann alle außer denen vom verborgenen Start und Ziel. Bei Bildern ohne Standort ist das nicht erkennbar, deshalb bittet das Formular, vorher nachzusehen.
- [x] Von Fahrten ist der Tag sichtbar, aber keine Uhrzeit und keine Pausen. Die Punkte aufgezeichneter Linien haben gleiche Abstände, damit sie weder Pausen noch Tempo verraten. Das GPX enthält nur Name, Strecke und Höhe.
- [x] „Geteilt“ steht unter „Touren“ neben „Gefahren“ und „Geplant“ und listet beide Arten auf, solange es öffentliche Links gibt. Jeder Link lässt sich dort direkt kopieren. Danach weht etwas zur Jahreszeit davon: Blüten, Blätter oder Schnee.
- [x] Beim Bearbeiten einer geteilten Tour steht im Dialog zum Speichern, dass andere die Änderungen sofort sehen.
- Das gemeinsame Testkonto kann nicht teilen.

## Datenschutz

Orte, Routen und die Suche nach Adressen kommen vom eigenen Server, dafür geht keine Position und kein Suchtext an andere. Von Geofabrik lädt er nur ganze Regionen.

Die Ausnahme ist das Wetter: Dafür gehen grobe Orte entlang der Route an Open-Meteo, in einem Raster von etwa 11 × 7 km und ohne Abfahrt oder Nutzer. Jeder kann es in den Einstellungen ausschalten.

Karten lädt der Browser direkt bei ihren Anbietern. Sie sehen die IP-Adresse und den Kartenausschnitt.
