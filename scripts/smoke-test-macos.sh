#!/bin/bash
# Starts a packaged app on an empty home folder and fails if it prints an error or doesn't keep running. Shrinking can
# remove code that is only reached by name, which nothing notices before the app starts.
set -euo pipefail

app=${1:?usage: $0 <path to Skil.app>}
temp=$(mktemp -d)
mkdir -p "$temp/home/.agents/skills/example"
printf -- '---\nname: example\ndescription: An example\n---\n# Example\n' > "$temp/home/.agents/skills/example/SKILL.md"

JAVA_TOOL_OPTIONS="-Duser.home=$temp/home" "$app/Contents/MacOS/Skil" > "$temp/log" 2>&1 &
pid=$!
trap 'kill $pid 2>/dev/null || true; wait $pid 2>/dev/null || true; rm -rf "$temp"' EXIT
sleep 15

cat "$temp/log"
kill -0 $pid 2>/dev/null || { echo "error: the app quit" >&2; exit 1; }
if grep -qE 'Exception|Error' "$temp/log"; then echo "error: the app printed an error" >&2; exit 1; fi
echo "The app started and kept running."
