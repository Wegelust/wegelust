#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.12"
# ///
"""Answers the open questions of docs/RIDE-SYNC.md with a real key for Garmin's Personal API.

It only reads. The output contains neither the key nor names, places or ids, so it can be shared. Create the key at
https://connect.garmin.com/app/settings/personalApiToken. The script asks for it, or takes it from the environment
variable GARMIN_PERSONAL_API_KEY.

Garmin requires TLS 1.3, which the Python of macOS does not support. That is why uv runs the script with another one.

    scripts/check-garmin-api.py
    scripts/check-garmin-api.py --save data/garmin   keeps the downloaded files, they do contain places

The requests are those of Garmin's own client: https://github.com/garmin/connect-personal-api-python
"""
import argparse
import base64
import datetime
import getpass
import io
import json
import os
import pathlib
import ssl
import struct
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile

BASE_URL = "https://personal.connectapi.garmin.com"
TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"
SEARCH_PATH = "/activitylist-service/activities/search/activities"
DOWNLOAD_PATH = "/download-service/files/activity/"

# without the second one the answer is 406
ZIP_TYPES = "application/zip, application/x-zip-compressed, application/octet-stream"

PAGE_SIZE = 100
MAX_PAGES = 100
PAUSE_SECONDS = 1
FIT_EPOCH = datetime.datetime(1989, 12, 31, tzinfo=datetime.timezone.utc)


class SameHostRedirect(urllib.request.HTTPRedirectHandler):
    """Otherwise the token would be sent to wherever a redirect leads."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected and urllib.parse.urlsplit(newurl).netloc != urllib.parse.urlsplit(req.full_url).netloc:
            redirected.remove_header("Authorization")
        return redirected


OPENER = urllib.request.build_opener(SameHostRedirect)


def send(path, authorization, params=None, method="GET", accept="application/json"):
    """Returns the content and how many seconds it took."""
    url = BASE_URL + path + ("?" + urllib.parse.urlencode(params) if params else "")
    request = urllib.request.Request(url, method=method, headers={
        "Accept": accept, "Authorization": authorization, "User-Agent": "garmin-api-check"})
    start = time.monotonic()
    with OPENER.open(request, timeout=60) as response:
        return response.read(), time.monotonic() - start


def obtain_token(key):
    content, _ = send(TOKEN_PATH, "ApiKey " + key, method="POST", accept="*/*")
    return content.decode().strip()


def token_expiry(token):
    payload = token.split(".")[1]
    claims = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
    return datetime.datetime.fromtimestamp(claims["exp"], datetime.timezone.utc)


def search(authorization, **params):
    content, seconds = send(SEARCH_PATH, authorization, params)
    activities = json.loads(content) if content else []
    if not isinstance(activities, list):
        raise ValueError("Die Liste hat ein unerwartetes Format: " + type(activities).__name__)
    return activities, seconds


def all_rides(authorization):
    """Returns the rides, how many requests that took and whether these are all."""
    rides = {}
    offset = 0
    for page in range(1, MAX_PAGES + 1):
        activities, _ = search(authorization, start=offset, limit=PAGE_SIZE, activityType="cycling")
        known = len(rides)
        rides.update((activity["activityId"], activity) for activity in activities)
        if len(rides) == known:
            return list(rides.values()), page, True
        # the server may return fewer than requested
        offset += len(activities)
        time.sleep(PAUSE_SECONDS)
    return list(rides.values()), MAX_PAGES, False


def read_fit(content):
    """Yields the number and the integer fields of every message, which is all that is needed here."""
    header_size = content[0]
    if content[8:12] != b".FIT":
        raise ValueError("keine FIT-Datei")
    position = header_size
    end = header_size + struct.unpack_from("<I", content, 4)[0]
    integers = {1: "b", 2: "B", 3: "h", 4: "H", 5: "i", 6: "I"}
    definitions = {}
    while position < end:
        header = content[position]
        position += 1
        if not header & 0x80 and header & 0x40:
            order = ">" if content[position + 1] else "<"
            number = struct.unpack_from(order + "H", content, position + 2)[0]
            count = content[position + 4]
            position += 5
            fields = [tuple(content[position + 3 * i:position + 3 * i + 3]) for i in range(count)]
            position += 3 * count
            developer_size = 0
            if header & 0x20:
                count = content[position]
                position += 1
                developer_size = sum(content[position + 3 * i + 1] for i in range(count))
                position += 3 * count
            definitions[header & 0x0F] = (order, number, fields, developer_size)
            continue
        # a compressed header has the time in it, but no more than two bits for the type
        order, number, fields, developer_size = definitions[header >> 5 & 0x03 if header & 0x80 else header & 0x0F]
        values = {}
        for field, size, base_type in fields:
            code = integers.get(base_type & 0x1F) or ("B" if base_type == 0 else None)
            if code and struct.calcsize(code) == size:
                values[field] = struct.unpack_from(order + code, content, position)[0]
            position += size
        position += developer_size
        yield number, values


def describe_fit(content):
    points = with_position = with_altitude = 0
    times = []
    device = "unbekannt"
    for number, values in read_fit(content):
        if number == 0:
            device = "Hersteller {}, Produkt {}".format(values.get(1), values.get(2))
        elif number == 20:
            points += 1
            with_position += values.get(0, 0x7FFFFFFF) != 0x7FFFFFFF and values.get(1, 0x7FFFFFFF) != 0x7FFFFFFF
            with_altitude += values.get(78, 0xFFFFFFFF) != 0xFFFFFFFF or values.get(2, 0xFFFF) != 0xFFFF
            if values.get(253, 0xFFFFFFFF) != 0xFFFFFFFF:
                times.append(values[253])
    text = "{} Punkte, {} mit Position, {} mit Höhe, {} mit Zeit, {}".format(
        points, with_position, with_altitude, len(times), device)
    if times:
        text += ", {} bis {} UTC".format(*((FIT_EPOCH + datetime.timedelta(seconds=t)).strftime("%Y-%m-%d %H:%M")
                                           for t in (min(times), max(times))))
    return text


def check_download(authorization, activity_id, label, directory):
    """Returns how many seconds it took."""
    content, seconds = send(DOWNLOAD_PATH + str(activity_id), authorization, accept=ZIP_TYPES)
    print("  {}: {:.0f} KB in {:.1f} s".format(label, len(content) / 1024, seconds))
    with zipfile.ZipFile(io.BytesIO(content)) as archive:
        for entry in archive.infolist():
            suffix = pathlib.PurePosixPath(entry.filename).suffix.lower()
            data = archive.read(entry)
            try:
                details = describe_fit(data) if suffix == ".fit" else "keine FIT-Datei"
            except (ValueError, KeyError, IndexError, struct.error) as e:
                details = "nicht lesbar ({})".format(e)
            print("    {} mit {:.0f} KB: {}".format(suffix or "ohne Endung", len(data) / 1024, details))
    if directory:
        directory.mkdir(parents=True, exist_ok=True)
        (directory / "{}.zip".format(activity_id)).write_bytes(content)
    return seconds


def check(key, directory):
    print("1. Token")
    token = obtain_token(key)
    authorization = "Bearer " + token
    hours = (token_expiry(token) - datetime.datetime.now(datetime.timezone.utc)).total_seconds() / 3600
    print("  gilt noch {:.1f} Stunden".format(hours))

    print("2. Liste ohne Dateien")
    newest, seconds = search(authorization, start=0, limit=5, activityType="cycling")
    print("  {} Radfahrten in {:.1f} s".format(len(newest), seconds))
    if not newest:
        print("  Keine Radfahrten gefunden, der Rest entfällt.")
        return
    print("  Felder: " + ", ".join(sorted(newest[0])))

    print("3. Alte Fahrten")
    start = time.monotonic()
    rides, requests, complete = all_rides(authorization)
    print("  {}{} Radfahrten mit {} Anfragen in {:.0f} s".format(
        "" if complete else "mindestens ", len(rides), requests, time.monotonic() - start))
    dated = sorted((ride for ride in rides if ride.get("startTimeGMT")), key=lambda ride: ride["startTimeGMT"])
    if not dated:
        print("  Das Feld startTimeGMT fehlt, der Rest entfällt.")
        return
    print("  älteste {}, neueste {}".format(dated[0]["startTimeGMT"][:10], dated[-1]["startTimeGMT"][:10]))
    outdoor = [ride for ride in dated if ride.get("startLatitude") is not None]
    print("  mit Startpunkt: {}".format(len(outdoor)))

    print("4. Einschränken nach Datum")
    middle = dated[len(dated) // 2]
    day = (middle.get("startTimeLocal") or middle["startTimeGMT"])[:10]
    filtered, _ = search(authorization, start=0, limit=PAGE_SIZE, activityType="cycling", startDate=day, endDate=day)
    days = {(ride.get("startTimeLocal") or ride["startTimeGMT"])[:10] for ride in filtered}
    print("  " + ("funktioniert, nach dem Tag der Fahrt" if days == {day}
                  else "funktioniert nicht wie erwartet: {} Fahrten an {} Tagen".format(len(filtered), len(days))))

    print("5. Originaldateien")
    outdoor = outdoor or dated
    samples = {outdoor[-1]["activityId"]: "neueste", outdoor[len(outdoor) // 2]["activityId"]: "mittlere",
               outdoor[0]["activityId"]: "älteste"}
    durations = []
    for activity_id, label in samples.items():
        time.sleep(PAUSE_SECONDS)
        durations.append(check_download(authorization, activity_id, label, directory))
    average = sum(durations) / len(durations)
    print("  alle {} Fahrten nacheinander: etwa {:.0f} Minuten, ohne Pausen".format(len(rides), average * len(rides) / 60))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--save", type=pathlib.Path, metavar="DIRECTORY", help="keep the downloaded files there")
    arguments = parser.parse_args()
    if not ssl.HAS_TLSv1_3:
        sys.exit("Dieses Python kann kein TLS 1.3, Garmin verlangt es. Bitte das Skript direkt starten, nicht mit python3.")
    key = (os.environ.get("GARMIN_PERSONAL_API_KEY") or getpass.getpass("API-Key (bleibt unsichtbar): ")).strip()
    if not key:
        sys.exit("Ohne API-Key geht es nicht.")
    try:
        check(key, arguments.save)
    except urllib.error.HTTPError as e:
        # neither the address nor the content, they could contain ids
        retry = e.headers.get("Retry-After")
        sys.exit("Garmin antwortet mit {}{}".format(e.code, ", erneut nach " + retry if retry else ""))
    except urllib.error.URLError as e:
        sys.exit("Garmin ist nicht erreichbar: {}".format(e.reason))
    except (ValueError, zipfile.BadZipFile) as e:
        sys.exit("Unerwartete Antwort: {}".format(e))


if __name__ == "__main__":
    main()
