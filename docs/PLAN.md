# Umsetzungsplan

Stand: 2026-12-28. Grundlage ist die [README](../README.md).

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
| POIs | Öffentliche Overpass API hinter einem Interface, mit Cache | Kein eigener OSM-Import. Die URL ist konfigurierbar, ein eigener Container ist später möglich. |
| Kartenkacheln | OpenFreeMap, URL konfigurierbar | Kostenlos und ohne API-Key. |
| Import | Nur GPX-Upload, mehrere Dateien auf einmal | Komoot bietet keinen offiziellen Massen-Export. |
| Datenmodell | Geplante Route und gefahrene Aufzeichnung sind getrennt | Nur Aufzeichnungen gehören in die Heatmap. |
| Betrieb | Später auf einem Synology DS720+, nur für eine Person | Die Suche nach Runden ist deshalb durch Zeit begrenzt und nicht durch eine feste Anzahl. |
| Technik | Java 25 LTS, Spring Boot 4.2, Maven Wrapper, Flyway, Testcontainers | UI auf Deutsch, Code auf Englisch. |

## Phasen

### Phase 0: Fundament

- [x] Spring-Boot-Projekt mit Thymeleaf, WebJars, Importmap und CSS Tokens
- [x] Docker Compose mit PostgreSQL und BRouter, Skript zum Laden der Segmente
- [x] Startseite mit MapLibre-Karte und OSM-Attribution

### Phase 1: Route planen

- [x] Wegpunkte setzen, verschieben und löschen
- [x] Modi A nach B und Rundkurs
- [x] Rennrad: ruhig (Standard, meidet Landstraßen) oder schnell
- [x] Gravel: mehr Schotter (Standard) oder schnell
- [x] Distanz, Höhenmeter und Höhenprofil
- [x] Stärkste Steigung mit ihrer Länge, gemittelt über mindestens 200 m
- [x] Dauer aus einstellbarer Geschwindigkeit (Standard: Rennrad 25 km/h, Gravel 18 km/h), gemerkt pro Rad
- [x] Reihenfolge der Wegpunkte im Menü per Drag and drop oder Tastatur ändern
- [x] Verständliche Fehlermeldung, wenn BRouter keine Route findet oder nicht erreichbar ist

### Phase 2: Touren und GPX

- [x] Geplante Routen speichern, auflisten, bearbeiten und löschen
- [x] GPX-Export für Garmin
- [x] GPX-Import mit mehreren Dateien, Auswahl geplant oder gefahren, Erkennung von Duplikaten
- Importierte Planungen behalten ihren Verlauf und haben keine Wegpunkte. Sie lassen sich umbenennen, aber nicht umplanen.

### Phase 3: Heatmap

- [x] Gefahrene Tracks als ein- und ausschaltbare Kartenebene
- [x] Häufig befahrene Abschnitte sind stärker hervorgehoben

### Phase 4: POIs

- [x] Supermärkte, Bäckereien, Tankstellen und Friedhöfe entlang der Route, Abstand einstellbar (Standard 500 m)
- [x] POI als Wegpunkt zur Route hinzufügen
- [x] Lücken in der Versorgung anzeigen (Standard: mehr als 20 km ohne POI)

### Phase 5: Auf gut Glück

- [x] Rundkurse ab einem Startpunkt vorschlagen, nach Länge und optional Höhenmetern mit Spielraum
- [x] Richtung automatisch finden: erst eine Runde in jede Richtung, danach werden die besten variiert
- [x] Neue oder bekannte Strecken bevorzugen (Heatmap)
- [x] Verpflegung regelmäßig oder etwa zur Hälfte, geprüft nur für die besten 6 Runden
- [x] Passt keine Runde, erscheinen die nächstbesten mit markierter Abweichung
- [x] Rechenzeit begrenzt und konfigurierbar, Anzahl paralleler Berechnungen nach CPU-Kernen
- [x] Vorschlag auswählen und als Rundkurs verfeinern

### Später

- Zu Phase 5: Zwischenstände anzeigen, während weitere Runden berechnet werden, und die Berechnung abbrechen können.
- Phase 6: Bilder mit GPS-Daten auf der Karte, Zuordnung zu Touren.
- Phase 7: Bikepacking mit Etappen und Übernachtungen.

## Datenschutz

Overpass-Anfragen enthalten den Routenverlauf und gehen an einen fremden Server. Der Anfang und das Ende der Route werden deshalb bei der Abfrage ausgelassen (Länge konfigurierbar).

„Auf gut Glück“ fragt mit eingeschalteter Verpflegung bis zu 6 Runden mit demselben Startpunkt ab. Aus mehreren Runden zusammen lässt sich die Umgebung des Startpunkts eher erraten als aus einer einzelnen.
