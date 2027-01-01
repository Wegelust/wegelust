#!/usr/bin/env bash
# Starts a version on the server, called by .github/workflows/deploy.yml.
# Usage: deploy.sh IMAGES VERSION   e.g. deploy.sh ghcr.io/wegelust/wegelust 0123abc
set -euo pipefail

images="$1"
version="$2"
cd "$(dirname "$0")"

# The logs would otherwise be kept for longer than 14 days.
if ! cmp -s journald.conf /etc/systemd/journald.conf.d/wegelust.conf; then
  echo "The journal is not set up yet, or journald.conf has changed. Run this once as admin on the server:" >&2
  echo "  sudo install -D -m 644 $PWD/journald.conf /etc/systemd/journald.conf.d/wegelust.conf && sudo systemctl restart systemd-journald" >&2
  exit 1
fi

# Docker would create it as root, but the database of Photon is uploaded by another user, see build-search-data.sh
if [ ! -d photon ]; then install -d -m 2775 -g docker photon; fi

mkdir -p offline

# before the images change, so that it belongs to the version that is still running
if [ ! -f compose.override.yaml ]; then
  echo "This is the first deployment, there is nothing to save"
elif [ -n "$(docker compose ps --quiet --status running postgres)" ]; then
  mkdir -p backups
  # of an attempt that has failed
  rm -f backups/*.part
  chmod 700 backups
  backup="backups/$(date -u +%Y%m%dT%H%M%SZ).dump"
  # Places can be imported again, but the regions belong to the settings.
  (umask 077 && docker compose exec -T postgres pg_dump -U wegelust -Fc --exclude-table-data=place --exclude-table-data=trail wegelust > "$backup.part")
  mv "$backup.part" "$backup"
  echo "Saved the database: $backup"
else
  echo "WARNING: the database is not running, so it has not been saved" >&2
fi

cat > compose.next.yaml <<YAML
# Written by deploy.sh
services:
  app:
    image: $images/app:$version
  brouter:
    image: $images/brouter:$version
YAML
docker compose -f compose.yaml -f compose.next.yaml pull --quiet
mv compose.next.yaml compose.override.yaml

# all but Photon, everything else works without the search
docker compose up --detach --wait --wait-timeout 300 postgres brouter app caddy
# Caddy keeps running, otherwise nothing could be reached for a moment. Only a file that was replaced instead of changed is not
# visible in the running container.
recreate=false
for file in Caddyfile site-password; do
  docker compose exec -T caddy cat "/etc/caddy/$file" | cmp -s - "$file" || recreate=true
done
if $recreate; then
  docker compose up --detach --wait --force-recreate --no-deps caddy
else
  docker compose exec -T caddy caddy reload --config /etc/caddy/Caddyfile
fi
if ! ./save-offline-pages.sh; then
  echo "WARNING: the pages for the next deployment could not be saved, the previous ones are kept" >&2
fi
if ! docker compose up --detach --wait --wait-timeout 120 photon; then
  echo "WARNING: Photon does not start, so places cannot be searched. See docker compose logs photon" >&2
fi

# Only after a successful start: after several failed ones the oldest may be the only one from before a migration.
if [ -d backups ]; then
  find backups -name '*.dump' | sort -r | tail -n +4 | while read -r old; do rm "$old"; done
fi
# Only images of Wegelust, the three newest are kept to be able to return quickly.
for name in app brouter; do
  docker image ls "$images/$name" --format '{{.Repository}}:{{.Tag}}' | tail -n +4 | while read -r old; do
    docker image rm "$old" > /dev/null || true
  done
done
echo "Running: $version"
