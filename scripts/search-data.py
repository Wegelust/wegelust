#!/usr/bin/env python3
"""The parts of build-search-data.sh that need to know where the regions of Wegelust are.

  search-data.py prepare REGIONS INDEX RESULT   checks the regions, writes them for Wegelust and tells which data is needed
  search-data.py filter REGIONS SEARCHES        keeps the places within the regions, and writes searches to test them
  search-data.py check PORT SEARCHES            whether Photon answers these searches
"""
import json
import math
import re
import sys
import urllib.parse
import urllib.request

# What there is at https://download1.graphhopper.com/public/europe. Most have the same name as at Geofabrik.
DATA = set("""albania andorra austria baltics belarus belgium bosnia-herzegovina british-islands bulgaria croatia cyprus
    czech-republic denmark finland france-monacco georgia germany greece hungary iceland-faroe ireland italy kosovo luxemburg
    macedonia malta moldova montenegro netherlands norway poland portugal romania serbia slovakia slovenia spain sweden
    switzerland-liechtenstein turkey ukraine""".split())
OTHER_NAMES = {
    "dach": ["germany", "austria", "switzerland-liechtenstein"],
    "alps": ["germany", "austria", "switzerland-liechtenstein", "france-monacco", "italy", "slovenia"],
    "switzerland": ["switzerland-liechtenstein"], "liechtenstein": ["switzerland-liechtenstein"],
    "france": ["france-monacco"], "monaco": ["france-monacco"], "luxembourg": ["luxemburg"],
    "estonia": ["baltics"], "latvia": ["baltics"], "lithuania": ["baltics"],
    "iceland": ["iceland-faroe"], "faroe-islands": ["iceland-faroe"], "azores": ["portugal"],
    "united-kingdom": ["british-islands"], "great-britain": ["british-islands"], "isle-of-man": ["british-islands"],
    "guernsey-jersey": ["british-islands"], "ireland-and-northern-ireland": ["ireland", "british-islands"],
    "britain-and-ireland": ["ireland", "british-islands"],
}

# In degrees. Only in cells that contain a border each place has to be compared with that.
CELL = 0.01
CENTROID = re.compile(rb'"centroid":\[(-?[\d.eE-]+),(-?[\d.eE-]+)\]')
TOWN = re.compile(rb'"osm_value":"(?:city|town|village)"')
# How far away from the place a hit may be, in degrees.
NEAR = 0.05


def fail(message):
    sys.exit(message)


def load(path):
    with open(path, encoding="utf-8") as file:
        return json.load(file)


def prepare(regions_path, index_path, result_path):
    regions = load(regions_path) or []
    importing = [region["name"] for region in regions if not region["outline"] and region["state"] in ("WAITING", "RUNNING")]
    if importing:
        fail("Still being imported by Wegelust, try again afterwards: " + ", ".join(importing))
    for region in regions:
        if not region["outline"]:
            print("Left out, because its import has failed: " + region["name"], file=sys.stderr)
    regions = [region for region in regions if region["outline"]]
    if not regions:
        fail("Wegelust has no regions yet")
    extracts = {feature["properties"]["id"]: feature["properties"] for feature in load(index_path)["features"]}
    needed = []
    for region in regions:
        for name in data_of(region, extracts):
            if name not in needed:
                needed.append(name)
    with open(result_path, "w", encoding="utf-8") as file:
        json.dump([{key: region[key] for key in ("id", "name", "outline")} for region in regions], file, ensure_ascii=False)
    print("\n".join(needed))


def data_of(region, extracts):
    """That of the country it is part of."""
    current = region["id"]
    while current:
        if current in OTHER_NAMES:
            return OTHER_NAMES[current]
        if current in DATA:
            return [current]
        current = extracts.get(current, {}).get("parent")
    fail("It is not known which data contains {}. Add that to OTHER_NAMES in scripts/search-data.py".format(region["name"]))


def cell_of(degrees):
    return math.floor(degrees / CELL)


class Area:
    """The outline of a region, in the format of Osmosis. A ring inside of another one is a hole."""

    def __init__(self, region):
        self.name = region["name"]
        self.edges = {}  # by row
        self.borders = set()
        self.inside = {}
        for ring in self.rings(region["outline"]):
            for a, b in zip(ring, ring[1:] + ring[:1]):
                columns = range(cell_of(min(a[0], b[0])), cell_of(max(a[0], b[0])) + 1)
                for row in range(cell_of(min(a[1], b[1])), cell_of(max(a[1], b[1])) + 1):
                    self.edges.setdefault(row, []).append((a, b))
                    self.borders.update((column, row) for column in columns)

    @staticmethod
    def rings(outline):
        rings, ring = [], None
        for line in outline.splitlines()[1:]:
            parts = line.split()
            if parts == ["END"]:
                if ring:
                    rings.append(ring)
                ring = None
            elif parts and ring is None:
                ring = []
            elif parts:
                ring.append((float(parts[0]), float(parts[1])))
        return rings

    def contains(self, lon, lat):
        cell = (cell_of(lon), cell_of(lat))
        if cell in self.borders:
            return self.is_inside(lon, lat)
        inside = self.inside.get(cell)
        if inside is None:
            inside = self.inside[cell] = self.is_inside(lon, lat)
        return inside

    def is_inside(self, lon, lat):
        inside = False
        for (ax, ay), (bx, by) in self.edges.get(cell_of(lat), ()):
            if (ay > lat) != (by > lat) and lon < (bx - ax) * (lat - ay) / (by - ay) + ax:
                inside = not inside
        return inside


def filter_places(regions_path, searches_path):
    areas = [Area(region) for region in load(regions_path)]
    towns = {}
    houses = {}
    started = False
    write = sys.stdout.buffer.write
    for line in sys.stdin.buffer:
        position = CENTROID.search(line)
        if not position:
            # each country has its own header
            if b'"type":"NominatimDumpFile"' in line:
                if started:
                    continue
                started = True
            write(line)
            continue
        lon, lat = float(position[1]), float(position[2])
        area = next((area for area in areas if area.contains(lon, lat)), None)
        if not area:
            continue
        write(line)
        if TOWN.search(line):
            # a region may be part of another one
            around = [area for area in areas if area.contains(lon, lat)]
            for place in json.loads(line)["content"]:
                name = place.get("name", {}).get("name")
                importance = place.get("importance", 0)
                if name and place.get("osm_key") == "place":
                    for area in around:
                        if importance > towns.get(area.name, (-1,))[0]:
                            towns[area.name] = (importance, name, lon, lat)
        elif area.name not in houses and b'"housenumber"' in line:
            for place in json.loads(line)["content"]:
                address = place.get("address", {})
                if place.get("housenumber") and address.get("street") and address.get("city"):
                    houses[area.name] = ("{} {} {}".format(address["street"], place["housenumber"], address["city"]), lon, lat)
    searches = []
    for area in areas:
        if area.name not in towns:
            fail("No towns have been found in " + area.name)
        searches.append([area.name, *towns[area.name][1:]])
        if area.name in houses:
            searches.append([area.name, *houses[area.name]])
    with open(searches_path, "w", encoding="utf-8") as file:
        json.dump(searches, file, ensure_ascii=False)


def check(port, searches_path):
    """Each region has to answer, otherwise something is missing."""
    for region, text, lon, lat in load(searches_path):
        query = urllib.parse.urlencode({"q": text, "lon": lon, "lat": lat, "lang": "de", "limit": 10})
        with urllib.request.urlopen("http://127.0.0.1:{}/api?{}".format(port, query), timeout=20) as answer:
            hits = [feature["geometry"]["coordinates"] for feature in json.load(answer)["features"]]
        if not any(abs(hit[0] - lon) < NEAR and abs(hit[1] - lat) < NEAR for hit in hits):
            fail("Not found: {} ({})".format(text, region))
        print("Found: {} ({})".format(text, region))


COMMANDS = {"prepare": (prepare, 3), "filter": (filter_places, 2), "check": (check, 2)}

if __name__ == "__main__":
    command, count = COMMANDS.get(sys.argv[1] if len(sys.argv) > 1 else "", (None, 0))
    if not command or len(sys.argv) != count + 2:
        fail(__doc__)
    command(*sys.argv[2:])
