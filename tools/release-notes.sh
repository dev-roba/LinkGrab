#!/usr/bin/env bash
# Prints the CHANGELOG.md section for one version, without its heading.
#   tools/release-notes.sh 0.3.0
# Fails (so a release is never published with empty notes) when the section is missing.
set -euo pipefail
VERSION="${1:?usage: tools/release-notes.sh VERSION}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NOTES="$(awk -v version="$VERSION" '
  BEGIN { gsub(/\./, "\\.", version) }
  /^## / {
    if (found) exit
    if ($0 ~ ("^## \\[?v?" version "([^0-9.]|$)")) { found = 1; next }
  }
  found { print }
' "$ROOT/CHANGELOG.md" | sed '/./,$!d')"
if [ -z "$NOTES" ]; then
  echo "CHANGELOG.md has no section for version $VERSION. Add a '## $VERSION' heading with the notes." >&2
  exit 1
fi
printf '%s\n' "$NOTES"
