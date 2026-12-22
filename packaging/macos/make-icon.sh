#!/bin/bash
# Turns icon.svg into icon.icns. Run it after changing the SVG and commit both.
set -euo pipefail
cd "$(dirname "$0")"

temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
set="$temp/icon.iconset"
mkdir "$set"
sips -s format png icon.svg --out "$temp/icon.png" >/dev/null
for size in 16 32 128 256 512; do
  sips -z $size $size "$temp/icon.png" --out "$set/icon_${size}x${size}.png" >/dev/null
  sips -z $((size * 2)) $((size * 2)) "$temp/icon.png" --out "$set/icon_${size}x${size}@2x.png" >/dev/null
done
iconutil -c icns "$set" -o icon.icns
