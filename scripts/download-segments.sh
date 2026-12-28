#!/usr/bin/env bash
# Downloads BRouter routing segments (5x5 degree tiles) or updates them if a newer version exists.
# Usage: scripts/download-segments.sh [SEGMENT...]   e.g. scripts/download-segments.sh E5_N45 E0_N45
set -euo pipefail

base_url="${BROUTER_SEGMENTS_URL:-https://brouter.de/brouter/segments4}"
target="$(cd "$(dirname "$0")/.." && pwd)/data/brouter/segments4"

segments=("$@")
if [ ${#segments[@]} -eq 0 ]; then
  segments=(E5_N45 E5_N50 E10_N45 E10_N50)
fi

mkdir -p "$target"
for segment in "${segments[@]}"; do
  file="$target/$segment.rd5"
  tmp="$file.part"
  echo "$segment"
  if [ -f "$file" ]; then
    curl -fL --progress-bar -R -z "$file" -o "$tmp" "$base_url/$segment.rd5"
  else
    curl -fL --progress-bar -R -o "$tmp" "$base_url/$segment.rd5"
  fi
  # curl writes no (or an empty) file if the local version is still up to date
  if [ -s "$tmp" ]; then mv "$tmp" "$file"; else rm -f "$tmp"; fi
done
