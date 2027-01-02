# Fremde Dienste und Daten

Wegelust nutzt Dienste und Daten von anderen. Für sie gelten eigene Lizenzen und Nutzungsbedingungen.

| Dienst | Wofür | Zugriff |
|---|---|---|
| [OpenStreetMap](https://www.openstreetmap.org/copyright) | Daten für Karte, Routen und Orte (ODbL) | über die folgenden Dienste |
| [OpenFreeMap](https://openfreemap.org) | Standardkarte, Ebene „MTB-Trails“ | Browser |
| [Waymarked Trails](https://cycling.waymarkedtrails.org) | Ebene „Radrouten“ | Browser, wenn eingeblendet |
| [Mapterhorn](https://mapterhorn.com/attribution) | Höhendaten für „Relief“, „Höhenlinien“ und „3D-Gelände“ | Browser, wenn eingeblendet |
| [Esri World Imagery](https://www.arcgis.com/home/item.html?id=10df2279f9684e4a9f6a7f08febac2a9) | Satellitenbilder | Browser, wenn eingeschaltet und ausgewählt |
| [Geofabrik](https://download.geofabrik.de) | Auszüge von OpenStreetMap für Verpflegung, Übernachtung und Trails | Server, nur beim Import |
| [Open-Meteo](https://open-meteo.com) | Wettervorhersage entlang der Route ([CC BY 4.0](https://open-meteo.com/en/licence)), nur für nicht kommerzielle Nutzung | Server, nur grobe Orte, abschaltbar |
| [Photon](https://github.com/komoot/photon) | Suche nach Adressen und Orten | läuft lokal, nur die Daten werden geladen (von [GraphHopper](https://download1.graphhopper.com/public/)) |
| [BRouter](https://brouter.de) | Routenberechnung | läuft lokal, nur die Routingdaten werden geladen |

Dienste, auf die der Browser zugreift, sehen die IP-Adresse und den Kartenausschnitt. Orte und Routen berechnet und sucht Wegelust selbst, dafür verlässt keine Position und kein Suchtext den Rechner.

Die einzige Ausnahme ist das Wetter: Der Server fragt es für Felder von etwa 11 × 7 km entlang der Route ab. Wer plant und wann die Abfahrt ist, erfährt Open-Meteo nicht. Abschalten lässt es sich für alle mit `WEGELUST_WEATHER_ENABLED=false` und von jedem selbst in den Einstellungen.
