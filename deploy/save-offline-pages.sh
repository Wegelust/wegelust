#!/usr/bin/env bash
# Saves the pages that Caddy shows while the app is not running, with their styles, fonts and images. Called by deploy.sh.
set -euo pipefail

cd "$(dirname "$0")"
# read by Caddy, which has no rights to read files of others
umask 022
next=offline/next
rm -rf "$next"
mkdir -p "$next"

# The app has no port on the host.
fetch() {
  mkdir -p "$(dirname "$next/$2")"
  docker compose exec -T caddy wget -q -O - "http://app:8080$1" < /dev/null > "$next/$2"
  [ -s "$next/$2" ]
}

fetch /offline/startseite landing.html
fetch /offline/hinweis notice.html
fetch /impressum impressum.html
fetch /datenschutz datenschutz.html

files="$(cat "$next"/*.html | grep -oE '(href|src)="/[^"]+\.(css|svg|ico|png|webp|jpg)"' | cut -d'"' -f2 | sort -u)"
# the same pictures in other sizes
files="$files $(cat "$next"/*.html | { grep -oE 'srcset="[^"]+"' || true; } | { grep -oE '/[^" ,]+\.(png|webp|jpg)' || true; } | sort -u)"
for file in $files; do
  fetch "$file" "${file#/}"
done

# Their addresses are relative to the one of the style.
find "$next" -name '*.css' | while read -r style; do
  { grep -oE 'url\([^)]+\)' "$style" || true; } | sed -E "s/^url\\([\"']?//; s/[\"']?\\)$//" | { grep -vE '^(data:|https?:|#|%23)' || true; } | sort -u \
    | while read -r address; do
      case "$address" in
        /*) file="$address" ;;
        *) file="$(dirname "${style#"$next"}")/${address#./}" ;;
      esac
      fetch "$file" "${file#/}"
    done
done

rm -rf offline/current
mv "$next" offline/current
echo "Saved the pages for the next deployment"
