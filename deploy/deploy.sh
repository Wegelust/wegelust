#!/usr/bin/env bash
# Starts a version on the server, called by .github/workflows/deploy.yml.
# Usage: deploy.sh IMAGES VERSION   e.g. deploy.sh ghcr.io/wegelust/wegelust 0123abc
set -euo pipefail

images="$1"
version="$2"
cd "$(dirname "$0")"

# before the images change, so that it belongs to the version that is still running
if [ -n "$(docker compose ps --quiet --status running postgres 2>/dev/null)" ]; then
  mkdir -p backups
  chmod 700 backups
  backup="backups/$(date -u +%Y%m%dT%H%M%SZ).dump"
  # Places can be imported again, but the regions belong to the settings.
  (umask 077 && docker compose exec -T postgres pg_dump -U wegelust -Fc --exclude-table-data=place wegelust > "$backup.part")
  mv "$backup.part" "$backup"
  echo "Saved the database: $backup"
  # shellcheck disable=SC2012 # the names are from above
  ls -1 backups/*.dump | sort -r | tail -n +4 | while read -r old; do rm "$old"; done
fi

cat > compose.override.yaml <<YAML
# Written by deploy.sh
services:
  app:
    image: $images/app:$version
  brouter:
    image: $images/brouter:$version
YAML

docker compose pull --quiet
docker compose up --detach --wait --wait-timeout 300
# A changed file is not noticed, and a new one is not visible in a running container.
docker compose up --detach --wait --force-recreate --no-deps caddy
# Only images of Wegelust, the three newest are kept to be able to return quickly.
for name in app brouter; do
  docker image ls "$images/$name" --format '{{.Repository}}:{{.Tag}}' | tail -n +4 | while read -r old; do
    docker image rm "$old" > /dev/null || true
  done
done
echo "Running: $version"
