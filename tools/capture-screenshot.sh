#!/usr/bin/env bash
# Saves a screenshot of the connected phone into docs/screenshots/.
#   tools/capture-screenshot.sh home        -> docs/screenshots/home.png
# Tip: set ANDROID_SERIAL first if more than one device is listed by `adb devices`.
set -euo pipefail
NAME="${1:?usage: tools/capture-screenshot.sh NAME}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
mkdir -p "$ROOT/docs/screenshots"
adb exec-out screencap -p > "$ROOT/docs/screenshots/$NAME.png"
echo "Saved docs/screenshots/$NAME.png"
