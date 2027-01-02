# Plan: Abfahrt und Wetter

Wegelust kennt die Abfahrt und sagt dir beim Planen, was unterwegs wichtig ist: wann du wo bist, ob die Bäckerei dann noch offen hat, wo du eine Regenjacke brauchst, wo der Wind von vorn kommt und ab wann du Licht brauchst.

Stand: 02.01.2027. Die Schritte 1 bis 5 sind gebaut, nur zwei Prüfungen in Schritt 4 fehlen noch. Schritt 6 steht aus: Auf echten Fahrten ist noch nichts geprüft. Die Gestaltung folgt dem Entwurf „G: Wetterkarte“.

## Ziel

- **Abfahrt** als eigene Angabe im Planer, unabhängig vom Wetter. Alles andere baut darauf auf.
- **„Gut zu wissen“** meldet sich von selbst, ohne dass man daran denken muss, und nur mit dem, was wichtig ist.
- **Umschalter „Steigung | Wetter“** wechselt Karte und Höhenprofil zusammen. So bleibt die Box so hoch wie bisher.

Nicht dabei sind Baustellen und Sperrungen, die beste Startzeit, Temperatur und der Einfluss auf „Neues entdecken“, siehe [Später](#später).

## Entscheidungen

Mit dem Nutzer entschieden:

| Thema | Entscheidung | Begründung |
|---|---|---|
| Anbieter | Open-Meteo, kostenloser Zugang | Keine Anmeldung, beliebige Koordinaten. Erlaubt für nicht kommerzielle Anwendungen. |
| Ort der Abfahrt | Oben im Panel, neben Rad und Verpflegung | Davon hängen auch Öffnungszeiten, Campingplätze und später Sperrungen ab |
| Hinweise | Im Panel, nur Wichtiges | Ein vollständiger Fahrplan und Warnungen über dem Profil waren zu viel |
| Wetteransicht | Regen als Balken von unten, dazu Wind und Tageslicht, **ohne** Höhenlinie | Beides übereinander war nicht verständlich |
| Abfahrt speichern | Nein. Sie gilt nur, solange man plant oder eine Tour ansieht. | Eine Tour fährt man mehrmals, eine Abfahrt ist einmalig. Gespeichert würde sie außerdem verraten, wann jemand nicht zu Hause ist. |
| Karte | Regen als Schleier, ein Schild, wo eine Regenjacke nötig ist, und bewegte Windpfeile an der Strecke | Wie bei Wetterkarten |

So gebaut, kann aber noch geändert werden:

| Thema | Lösung | Begründung |
|---|---|---|
| Abfrage | Von selbst, sobald es eine Route gibt und die Abfahrt in den nächsten 7 Tagen liegt. In den Einstellungen abschaltbar. | Sonst könnten sich Warnungen nicht von selbst melden. Hat Folgen für den [Datenschutz](#datenschutz). |
| Zugriff | Nur der Server fragt ab, nie der Browser | Open-Meteo sieht keine IP-Adressen der Nutzer, und ein gemeinsamer Zwischenspeicher spart Abfragen |
| Genauigkeit | Mitte einer Rasterzelle von 0,1°, rund 11 × 7 km | Verrät weder Adresse noch genaue Strecke |
| Berechnung | Ankunft, Öffnungszeiten, Stufen und Hinweise in Java, der Browser zeigt nur an | Wie bei den anderen Entscheidungen im Backend |
| Öffentliche Links | Ohne Abfahrt, Hinweise und Wetter | Sonst könnten Fremde das Kontingent verbrauchen |
| Dauer | Bleibt auch bei Gegenwind gleich | Die Geschwindigkeit ist ein Schnitt, den der Nutzer selbst festlegt |

## Abfahrt

- Eine Zeile „Abfahrt“ mit Tag und Uhrzeit, in allen Modi
- Vorgeschlagen ist die nächste volle Stunde, nach 17 Uhr der nächste Tag um 9 Uhr.
- Wählen lassen sich nur Tage, für die es bis zum Abend eine Vorhersage gibt, also heute und meist die sechs Tage danach. Ohne Wetter gibt es keine Grenze. Den letzten Tag nennt der Server.
- Eine eigene Eingabe bleibt, bis man die Seite neu lädt oder eine andere Tour öffnet. Danach gilt wieder der Vorschlag. Liegt sie inzwischen in der Vergangenheit, ebenfalls.
- Sie steht weder in der Datenbank noch im Browser-Speicher, in öffentlichen Links, GPX oder FIT.
- Ankunft = Abfahrt + Entfernung ÷ Geschwindigkeit der Tour. Pausen zählen nicht, ein Hinweis an der Zeile sagt das.
- Die Wegpunkte zeigen ihre Ankunftszeit neben dem Namen, Wegpunkte hinter einer Tagesgrenze auch den Tag.
- **Mehrtagestouren:** Jeder Fahrtag beginnt zur selben Uhrzeit. Das Datum ergibt sich aus `TripDay.number`, darin sind Ruhetage schon mitgezählt.
- Es gilt `WEGELUST_TIME_ZONE`, auch über die Zeitumstellung hinweg.

## Gut zu wissen

Ein Abschnitt unter „Neues entdecken“. Jeder Hinweis nennt Ort und Uhrzeit. Ein Klick zeigt die Stelle auf der Karte, bei Wetter wechselt er zur Wetteransicht.

| Hinweis | Wann er erscheint |
|---|---|
| Geschlossen | Ein Wegpunkt oder vorgemerkter Ort hat bei der Ankunft zu, oder er schließt innerhalb von 15 Minuten |
| Späte Ankunft | Ankunft an einer Übernachtung nach ihrer Schließzeit. Ist keine bekannt, ab 20 Uhr mit dem Zusatz „Öffnungszeiten unbekannt“. |
| Regenjacke | ab 1 mm pro Stunde |
| Gewitter | wenn die Vorhersage es nennt, immer an erster Stelle |
| Böen | ab 50 km/h, mit „von vorn“, „von hinten“, „von links“ oder „von rechts“ |
| UV-Strahlung | ab Index 6 |
| Licht | Ankunft nach Sonnenuntergang oder Abfahrt vor Sonnenaufgang |

- Höchstens vier sind sichtbar, das Gefährlichste zuerst, der Rest hinter „Mehr anzeigen“.
- Gibt es nichts zu melden, steht dort eine Zeile, zum Beispiel „Trocken, wenig Wind“.
- Ab dem vierten Tag im Voraus heißen Wetterhinweise „Tendenz“. Reicht eine Mehrtagestour über die 7 Tage hinaus, steht dort, ab wann es eine Vorhersage gibt. Die übrigen Hinweise funktionieren immer.

### Öffnungszeiten

Sie sind als Text aus OpenStreetMap gespeichert (`opening_hours`). [OpeningHoursParser](https://github.com/simonpoole/OpeningHoursParser) zerlegt ihn nur. Ob ein Ort zu einer Zeit offen ist, rechnet Wegelust selbst aus.

- Ausgewertet werden Wochentage, Uhrzeiten, auch über Mitternacht, Monate und geschlossene Tage.
- Feiertage kommen aus [Jollyday](https://github.com/focus-shift/jollyday). Land und Bundesland, Kanton oder Département des Orts kennt Photon auf dem eigenen Server. Eine Liste der Länder gibt es nicht: Für neue Regionen genügen ihre Daten in Photon.
- Nennt der Text Feiertage (`PH`), gilt an einem Feiertag, was dort steht. Sonst ist die Öffnungszeit „unbekannt“, außer der Ort hat an dem Wochentag ohnehin zu oder immer offen. Dasselbe gilt, wenn nur in einigen Gemeinden Feiertag ist, und an jedem Tag, solange Photon nicht antwortet.
- Alles andere ergibt „unbekannt“.
- „Unbekannt“ sieht nie aus wie „offen“. Außer bei Übernachtungen erzeugt es keinen Hinweis, steht aber am Ort selbst.
- Viele Campingplätze nennen nur ihre Saison. Dann prüft Wegelust die Saison, die Uhrzeit bleibt unbekannt.
- Die Liste der Verpflegung an der Route hängt nicht von der Abfahrt ab, denn beim Planen steht der Tag oft noch nicht fest. Sie zeigt die übliche Woche in wenigen Worten, zum Beispiel „7–20 Uhr, sonntags zu“. Das Popover nennt alle Tage.
- Üblich ist, was an mehr als der Hälfte der offenen Tage gilt, sonst steht dort „wechselnde Zeiten“. Genannt werden höchstens zwei Abweichungen: zuerst Ruhetage, dann Tage, an denen ein Ort mindestens zwei Stunden früher oder später öffnet oder schließt. Alles Kleinere macht daraus nur ein „meist“.
- Eine Saison steht da wie ein Ruhetag: „10–22 Uhr, Nov–Jan zu“, in der Winterpause „Nov–Jan zu, sonst 10–22 Uhr“. Das Popover hat für jeden Zeitraum einen Abschnitt. Pausen unter vier Wochen stehen nur dort.
- „Nov-Jan off“ allein sagt nichts über die übrigen Monate, sie sind „unbekannt“ und nicht geschlossen.
- Ist der Text nicht eindeutig, steht er unverändert da. Sagt das Popover nicht alles, zum Beispiel an Ostern, steht er dort zusätzlich. Ohne Text heißt es bei Läden, Cafés und Tankstellen „Zeiten unbekannt“.

### Tageslicht

Sonnenauf- und -untergang berechnet der Server selbst mit [commons-suncalc](https://github.com/shred/commons-suncalc). Das braucht keine Abfrage und gilt für jedes Datum.

## Wetteransicht

### Statt des Höhenprofils

Von oben nach unten, alles zur jeweiligen Ankunftszeit:

1. **Licht:** ein Streifen von hell über Dämmerung bis dunkel, mit der Uhrzeit des Sonnenuntergangs
2. **Wind:** in Worten, mit den Böen als Zahl, zum Beispiel „Gegenwind 62“. Ab 50 km/h ist es hervorgehoben. Kurze Wechsel in Kurven fasst der Server zusammen (`WindStretch`), damit es wenige Stücke bleiben. Davor steht ein Symbol (`wind-icon.js`). Ist es zu eng, fällt zuerst das Wort weg.
3. **Regen:** Balken von unten nach oben in mm pro Stunde. Eine feine Linie zeigt, ab wann man eine Regenjacke braucht, darüber sind die Balken kräftiger. Dahinter steigt in der Dämmerung eine graue Fläche bis zur Nacht an und fällt morgens wieder ab.
4. **Zeitachse** mit den Wegpunkten

Die Box behält ihre Höhe. Die Quelle steht darunter.

### Während des Ladens

Aus drei Varianten ausgesucht. Die Zeiten stehen in `patience.js`.

- Unter 0,4 Sekunden ist nichts zu sehen, sonst würde es flackern. Ab 3,5 Sekunden steht dort „Dauert gerade etwas länger …“.
- **Zum ersten Mal:** graue Flächen, wo gleich Hinweise und Balken stehen, damit nichts springt. Auf der Karte steht „Regen wird geladen …“.
- **Nach einer Änderung:** Die alten Werte bleiben blass stehen, bis die neuen da sind. Über dem Verlauf läuft ein Balken, darunter steht, worauf man wartet.
- Der Regen auf der Karte kommt nach dem Rest und wird getrennt gemeldet.
- Fehlt am Ende etwas, gibt es „Nochmal versuchen“.

### Karte

- **Regen** als weicher, heller Schleier über der ganzen Karte, ohne Stufen und Kanten. Je stärker, desto kräftiger. Wo man eine Regenjacke braucht (ab 1 mm), steht ein Schild.
- **Wind** nur an der Strecke, jeweils zu der Zeit, zu der man dort ist. Über die ganze Karte wäre es zu viel.
  - Bewegte Pfeile wehen gegen die Route, bei Gegen- und Rückenwind daneben entlang. Je stärker die **Böen**, desto schneller, länger und dicker. An jedem Ort ziehen sie mit gleichbleibendem Tempo und Abstand durch eine kurze Bahn. Der vordere verblasst genau so stark, wie der nächste erscheint.
  - Auf der anderen Seite stehen ein Symbol und die Böen als Zahl, ohne Wort, in der Mitte des Stücks oder gleichmäßig verteilt. Liegt dort ein Wegpunkt, rücken sie an der Strecke weiter. Das Symbol zeigt dich als Spitze und den Wind als Pfeil. Auf der Karte ist es gedreht wie die Strecke, im Verlauf fährst du immer nach oben.
  - Die Pfeile gehören zu festen Orten. Beim Hineinzoomen kommen weitere dazu. Wo sie sich, ein Schild, einen Wegpunkt oder in engen Kurven die Strecke verdecken würden, entfallen sie.
- **Die Route** hat in dieser Ansicht eine einzige Farbe, ist etwas breiter und zeigt mit weißen Winkeln die Fahrtrichtung.

### Zeit verschieben

Eine Wetterkarte zeigt immer nur einen Moment, eine Tour dauert Stunden. Deshalb gehören beide zusammen: Wer im Verlauf einen Zeitpunkt wählt, sieht auf der Karte, wo er dann ist und welches Wetter dort und ringsum herrscht. „Abspielen“ fährt die ganze Tour ab.

- Auf der Karte zeigt nur ein Punkt, wo man ist. Was dort gilt, steht im Verlauf.
- Der Regler lässt sich mit den Pfeiltasten bedienen und liest vor, was am Punkt gilt: „20:53 Uhr bei 47 km, Regenjacke, 9 mm/h, Seitenwind von links, Böen 48“
- Ist im System weniger Bewegung eingestellt, stehen die Pfeile still. „Abspielen“ startet ohnehin nie von selbst.
- Sonst zeichnet der Browser die Pfeile nur, solange die Ansicht offen und der Tab sichtbar ist.

**Grenze:** Die Vorhersage nennt Regen pro Stunde. Zwischen zwei Stunden blendet Wegelust über. Im Entwurf zieht das Regengebiet weiter, in Wirklichkeit wird es an einer Stelle schwächer und an der nächsten stärker.

### Gegenwind und Rückenwind

Für jedes Stück zwischen zwei Punkten der Linie:

```
Gegenwind = Windgeschwindigkeit × cos(Windrichtung − Fahrtrichtung)
```

Die Windrichtung ist die, **aus** der der Wind kommt. Fahrt nach Westen (270°) bei Westwind (270°) mit 20 km/h ergibt also 20 km/h Gegenwind, ein negativer Wert ist Rückenwind. Abschnitte von 1 km bekommen das nach Länge gewichtete Mittel, in Serpentinen heben sich die Richtungen dadurch auf. Ab 8 km/h zählt es als Gegenwind oder Rückenwind, sonst ab 8 km/h von der Seite als Seitenwind von links oder rechts, darunter heißt es „Wenig Wind“.

Der Wind gilt für 10 m Höhe über freiem Gelände. Im Wald und im Tal ist er meist schwächer. Wegelust rechnet das nicht um.

## Open-Meteo

Gelesen und mit Testabfragen geprüft am 01.01.2027.

| Thema | Ergebnis |
|---|---|
| [Nutzung](https://open-meteo.com/en/terms) | Nicht kommerziell. Als Beispiel genannt sind private oder gemeinnützige Websites ohne Abos und Werbung. Wer Wegelust selbst betreibt und damit Geld verdient, braucht einen bezahlten Zugang oder einen eigenen Server. |
| Limits | 600 Abfragen pro Minute, 5.000 pro Stunde, 10.000 pro Tag, 300.000 pro Monat |
| Zählweise | **Jeder Punkt zählt als eine Abfrage**, auch mehrere in einer Anfrage. Gemessen am nicht dokumentierten Header `X-RateLimit-Cost`. 7 Tage mit 7 Variablen kosten pro Punkt 1, 16 Tage mit 6 Variablen ebenfalls. |
| [Lizenz der Daten](https://open-meteo.com/en/licence) | CC BY 4.0. Überall, wo Wetterdaten stehen, auch bei „Gut zu wissen“, gehören der Link auf Open-Meteo, der auf die Lizenz und ein Hinweis auf Änderungen dazu. |
| Protokolle | Können Koordinaten enthalten und werden nach 90 Tagen gelöscht |
| Fehler | Status 400 mit `{"error": true, "reason": "…"}`. Was beim Überschreiten der Limits kommt, ist nicht dokumentiert. |

Abgefragt werden `precipitation`, `precipitation_probability`, `weather_code`, `wind_speed_10m`, `wind_direction_10m`, `wind_gusts_10m` und `uv_index`, stündlich, in UTC.

Regen, Wahrscheinlichkeit und Böen beschreiben die **vorangegangene** Stunde. Bei Ankunft um 14:20 Uhr gilt dafür der Wert von 15 Uhr, für Wind und Richtung die nächstgelegene Stunde, hier 14 Uhr.

### Kontingent

| Wofür | Wann | Zellen, geschätzt |
|---|---|---|
| Zellen an der Route | Beim Planen, für „Gut zu wissen“ und den Verlauf | 10 bis 15 bei 100 km |
| Zellen der Umgebung | Erst beim Öffnen der Wetteransicht, für den Regen auf der Karte | bis 80 |

- Die Umgebung ist so groß, dass sie die Karte füllt, wenn die ganze Route zu sehen ist, und hängt nur von der Route ab. Verschieben der Karte kostet so nichts, weiter weg läuft der Regen weich aus.
- Je größer die Umgebung, desto weiter liegen die Zellen auseinander, damit es höchstens 80 sind. Sie liegen auf einem festen Raster, Touren in derselben Gegend teilen sie sich also. Die Zellen an der Route sind schon geladen und machen die Karte dort genau (`RainField`).
- Jede Zelle wird gleich mit allen 7 Tagen geladen. Eine andere Abfahrt braucht dann keine neue Abfrage.
- Caffeine hält Zellen 1 Stunde, höchstens 2.000 und nie über Mitternacht (UTC), weil dann ein Tag dazukommt. Wollen mehrere gleichzeitig dieselbe, wird sie einmal geladen.
- Nur fehlende Zellen werden angefragt, sortiert nach Koordinaten, damit die Reihenfolge nicht die Fahrtrichtung verrät. Höchstens 100 pro Aufruf.
- Beim Ziehen eines Wegpunkts wartet die Abfrage bis zum Loslassen.
- Ein eigener Zähler stoppt bei 8.000 am Tag und 400 pro Minute. Das Testkonto bekommt davon höchstens 1.000 am Tag und 100 pro Minute. Die letzten 2.000 des Tages sind für Zellen an der Route reserviert, zuerst fällt also die Umgebung weg.
- Antwortet Open-Meteo nicht oder mit 429, pausieren die Abfragen für eine Minute. Lehnt es nur eine einzelne Anfrage ab, geht es für andere weiter.

## Umsetzung im Code

### Backend

| Package | Inhalt |
|---|---|
| `de.wegelust.departure` | `Arrivals` berechnet, wann man wo ist, auch über mehrere Tage. `Daylight` kennt Sonnenauf- und -untergang. |
| `de.wegelust.poi` | `OpeningHours` antwortet für eine Uhrzeit mit offen, geschlossen oder unbekannt und nennt die nächste Änderung |
| `de.wegelust.holiday` | `Holidays` verbindet Jollyday mit der Region, in der ein Ort laut Photon liegt |
| `de.wegelust.weather` | `WeatherProvider` als Interface, `OpenMeteoClient` nach dem Vorbild von `PhotonClient` und ohne Koordinaten im Log, `WeatherCell`, `Forecast`, `Forecasts` mit Zwischenspeicher und Kontingent, `RouteWeather` für Wind und Stufen |
| `de.wegelust.advice` | `RideAdvice` sammelt alle Hinweise, ordnet und begrenzt sie. Spätere Quellen wie Sperrungen kommen hier dazu. |

| Endpunkt | Antwort |
|---|---|
| `POST /api/ride-advice` | Ankunftszeiten, Hinweise, Tageslicht und der Verlauf von Regen und Wind. Ohne Wetter funktioniert er weiter und sagt, warum es fehlt. |
| `POST /api/weather-area` | Raster der Umgebung mit stündlichen Werten für die Dauer der Tour, dazu die Grenzen der Stufen |

Beide gibt es nur für Angemeldete. Sie erhalten Linie, Abfahrt, Geschwindigkeit (5 bis 60 km/h) und Fahrtage, der erste auch die Orte. Die Länge prüft `Geo.isTooLong`. Für beide gilt das `WorkLimit`: Zwei Anfragen laufen pro Nutzer gleichzeitig, im Testkonto zwei für alle zusammen, weitere warten bis zu 10 Sekunden.

**Migration:** nur `settings.weather` (an oder aus), in Schritt 3

### Browser

| Datei | Aufgabe |
|---|---|
| `departure.js` | Zeile „Abfahrt“ und Ankunftszeiten an den Wegpunkten |
| `ride-advice.js` | „Gut zu wissen“ |
| `weather-profile.js` | Verlauf mit Regler und „Abspielen“. Eigene Datei, weil er mit dem Höhenprofil nur die Breite gemeinsam hat. |
| `weather-map.js` | Regen als Bild, geglättet zwischen den Zellen, und Windpfeile an der Strecke auf einer Zeichenfläche über der Karte |
| `wind-stream.js` | Aussehen, Tempo und Ein- und Ausblenden der Windpfeile |
| `patience.js` | Sagt, ab wann ein Warten angezeigt wird und ab wann es ungewöhnlich lange dauert |
| `ride.js` | Fragt den Server, sobald sich Route, Abfahrt oder Geschwindigkeit ändern, und verbindet die anderen |

`planner.js` sagt, was gerade geplant oder angesehen wird. Farben kommen als Tokens in `tokens.css`. Blau ist dort bisher gemieden, weil es wie Wasser aussieht. Für Regen ist es als durchscheinende Fläche vertretbar, auf Karte und Satellit angesehen. Die Content Security Policy bleibt, wie sie ist.

### Konfiguration

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_WEATHER_ENABLED` | `true` | Blendet das Wetter für alle aus und verhindert jede Abfrage |
| `WEGELUST_WEATHER_URL` | `https://api.open-meteo.com` | Für einen eigenen Server von Open-Meteo |
| `WEGELUST_WEATHER_DAILY_LIMIT` | `8000` | Höchstzahl abgefragter Zellen am Tag |

## Datenschutz

Wegelust verspricht, dass für Routen und Orte keine Position den Server verlässt. Das Wetter ist die einzige Ausnahme. Diese Texte nennen sie, und müssen bei Änderungen an der Abfrage angepasst werden:

- `privacy.html`: Für jede geplante Route gehen grobe Orte (Raster von etwa 11 × 7 km) an Open-Meteo, solange das Wetter eingeschaltet ist. IP-Adresse, Name und Abfahrt gehen nicht mit. Der Satz „Dafür verlässt keine Position den Server“ nennt diese Ausnahme.
- `DIENSTE.md`: Tabelle und letzter Absatz
- `PLAN.md`: Abschnitt „Datenschutz“
- `landing.html`: Open-Meteo bei den offenen Projekten
- `BETRIEB.md`: Umgebungsvariablen und die Bedingung „nicht kommerziell“

## Schritte

Jeder Schritt ist für sich nützlich und kann einzeln veröffentlicht werden.

### Schritt 1: Abfahrt

- [x] Zeile „Abfahrt“ in allen Modi, mit Vorschlag
- [x] Ankunftszeiten an Wegpunkten und Tagen
- [x] Tests: Mitternacht, Zeitumstellung, Ruhetage, Abfahrt in der Vergangenheit

### Schritt 2: Gut zu wissen, ohne Wetter

- [x] Zuerst zählen, welche Schreibweisen von `opening_hours` in den importierten Regionen vorkommen und wie viele davon auswertbar sind

  Regierungsbezirk Karlsruhe, 01.01.2027: 3.622 von 7.893 Orten haben Öffnungszeiten, in 2.181 Schreibweisen. 3.616 davon kann der Parser lesen. Feiertage kommen bei 970 vor, 207 haben immer offen.
- [x] `OpeningHours`, `Holidays` und `Daylight`
- [x] `RideAdvice`, `POST /api/ride-advice` und der Abschnitt im Panel
- [x] Hinweise „Geschlossen“, „Späte Ankunft“ und „Licht“

### Schritt 3: Wetterhinweise

- [x] `OpenMeteoClient`, Zwischenspeicher und Kontingent
- [x] `RouteWeather`, Hinweise zu Regen, Gewitter, Böen und UV-Strahlung
- [x] Schalter in den Einstellungen und die Texte aus [Datenschutz](#datenschutz)
- [x] Tests gegen einen nachgebauten Server (`HttpServer`, wie in `GeocoderTest`), nie gegen Open-Meteo: eine Zelle (Objekt statt Liste), mehrere, 400, 429, Zeitüberschreitung, Limit erreicht, gleichzeitige Abfragen. Wind aus allen Richtungen und Serpentinen als Unit-Tests.

### Schritt 4: Wetteransicht

- [x] Umschalter „Steigung | Wetter“
- [x] Verlauf mit Licht, Wind und Regen, Regler und „Abspielen“
- [x] `POST /api/weather-area`, Regenflächen und bewegte Pfeile
- [x] Prüfen: Tastatur, weniger Bewegung, Satellit
- [ ] Prüfen: mit einem echten Screenreader und die Rechenzeit der Animation auf einem schwachen Laptop

### Schritt 5: Gespeicherte und mehrtägige Touren

- [x] „Gut zu wissen“ und Wetteransicht unter „Touren“, kurz vor der Fahrt ist es am nützlichsten
- [x] Bei Mehrtagestouren Hinweise nach Tagen geordnet, die Wetteransicht zeigt den ausgewählten Tag

### Schritt 6: Ausprobieren

- [ ] Mit dem echten Open-Meteo ansehen. Bisher liefen Tests und Browser nur gegen einen nachgebauten Server.
- [ ] Vor dem Veröffentlichen die Datenschutzerklärung lesen und den Sitz von Open-Meteo (dort steht Schweiz) prüfen
- [ ] Eine Aufzeichnung unter „Gefahren“ öffnen: Dort darf nichts von Abfahrt und Wetter erscheinen
- [ ] Auf echten Fahrten vergleichen und die Grenzen anpassen
- [ ] Abfragen pro Tag auf dem Server beobachten (Metrik `wegelust.weather.cells`)

## Risiken

| Risiko | Umgang |
|---|---|
| Öffnungszeiten in OpenStreetMap sind falsch oder veraltet | Der Hinweis nennt die Zeiten, damit man sie prüfen kann. „Unbekannt“ bleibt sichtbar. |
| Zu viele Hinweise, niemand liest sie mehr | Höchstens vier, Grenzen nach echten Fahrten anpassen |
| Kostenloser Zugang wird eingeschränkt | Abschaltbar, eigener Server oder anderer Anbieter hinter `WeatherProvider`. Abfahrt, Öffnungszeiten und Licht funktionieren ohne ihn. |
| Jemand verlässt sich bei Gewitter im Gebirge darauf | „Tendenz“, Zeitpunkt der Vorhersage sichtbar, nie „sicher trocken“ |
| Im Gebirge weicht das Wetter innerhalb einer Zelle ab | Bekannte Grenze. Kleinere Zellen kosten mehr Abfragen und verraten mehr. |

## Später

- **Baustellen und Sperrungen:** Zuerst eine Quelle suchen, die Zeiträume kennt. Danach sind es weitere Hinweise in „Gut zu wissen“, und die Route kann sie umfahren.
- Abfahrten vergleichen: „Um 14 statt 11 Uhr bleibt es trocken“. Die Daten liegen dann schon im Zwischenspeicher.
- Abfahrt speichern, falls sie beim Wiederöffnen fehlt, am ehesten nur für Mehrtagestouren mit festem Termin
- Pausen in die Ankunftszeiten einrechnen
- Regionale Feiertage weiterer Länder: Heißt eine Region in Photon anders als in Jollyday, ist die Öffnungszeit an ihren eigenen Feiertagen „unbekannt“. Abweichende Namen stehen in `Holidays`, bisher für Bremen und das Elsass.
- Runden in „Neues entdecken“ nach Wind und Regen ordnen, ohne andere auszuschließen
- Rundkurs umdrehen, wenn der Rückenwind dann auf dem Heimweg kommt
