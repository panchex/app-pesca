#!/usr/bin/env bash
# Recorta un paquete de mapa (PMTiles, vectorial OSM) para una provincia.
# Requiere la herramienta `pmtiles` (https://github.com/protomaps/go-pmtiles/releases).
#
# Uso:
#   tools/maps/extract_province.sh <id> <sur,oeste,norte,este> [mapa-fuente.pmtiles|URL] [zoom-max]
# Ejemplo (bbox de ejemplo, verifícalo con el límite provincial de OSM):
#   tools/maps/extract_province.sh llanquihue -41.9,-73.6,-40.9,-72.2 https://build.protomaps.com/20261201.pmtiles 14
#
# Sube el archivo resultante a tu servidor de archivos (por ejemplo el contenedor app-pesca-fotos o un nginx)
# y define VITE_MAPS_BASE_URL al compilar la app. Datos © colaboradores de OpenStreetMap (ODbL).
set -euo pipefail
id="${1:?falta id}"; bbox="${2:?falta bbox sur,oeste,norte,este}"
src="${3:-https://build.protomaps.com/$(date -u +%Y%m%d).pmtiles}"; maxz="${4:-14}"
IFS=, read -r s w n e <<<"$bbox"
mkdir -p build/maps
pmtiles extract "$src" "build/maps/${id}.pmtiles" --bbox="${w},${s},${e},${n}" --maxzoom="$maxz"
ls -lh "build/maps/${id}.pmtiles"
echo "Actualiza sizeMB y builtAt de '${id}' en data/maps/packs.json"
