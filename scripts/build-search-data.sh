#!/usr/bin/env bash
# Builds the database of Photon, which finds addresses and places by their name, for Germany, Austria, Switzerland,
# Liechtenstein and Alsace. Takes about an hour and up to 25 GB on the disk, 11 GB of them stay. Meant to be run once a month,
# not on the server, which would be busy with it.
# Usage: scripts/build-search-data.sh                 builds and checks it in data/photon
#        scripts/build-search-data.sh --upload        also brings it to the server
#        scripts/build-search-data.sh --only-upload   the one that has already been built
# The server is the host "wegelust" of the SSH configuration, another one can follow the option.
# Needs Java 21 or newer, curl, zstd, ripgrep and python3, and rsync for the upload.
set -euo pipefail

photon_version=1.3.0
photon_sha256=a89707c0045e4807b2a1180e132e68e108d998709f48b6c94b98a6e281f571a5
base_url="${PHOTON_DUMPS_URL:-https://download1.graphhopper.com/public/europe}"
target="${PHOTON_DIRECTORY:-$(cd "$(dirname "$0")/.." && pwd)/data/photon}"
port="${PHOTON_CHECK_PORT:-12399}"
remote="${WEGELUST_REMOTE_DIRECTORY:-/opt/wegelust}"

build=true
server=""
case "${1:-}" in
  "") ;;
  --upload) server="${2:-wegelust}" ;;
  --only-upload) server="${2:-wegelust}"; build=false ;;
  *) echo "Unknown option: $1" >&2; exit 1 ;;
esac

for tool in java curl zstd rg python3 ${server:+rsync ssh}; do
  if ! command -v "$tool" > /dev/null; then echo "$tool is missing" >&2; exit 1; fi
done

work="$target/work"
photon_pid=""
stop_photon() {
  if [ -n "$photon_pid" ]; then kill "$photon_pid" 2> /dev/null || true; wait "$photon_pid" 2> /dev/null || true; photon_pid=""; fi
}
trap stop_photon EXIT

checksum() { if command -v md5sum > /dev/null; then md5sum "$1" | cut -d' ' -f1; else md5 -q "$1"; fi; }
sha256() { if command -v sha256sum > /dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }

download() {
  local region="$1" url file wanted
  url="$base_url/$region/photon-dump-$region-1.0-latest.jsonl.zst"
  file="$work/$region.zst"
  wanted="$(curl -fsSL "$url.md5" | cut -d' ' -f1)"
  if [ -f "$file" ] && [ "$(checksum "$file")" = "$wanted" ]; then echo "$region: already there"; return; fi
  echo "$region: downloading"
  # continues a download that was interrupted, unless there is a newer file by now
  if ! curl -fL -C - --retry 3 -o "$file" "$url" || [ "$(checksum "$file")" != "$wanted" ]; then
    rm -f "$file"
    curl -fL --retry 3 -o "$file" "$url"
  fi
  if [ "$(checksum "$file")" != "$wanted" ]; then echo "$region: the download is damaged" >&2; exit 1; fi
}

# A single stream with one header. Of France, whose places tell their département, only Alsace.
places() {
  local alsace='"type":"CountryInfo"|"county(:fr)?":\[?"(Bas-Rhin|Haut-Rhin|Collectivité européenne d.Alsace)"|"name(:fr)?":"(Bas-Rhin|Haut-Rhin|Alsace|Grand Est)"'
  zstd -dcq "$work/germany.zst"
  zstd -dcq "$work/austria.zst" | sed 1d
  zstd -dcq "$work/switzerland-liechtenstein.zst" | sed 1d
  zstd -dcq "$work/france-monacco.zst" | rg -v '"type":"NominatimDumpFile"' | rg "$alsace"
}

ask() {
  curl -fsS -G -m 20 "http://127.0.0.1:$port/api" --data-urlencode "q=$1" -d lang=de -d limit=5
}

# Each region has to answer, otherwise something is missing.
check() {
  local directory="$1" search expected
  java -Xmx512m -jar "$directory/photon.jar" serve -data-dir "$directory" -listen-ip 127.0.0.1 -listen-port "$port" > "$target/check.log" 2>&1 &
  photon_pid=$!
  for _ in $(seq 60); do
    if curl -fs -m 2 -o /dev/null "http://127.0.0.1:$port/status"; then break; fi
    if ! kill -0 "$photon_pid" 2> /dev/null; then echo "Photon does not start, see $target/check.log" >&2; exit 1; fi
    sleep 1
  done
  local answer
  while IFS='|' read -r search expected; do
    answer="$(ask "$search")"
    if [[ "$answer" != *"\"countrycode\":\"$expected\""* ]]; then
      echo "Not found: $search ($expected)" >&2
      exit 1
    fi
  done <<'SEARCHES'
Hauptbahnhof Mannheim|DE
Kaiserstraße 50 Karlsruhe|DE
Großglockner|AT
Bregenz Bahnhof|AT
Zürich Hauptbahnhof|CH
Vaduz|LI
Colmar|FR
Wissembourg|FR
SEARCHES
  curl -fsS "http://127.0.0.1:$port/status" | python3 -c 'import json, sys; print(json.load(sys.stdin)["import_date"][:10])' > "$directory/date"
  stop_photon
}

if $build; then
  mkdir -p "$work"
  jar="$target/photon-$photon_version.jar"
  if [ ! -f "$jar" ]; then
    curl -fL -o "$jar.part" "https://github.com/komoot/photon/releases/download/$photon_version/photon-$photon_version.jar"
    if [ "$(sha256 "$jar.part")" != "$photon_sha256" ]; then echo "Photon is damaged" >&2; exit 1; fi
    mv "$jar.part" "$jar"
  fi
  # one after the other, to go easy on the server
  for region in germany austria switzerland-liechtenstein france-monacco; do download "$region"; done

  echo "Importing, that takes most of the time"
  rm -rf "$work/new"
  mkdir "$work/new"
  cp "$jar" "$work/new/photon.jar"
  places | java -Xmx2g -jar "$jar" import -import-file - -data-dir "$work/new" -languages de,en,fr > "$target/import.log" 2>&1
  check "$work/new"
  version="$(cat "$work/new/date")"
  rm -rf "${target:?}/$version"
  mv "$work/new" "$target/$version"
  ln -sfn "$version" "$target/current"
  rm -rf "$work"
  echo "Built and checked: $target/$version"
  # Photon keeps the files open, so a running one still uses the previous database.
  echo "Restart Photon on this computer to use it: docker compose restart photon"
fi

if [ -n "$server" ]; then
  version="$(cat "$target/current/date")"
  echo "Uploading the data of $version"
  # Only complete under its final name. An upload that was interrupted continues.
  rsync -a --partial --exclude '*.lock' "$target/current/" "$server:$remote/photon/$version.part/"
  # shellcheck disable=SC2087 # the version is that of this computer
  ssh "$server" bash -s <<REMOTE
set -euo pipefail
cd $remote
previous="\$(readlink photon/current || true)"
# Without input, otherwise it would read the rest of this script.
in_photon() { docker compose exec -T photon "\$@" < /dev/null; }
# Photon has written into its directory as root, so only a container can delete that. Its own one may not be running.
remove() { docker compose run --rm --no-deps -T --entrypoint rm photon -rf "/photon/\$1" < /dev/null; }
# whether it answers with this version, and not still with the previous one
in_use() {
  in_photon timeout 5 bash -c 'exec 3<>/dev/tcp/127.0.0.1/2322; printf "GET /status HTTP/1.0\r\n\r\n" >&3; cat <&3' 2> /dev/null \\
    | grep '"import_date":"$version' > /dev/null
}
if [ "\$previous" = "$version" ]; then
  if in_use; then
    remove "$version.part"
    echo "This version is already in use"
    exit 0
  fi
  # an earlier upload has failed or was interrupted, so there is none to return to
  previous=""
fi
if [ -d "photon/$version" ]; then remove "$version"; fi
mv "photon/$version.part" "photon/$version"
ln -sfn "$version" photon/current
# if that fails, the check below finds it out and returns to the previous one
docker compose restart photon || true
for _ in \$(seq 60); do
  if in_use; then
    # the previous one stays to be able to return to it
    for directory in photon/*/; do
      name="\$(basename "\$directory")"
      case "\$name" in current|"$version"|"\$previous") ;; *) remove "\$name" ;; esac
    done
    echo "In use: $version"
    exit 0
  fi
  sleep 1
done
if [ -n "\$previous" ]; then
  ln -sfn "\$previous" photon/current
  docker compose restart photon
  echo "Photon does not start with $version, so it uses \$previous again" >&2
else
  # then it waits for the next upload
  rm -f photon/current
  docker compose restart photon || true
  echo "Photon does not start with $version, so there is no search" >&2
fi
exit 1
REMOTE
fi
