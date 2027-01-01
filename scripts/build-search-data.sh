#!/usr/bin/env bash
# Builds the database of Photon, which finds addresses and places by their name, for the regions that have been added to the
# administration of Wegelust. For Germany, Austria, Switzerland and Alsace it takes about an hour and up to 25 GB on the disk,
# 11 GB of them stay. Meant to be run once a month and after a region has been added, not on the server, which would be busy with it.
# Usage: scripts/build-search-data.sh                 for the regions of this computer, builds and checks it in data/photon
#        scripts/build-search-data.sh --upload        for the regions of the server, also brings it there
#        scripts/build-search-data.sh --only-upload   the one that has already been built
# The server is the host "wegelust" of the SSH configuration, another one can follow the option.
# PHOTON_REGIONS can be a file with other regions, in the same format as the answer of the database.
# Needs Java 21 or newer, curl, zstd and python3, docker for the regions of this computer, and rsync for the upload.
set -euo pipefail

photon_version=1.3.0
photon_sha256=a89707c0045e4807b2a1180e132e68e108d998709f48b6c94b98a6e281f571a5
base_url="${PHOTON_DUMPS_URL:-https://download1.graphhopper.com/public/europe}"
geofabrik="${PHOTON_GEOFABRIK_URL:-https://download.geofabrik.de}"
scripts="$(cd "$(dirname "$0")" && pwd)"
target="${PHOTON_DIRECTORY:-$scripts/../data/photon}"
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

for tool in java curl zstd python3 ${server:+rsync ssh}; do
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

# What Wegelust knows, from the server if the data is meant for that.
regions() {
  local sql="select json_agg(json_build_object('id', id, 'name', name, 'state', state, 'outline', outline) order by id) from region"
  if [ -n "${PHOTON_REGIONS:-}" ]; then
    cat "$PHOTON_REGIONS"
  elif [ -n "$server" ]; then
    # shellcheck disable=SC2029 # the directory is that of this computer
    ssh "$server" "cd $remote && docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U wegelust -AtX wegelust" <<< "$sql"
  else
    (cd "$scripts/.." && docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U wegelust -AtX wegelust) <<< "$sql"
  fi
}

# A single stream of what is within the regions.
places() {
  local name
  for name in $needed; do zstd -dcq "$work/$name.zst"; done | python3 "$scripts/search-data.py" filter "$work/regions.json" "$work/searches.json"
}

# Each region has to answer, otherwise something is missing.
check() {
  local directory="$1"
  java -Xmx512m -jar "$directory/photon.jar" serve -data-dir "$directory" -listen-ip 127.0.0.1 -listen-port "$port" > "$target/check.log" 2>&1 &
  photon_pid=$!
  for _ in $(seq 60); do
    if curl -fs -m 2 -o /dev/null "http://127.0.0.1:$port/status"; then break; fi
    if ! kill -0 "$photon_pid" 2> /dev/null; then echo "Photon does not start, see $target/check.log" >&2; exit 1; fi
    sleep 1
  done
  python3 "$scripts/search-data.py" check "$port" "$work/searches.json"
  curl -fsS "http://127.0.0.1:$port/status" | python3 -c 'import json, sys; print(json.load(sys.stdin)["import_date"][:10])' > "$directory/date"
  stop_photon
}

# on this computer, unless the data is somewhere else
photon_runs() {
  [ -z "${PHOTON_DIRECTORY:-}" ] && command -v docker > /dev/null \
    && [ -n "$(cd "$scripts/.." && docker compose ps --quiet --status running photon 2> /dev/null)" ]
}

# Each one takes several GB. Only what this script has built, which begins with a date.
remove_previous() {
  local directory name
  for directory in "$target"/[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]*/; do
    name="$(basename "$directory")"
    if [ -f "$directory/photon.jar" ] && [ "$name" != "$1" ]; then
      echo "Removing the previous one: $name"
      rm -rf "${target:?}/$name" || echo "Could not remove $target/$name" >&2
    fi
  done
}

if $build; then
  mkdir -p "$work"
  jar="$target/photon-$photon_version.jar"
  if [ ! -f "$jar" ]; then
    curl -fL -o "$jar.part" "https://github.com/komoot/photon/releases/download/$photon_version/photon-$photon_version.jar"
    if [ "$(sha256 "$jar.part")" != "$photon_sha256" ]; then echo "Photon is damaged" >&2; exit 1; fi
    mv "$jar.part" "$jar"
  fi
  # first of all, because it fails if Wegelust is still importing one of them
  if ! regions > "$work/all-regions.json"; then
    echo "The database of Wegelust does not answer${server:+ on $server}. It has to be running, for example with: docker compose up -d postgres" >&2
    exit 1
  fi
  curl -fsSL -o "$work/index.json" "$geofabrik/index-v1-nogeom.json"
  needed="$(python3 "$scripts/search-data.py" prepare "$work/all-regions.json" "$work/index.json" "$work/regions.json")"
  # one after the other, to go easy on the server
  for name in $needed; do download "$name"; done

  echo "Importing, that takes most of the time"
  rm -rf "$work/new"
  mkdir "$work/new"
  cp "$jar" "$work/new/photon.jar"
  places | java -Xmx2g -jar "$jar" import -import-file - -data-dir "$work/new" -languages de,en,fr > "$target/import.log" 2>&1
  check "$work/new"
  # Wegelust reads for which regions it is
  cp "$work/regions.json" "$work/new/regions.json"
  chmod 644 "$work/new/regions.json"
  # the same data can be built again for other regions
  version="$(cat "$work/new/date")-$(sha256 "$work/regions.json" | cut -c1-8)"
  rm -rf "${target:?}/$version"
  mv "$work/new" "$target/$version"
  ln -sfn "$version" "$target/current"
  rm -rf "$work"
  echo "Built and checked: $target/$version"
  # Photon keeps the files open, so a running one would still use the previous database.
  if photon_runs; then (cd "$scripts/.." && docker compose restart photon); fi
  remove_previous "$version"
fi

if [ -n "$server" ]; then
  version="$(basename "$(readlink "$target/current")")"
  date="$(cat "$target/current/date")"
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
# whether it answers with data of this date
in_use() {
  in_photon timeout 5 bash -c 'exec 3<>/dev/tcp/127.0.0.1/2322; printf "GET /status HTTP/1.0\r\n\r\n" >&3; cat <&3' 2> /dev/null \\
    | grep '"import_date":"$date' > /dev/null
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
