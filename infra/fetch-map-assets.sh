#!/usr/bin/env bash
# Descarga glyphs (fuentes .pbf, Noto Sans, licencia OFL) y sprites de protomaps/basemaps-assets
# a /mapas/fonts y /mapas/sprites. Solo datos; no se ejecuta nada de lo descargado.
set -euo pipefail
DEST=${FILES_ROOT:-/srv/app-pesca/files}/mapas
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT
git clone -q --depth 1 https://github.com/protomaps/basemaps-assets.git "$W/a"
mkdir -p "$DEST/fonts" "$DEST/sprites"
cp -r "$W/a/fonts/." "$DEST/fonts/"
cp -r "$W/a/sprites/." "$DEST/sprites/"
echo "glyphs y sprites instalados en $DEST ($(du -sh "$DEST/fonts" "$DEST/sprites" | tr '\n' ' '))"
