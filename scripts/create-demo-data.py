#!/usr/bin/env python3
"""Creates the tours and rides of the demo account in src/main/resources/demo.

A running Wegelust calculates the routes and finds the places next to them, so its region has to be imported before.
The rides are made up: their times, pauses and inaccuracies are generated from the routes. The result is always the same
as long as the routes are.

    scripts/create-demo-data.py --url http://localhost:8080 --user NAME --password PASSWORD
"""
import argparse
import datetime
import http.cookiejar
import json
import math
import pathlib
import random
import urllib.parse
import urllib.request
from xml.sax.saxutils import escape

OUTPUT = pathlib.Path(__file__).parent.parent / "src/main/resources/demo"
KARLSRUHE = (8.4037, 49.0069)

# file: name, profile, waypoints, kinds of places to remember
TOURS = {
    "turmberg": ("Karlsruhe: Turmberg", "ROAD_QUIET", [KARLSRUHE, (8.4846, 48.9977), (8.5290, 48.9720), (8.4080, 48.9420), KARLSRUHE], ["BAKERY"]),
    "rheinauen": ("Karlsruhe: Rheinauen", "GRAVEL_FAST", [KARLSRUHE, (8.3324, 49.0342), (8.2990, 48.9630), (8.2370, 48.9000), (8.3960, 48.9473), KARLSRUHE], ["DRINKING_WATER"]),
    "hardtwald": ("Karlsruhe: Hardtwald und Bruchsal", "GRAVEL_FAST", [KARLSRUHE, (8.4430, 49.0900), (8.4808, 49.1589), (8.5828, 49.1233), KARLSRUHE], ["BAKERY"]),
    "albtal": ("Karlsruhe: Albtal und Dobel", "ROAD_QUIET", [KARLSRUHE, (8.4060, 48.9430), (8.4438, 48.8006), (8.4950, 48.7990), (8.5880, 48.8440), KARLSRUHE], ["BAKERY", "DRINKING_WATER"]),
    "suedpfalz": ("Karlsruhe: Südpfalz", "ROAD_QUIET", [KARLSRUHE, (8.1990, 49.0830), (8.0020, 49.1037), (8.1173, 49.1987), KARLSRUHE], ["BAKERY", "SUPERMARKET"]),
    "kraichgau": ("Karlsruhe: Kraichgau", "ROAD_QUIET", [KARLSRUHE, (8.5849, 49.1236), (8.7754, 49.1381), (8.8178, 49.1080), (8.7040, 49.0378), KARLSRUHE], ["SUPERMARKET", "BAKERY"]),
    "kaltenbronn": ("Karlsruhe: Kaltenbronn", "ROAD_QUIET", [KARLSRUHE, (8.3230, 48.8030), (8.3502, 48.7553), (8.4325, 48.7076), (8.5480, 48.7452), (8.4439, 48.8006), KARLSRUHE], ["BAKERY", "DRINKING_WATER"]),
    "emmental": ("Schweiz: Emmental", "ROAD_QUIET", [(7.6270, 47.0580), (7.7350, 47.0650), (7.7460, 47.0300), (7.7764, 46.9399), (7.7250, 46.9200), (7.6264, 46.9257), (7.6270, 47.0580)], []),
    "klausenpass": ("Schweiz: Klausenpass", "ROAD_FAST", [(8.6440, 46.8800), (8.8550, 46.8680), (8.9994, 46.9223), (9.0680, 47.0400)], ["DRINKING_WATER"]),
    "furka": ("Schweiz: Furka, Grimsel, Susten", "ROAD_FAST", [(8.5890, 46.6360), (8.4150, 46.5727), (8.3380, 46.5610), (8.2293, 46.7057), (8.4470, 46.7290), (8.5890, 46.6680), (8.5890, 46.6360)], ["BAKERY"]),
    "grossglockner": ("Österreich: Großglockner", "ROAD_FAST", [(12.8270, 47.1760), (12.8422, 47.0847), (12.8420, 47.0400)], []),
    "hochtannberg": ("Österreich: Bregenzerwald und Hochtannberg", "ROAD_FAST", [(9.7470, 47.5030), (9.9155, 47.4344), (10.1274, 47.2683), (10.1420, 47.2080)], ["BAKERY"]),
    "silvretta": ("Österreich: Silvretta", "ROAD_FAST", [(9.8920, 47.0790), (10.0530, 46.9330), (10.0887, 46.9188), (10.5660, 47.1390)], []),
}

# tour, start, name. Most of them are around Karlsruhe and along the same ways.
RIDES = [
    ("turmberg", "2025-01-18 11:10", "Kalte Runde über den Turmberg"),
    ("hardtwald", "2025-02-16 10:40", "Hardtwald im Februar"),
    ("rheinauen", "2025-03-08 12:05", "Rheinauen"),
    ("turmberg", "2025-03-29 15:20", "Turmberg nach dem Regen"),
    ("albtal", "2025-04-12 09:50", "Albtal und Dobel"),
    ("kraichgau", "2025-05-01 09:15", "Kraichgau am 1. Mai"),
    ("suedpfalz", "2025-05-24 08:50", "Weinstraße"),
    ("turmberg", "2025-06-17 18:05", "Feierabend auf dem Turmberg"),
    ("klausenpass", "2025-07-19 08:20", "Klausenpass"),
    ("furka", "2025-07-21 07:30", "Drei Pässe an einem Tag"),
    ("kaltenbronn", "2025-08-16 08:10", "Kaltenbronn"),
    ("rheinauen", "2025-09-07 10:30", "Rheinauen mit Badepause"),
    ("hardtwald", "2025-10-03 11:00", "Hardtwald und Bruchsal"),
    ("albtal", "2025-10-19 10:20", "Goldener Oktober im Albtal"),
    ("turmberg", "2026-01-25 12:00", "Turmberg"),
    ("hardtwald", "2026-02-22 10:15", "Hardtwald"),
    ("kraichgau", "2026-03-22 10:00", "Kraichgau"),
    ("rheinauen", "2026-04-11 13:10", "Rheinauen im Frühling"),
    ("turmberg", "2026-04-28 17:50", "Turmberg am Abend"),
    ("suedpfalz", "2026-05-16 09:00", "Südpfalz"),
    ("albtal", "2026-06-06 08:40", "Albtal und Dobel"),
    ("silvretta", "2026-07-11 07:50", "Silvretta"),
    ("kraichgau", "2026-08-08 08:30", "Kraichgau im August"),
    ("hardtwald", "2026-10-10 11:20", "Hardtwald im Herbst"),
    ("rheinauen", "2026-11-14 11:45", "Rheinauen im Nebel"),
]


class Wegelust:
    def __init__(self, url, user, password):
        self.url = url.rstrip("/")
        self.cookies = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.cookies))
        self.opener.open(self.url + "/anmelden").read()
        form = urllib.parse.urlencode({"username": user, "password": password}).encode()
        page = self.opener.open(urllib.request.Request(self.url + "/anmelden", form, {"X-XSRF-TOKEN": self.token()}))
        if "/anmelden" in page.url:
            raise SystemExit("Could not sign in. Use an account without a passkey.")

    def token(self):
        return next((cookie.value for cookie in self.cookies if cookie.name == "XSRF-TOKEN"), "")

    def post(self, path, body):
        self.opener.open(self.url + "/konto").read()
        request = urllib.request.Request(self.url + path, json.dumps(body).encode(),
                                         {"Content-Type": "application/json", "X-XSRF-TOKEN": self.token()})
        return json.load(self.opener.open(request))


def distance(a, b):
    x = math.radians(b[0] - a[0]) * math.cos(math.radians((a[1] + b[1]) / 2))
    return 6371000 * math.hypot(x, math.radians(b[1] - a[1]))


def rounded(coordinates):
    return [[round(point[0], 5), round(point[1], 5), *(round(height, 1) for height in point[2:])] for point in coordinates]


def route_of(answer):
    return {"coordinates": rounded(answer["coordinates"]), "distanceMeters": round(answer["distanceMeters"], 1),
            "ascentMeters": round(answer["ascentMeters"], 1),
            "waypointDistances": [round(value, 1) for value in answer["waypointDistances"]],
            "legAscents": [round(value, 1) for value in answer["legAscents"]],
            "surfaces": [{"surface": section["surface"], "fromMeters": round(section["fromMeters"], 1),
                          "toMeters": round(section["toMeters"], 1)} for section in answer["surfaces"]]}


def remembered(place):
    return {key: place.get(key) for key in ("id", "type", "name", "openingHours", "website", "lon", "lat")}


def places_along(wegelust, coordinates, kinds):
    """One of each kind close to the route, with a name if possible. They are spread over the route."""
    length = sum(distance(a, b) for a, b in zip(coordinates, coordinates[1:]))
    result = []
    for index, kind in enumerate(kinds, start=1):
        answer = wegelust.post("/api/pois", {"coordinates": coordinates, "types": [kind], "maxDistanceMeters": 200, "maxGapMeters": 500000})
        found = [place for place in answer["pois"] if place.get("name")] or answer["pois"]
        if found:
            target = length * index / (len(kinds) + 1)
            result.append(remembered(min(found, key=lambda place: abs(place["distanceFromStart"] - target))))
    return result


def waypoint(position, label=None):
    return {"lon": position[0], "lat": position[1], "label": label}


def create_tour(wegelust, name, profile, positions, kinds):
    mode = "ROUND_TRIP" if positions[0] == positions[-1] else "A_TO_B"
    # a round trip ends at its first waypoint
    waypoints = [waypoint(position) for position in (positions[:-1] if mode == "ROUND_TRIP" else positions)]
    answer = wegelust.post("/api/routes", {"waypoints": waypoints, "mode": mode, "profile": profile})
    return {"name": name, "mode": mode, "profile": profile, "waypoints": waypoints,
            "pois": places_along(wegelust, answer["coordinates"], kinds), "waypointPois": [], "limits": None, "speed": None,
            "route": route_of(answer)}


def create_trip(wegelust):
    limits = {"distanceMeters": 95000, "ascentMeters": 1000}
    answer = wegelust.post("/api/trips", {
        "start": waypoint(KARLSRUHE), "destination": waypoint((9.1750, 47.6600)), "profile": "ROAD_QUIET", "days": 4, "restDays": 0,
        "limits": limits, "lodging": {"types": ["HOTEL"], "maxDistanceMeters": 1000}, "supply": None})
    if not answer["variants"]:
        raise SystemExit(f"No trip: {answer['problem']}")
    # the first one is the shortest
    variant = answer["variants"][0]
    route = wegelust.post("/api/routes", {"waypoints": variant["waypoints"], "mode": "MULTI_DAY", "profile": "ROAD_QUIET"})
    return {"name": "Karlsruhe–Konstanz in vier Tagen", "mode": "MULTI_DAY", "profile": "ROAD_QUIET", "waypoints": variant["waypoints"],
            "pois": [], "waypointPois": [remembered(place) for place in variant["places"]], "limits": limits, "speed": None,
            "route": route_of(route)}


def speed(gradient, bike, fitness):
    """In meters per second, at most 750 to 900 meters of ascent per hour."""
    flat = (26 if bike == "road" else 20) / 3.6 * fitness
    if gradient > 0:
        return max(1.9, min(flat * (1 - gradient * 6), 850 / 3600 * fitness / max(gradient, 0.001)))
    return min(flat * (1 - gradient * 8), (52 if bike == "road" else 34) / 3.6)


def create_ride(route, start, name, bike):
    """Follows the route with a point about every 60 meters."""
    dice = random.Random(f"{name} {start}")
    line = route["coordinates"]
    total = route["distanceMeters"]
    # Europe/Berlin
    time = datetime.datetime.strptime(start, "%Y-%m-%d %H:%M")
    summer = 3 < time.month < 10 or time.month == 3 and time.day >= 29 or time.month == 10 and time.day < 25
    time -= datetime.timedelta(hours=2 if summer else 1)
    count = 0 if total < 45000 else 1 if total < 90000 else 2
    pauses = sorted(total * (index + dice.uniform(0.35, 0.65)) / count for index in range(count))
    stops = sorted(dice.uniform(0.05, 0.95) * total for _ in range(round(total / 15000)))
    fitness = dice.uniform(0.92, 1.08)

    points = []
    drift = [0.0, 0.0]
    done = since = climbed = 0.0
    for index, position in enumerate(line):
        if index > 0:
            step = distance(line[index - 1], position)
            done += step
            since += step
            climbed += position[2] - line[index - 1][2]
            if since < 60 and index < len(line) - 1:
                continue
            time += datetime.timedelta(seconds=since / speed(climbed / max(since, 1), bike, fitness * dice.uniform(0.94, 1.06)))
        # inaccuracies of the receiver change slowly
        drift = [0.85 * value + dice.gauss(0, 1.6) for value in drift]
        lon = position[0] + drift[0] / (111320 * math.cos(math.radians(position[1])))
        lat = position[1] + drift[1] / 110540
        points.append((lon, lat, position[2], time))
        since = climbed = 0.0
        while pauses and done >= pauses[0]:
            pauses.pop(0)
            time += datetime.timedelta(minutes=dice.uniform(12, 45))
            points.append((lon, lat, position[2], time))
        while stops and done >= stops[0]:
            stops.pop(0)
            time += datetime.timedelta(seconds=dice.uniform(20, 110))
            points.append((lon, lat, position[2], time))

    track = "\n".join(f'<trkpt lat="{lat:.5f}" lon="{lon:.5f}"><ele>{height:.1f}</ele><time>{at:%Y-%m-%dT%H:%M:%SZ}</time></trkpt>'
                      for lon, lat, height, at in points)
    return ('<?xml version="1.0" encoding="UTF-8"?>\n<gpx version="1.1" creator="Wegelust" xmlns="http://www.topografix.com/GPX/1/1">\n'
            f"<trk><name>{escape(name)}</name><trkseg>\n{track}\n</trkseg></trk>\n</gpx>\n")


def write(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--url", default="http://localhost:8080")
    parser.add_argument("--user", required=True)
    parser.add_argument("--password", required=True)
    arguments = parser.parse_args()
    wegelust = Wegelust(arguments.url, arguments.user, arguments.password)

    tours = {file: create_tour(wegelust, *tour) for file, tour in TOURS.items()}
    tours["konstanz"] = create_trip(wegelust)
    for index, (file, tour) in enumerate(tours.items(), start=1):
        write(OUTPUT / f"tours/{index:02}-{file}.json", json.dumps(tour, ensure_ascii=False, separators=(",", ":")) + "\n")
        print(f"{tour['name']}: {tour['route']['distanceMeters'] / 1000:.0f} km, {tour['route']['ascentMeters']:.0f} hm, "
              f"{', '.join(place['name'] or place['type'] for place in tour['pois'] + tour['waypointPois'])}")
    for file, start, name in RIDES:
        bike = "gravel" if tours[file]["profile"].startswith("GRAVEL") else "road"
        write(OUTPUT / f"rides/{bike}/{start[:10]}-{file}.gpx", create_ride(tours[file]["route"], start, name, bike))


if __name__ == "__main__":
    main()
