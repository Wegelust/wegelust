#!/usr/bin/env bash
# Downloads BRouter routing segments (5x5 degree tiles) or updates them if a newer version exists.
# Usage: scripts/download-segments.sh [SEGMENT...]   e.g. scripts/download-segments.sh E5_N45 E0_N45
#        scripts/download-segments.sh --all          the whole world, about 10 GB
# BROUTER_SEGMENTS_DIRECTORY is where they are stored, by default data/brouter/segments4.
set -euo pipefail

base_url="${BROUTER_SEGMENTS_URL:-https://brouter.de/brouter/segments4}"
target="${BROUTER_SEGMENTS_DIRECTORY:-$(cd "$(dirname "$0")/.." && pwd)/data/brouter/segments4}"

segments=("$@")
if [ ${#segments[@]} -eq 0 ]; then
  segments=(E5_N45 E5_N50 E10_N45 E10_N50)
elif [ "$1" = "--all" ]; then
  list="$(curl -fsSL "$base_url/" | grep -oE 'href="[EW][0-9]+_[NS][0-9]+\.rd5"' | cut -d'"' -f2 | sort -u)"
  segments=()
  for name in $list; do segments+=("${name%.rd5}"); done
fi

# a progress bar only for somebody who is watching
progress=(--silent --show-error)
if [ -t 2 ]; then progress=(--progress-bar); fi

# Not with --retry: curl 8.14, which is part of Debian 13, then reports success for a failed download.
download() {
  local attempt
  for attempt in 1 2 3; do
    rm -f "$tmp"
    if curl -fL --connect-timeout 30 --speed-limit 1000 --speed-time 60 "${progress[@]}" -R "$@"; then return 0; fi
    if [ "$attempt" -lt 3 ]; then sleep "$((attempt * 2))"; fi
  done
  return 1
}

mkdir -p "$target"
failed=()
# one after the other, to go easy on the server
for segment in "${segments[@]}"; do
  file="$target/$segment.rd5"
  tmp="$file.part"
  condition=()
  if [ -f "$file" ]; then condition=(-z "$file"); fi
  if ! download ${condition[@]+"${condition[@]}"} -o "$tmp" "$base_url/$segment.rd5"; then
    failed+=("$segment")
    rm -f "$tmp"
  # curl writes no (or an empty) file if the local version is still up to date
  elif [ -s "$tmp" ]; then
    # readable for BRouter, which runs as another user
    chmod 644 "$tmp"
    # in a single step, so that BRouter never sees half of a file
    mv "$tmp" "$file"
    echo "$segment: downloaded"
  else
    rm -f "$tmp"
    echo "$segment: up to date"
  fi
done

if [ ${#failed[@]} -gt 0 ]; then
  echo "Failed, the previous version is kept if there was one: ${failed[*]}" >&2
  exit 1
fi
