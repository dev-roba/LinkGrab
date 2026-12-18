#!/usr/bin/env bash
# Builds app/src/main/assets/gallery-dl-bundle.zip: gallery-dl plus the pure-Python wheels it needs,
# resolved for Python 3.8 (the version youtubedl-android embeds). Run this to update gallery-dl.
#
#   tools/build-gallery-dl-bundle.sh            # newest gallery-dl
#   tools/build-gallery-dl-bundle.sh 1.32.22    # a specific version
#
# Needs: python3 + pip with internet access. Nothing is installed system-wide.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/assets"
VERSION="${1:-}"
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/sdist" "$WORK/wheels" "$WORK/bundle" "$OUT"

SPEC="gallery-dl${VERSION:+==$VERSION}"
python3 -m pip download --no-deps --no-binary :all: -d "$WORK/sdist" "$SPEC" -q
tar xzf "$WORK"/sdist/gallery_dl-*.tar.gz -C "$WORK/sdist"
GDL_DIR="$(ls -d "$WORK"/sdist/gallery_dl-*/ | head -1)"
FOUND="$(basename "$GDL_DIR" | sed 's/^gallery_dl-//')"

# Pure-Python wheels only (py3-none-any) so one zip runs on every Android ABI.
python3 -m pip download --no-deps --only-binary=:all: --python-version 3.8 --implementation py --abi none --platform any \
  -d "$WORK/wheels" requests "urllib3<2.3" idna charset-normalizer -q
for wheel in "$WORK"/wheels/*.whl; do unzip -q -o "$wheel" -d "$WORK/bundle"; done
# Keep every license text that ships with the bundled code (gallery-dl is GPL-2.0; the wheels are MIT/BSD/Apache).
mkdir -p "$WORK/bundle/licenses"
for info in "$WORK"/bundle/*.dist-info; do
  name="$(basename "$info" .dist-info)"
  find "$info" -type f \( -iname 'LICENSE*' -o -iname 'COPYING*' -o -iname 'NOTICE*' \) | while read -r file; do
    cp "$file" "$WORK/bundle/licenses/${name}-$(basename "$file")"
  done
done
rm -rf "$WORK"/bundle/*.dist-info
cp -r "${GDL_DIR}gallery_dl" "$WORK/bundle/gallery_dl"
cp "${GDL_DIR}LICENSE" "$WORK/bundle/licenses/gallery_dl-${FOUND}-LICENSE"

# certifi stub: the real one extracts its CA file to a temp dir, which a zip import on Android cannot do.
# The host app already provides a CA bundle through SSL_CERT_FILE, so the stub just points at it.
mkdir "$WORK/bundle/certifi"
cat > "$WORK/bundle/certifi/__init__.py" <<'PY'
"""Stub: use the CA bundle the host app provides (SSL_CERT_FILE) instead of extracting one from the zip."""
import os


def where():
    return os.environ.get("SSL_CERT_FILE") or os.environ.get("REQUESTS_CA_BUNDLE") or ""


def contents():
    try:
        with open(where(), encoding="ascii") as handle:
            return handle.read()
    except OSError:
        return ""
PY

find "$WORK/bundle" -type d \( -name "__pycache__" -o -name "tests" \) -prune -exec rm -rf {} +
find "$WORK/bundle" -name "*.pyc" -delete
rm -f "$OUT/gallery-dl-bundle.zip"
(cd "$WORK/bundle" && python3 - "$OUT/gallery-dl-bundle.zip" <<'PY'
import os, sys, zipfile
out = sys.argv[1]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
    for root, _dirs, files in os.walk("."):
        for name in sorted(files):
            path = os.path.join(root, name)
            archive.write(path, os.path.relpath(path, "."))
PY
)
printf '%s\n' "$FOUND" > "$OUT/gallery-dl-bundle.version"
echo "Built gallery-dl $FOUND -> $OUT/gallery-dl-bundle.zip ($(du -h "$OUT/gallery-dl-bundle.zip" | cut -f1))"
