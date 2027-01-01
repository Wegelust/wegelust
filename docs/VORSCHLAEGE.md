# Wie Vorschläge entstehen

Wie Wegelust Runden und Mehrtagestouren berechnet und wie sich die Rechenzeit einstellen lässt. Der Code dazu liegt in den Paketen `suggestion` (Runden und andere Wege) und `trip` (Mehrtagestouren).

## Rechenzeit für „Neues entdecken“

Wegelust berechnet Runden, bis die Zeit um ist, und zeigt die besten der bis dahin fertigen. Ein langsamer Rechner vergleicht also weniger Runden. Lange Runden bekommen mehr Zeit, z. B. 60 Sekunden bei 300 km. Passt bis dahin keine zu Länge und Höhenmetern, rechnet Wegelust weiter, bis es eine gibt oder die Höchstzeit erreicht ist.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_SUGGESTIONS_TIME_BUDGET` | `20s` | Zeit für die Berechnung der Runden bis 100 km, bei längeren entsprechend mehr. Andere Wege für eine Route oder einen Abschnitt unter 60 km bekommen weniger, mindestens 30 % |
| `WEGELUST_SUGGESTIONS_MAX_TIME_BUDGET` | `110s` | Höchstzeit, wenn noch keine Runde passt |
| `WEGELUST_SUGGESTIONS_MAX_CANDIDATES` | `150` | Höchstzahl berechneter Runden, oder Wege für einen Abschnitt |
| `WEGELUST_SUGGESTIONS_SUPPLY_BUDGET` | `30s` | Zusätzliche Zeit für die Suche nach Verpflegung |
| `WEGELUST_BROUTER_PARALLELISM` | `0` | Gleichzeitige Berechnungen, höchstens 4. `0` richtet sich nach den CPU-Kernen |

## Wie Mehrtagestouren entstehen

1. **Raster:** Wegelust legt Punkte in ein Raster um die Luftlinie zwischen Start und Ziel. Je mehr Kilometer pro Tag erlaubt sind, desto breiter ist es, höchstens 42 % der Luftlinie auf jeder Seite. Jeder Punkt ist bei jeder Berechnung zufällig etwas verschoben, deshalb führen die Wege durch andere Täler und Orte.
2. **Abschnitte:** BRouter berechnet die Strecken zwischen benachbarten Punkten, passend zu Rad und Wegen.
3. **Wege:** Aus den Abschnitten setzt Wegelust ganze Wege zusammen: kurze, flache und solche mit vielen Höhenmetern. Punkte rücken dabei ins Tal oder auf die Höhe, und überflüssige fallen weg. Jeder Abschnitt führt Richtung Ziel, deshalb gibt es keine Schleifen.
4. **Vorauswahl:** Bis zu 3 kurze oder flache Wege bleiben übrig, dazu bis zu 5 zufällige aus allen, die in Summe den Höchstwerten nahe kommen. Nahe heißt: mindestens 85 % so nah wie der beste. Reichen diese nicht, füllen die nächstbesten auf.
5. **Tage:** Für diese Wege sucht Wegelust Übernachtungen und teilt die Tage ein. Fahrradfreundliche dürfen dabei etwas weiter vom Weg entfernt sein. Wege ohne passende Übernachtungen scheiden aus. Wege mit zu bergigen Tagen auch, solange es andere gibt.
6. **Auswahl:** „Direkt“ ist der kürzeste Weg. Dazu kommen bis zu 3 Vorschläge aus den zufälligen Wegen, deren Tage den Höchstwerten nahe kommen, mindestens drei Viertel so nah wie der beste. Wege, die zu mehr als 80 % gleich sind, erscheinen nur einmal. Vorschlag 1 liegt den Höchstwerten am nächsten. Länge und Höhenmeter zählen gleich viel, ähnliche Tage sind ein kleiner Vorteil.

Geplant wird mit bis zu 10 % über den Höchstwerten. Erst danach entsteht die endgültige Route über die Übernachtungen, deshalb kann sie etwas stärker abweichen: bei der Länge höchstens 15 %, bei den Höhenmetern ohne feste Grenze. Abweichungen sind markiert.

Dieselben Angaben noch einmal zu berechnen bringt deshalb andere Vorschläge. Auch „Direkt“ kann sich leicht ändern. Gibt es nur wenige gute Wege, etwa bei knappen Höchstwerten oder in engen Tälern, ähneln sich die Vorschläge trotzdem.

## Rechenzeit für Mehrtagestouren

Auch hier vergleicht ein langsamer Rechner weniger Wege.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `WEGELUST_TRIPS_TIME_BUDGET` | `60s` | Zeit für die Berechnung, drei Viertel davon für den Vergleich der Wege |
| `WEGELUST_TRIPS_POI_BUDGET` | `40s` | Längste Wartezeit auf Übernachtungen und auf Verpflegung |
