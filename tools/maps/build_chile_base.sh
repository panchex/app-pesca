#!/usr/bin/env bash
# Mapa base liviano de Chile continental que va DENTRO del APK (RF-10): se ve sin descargar nada.
# Fuente: mapa base diario de Protomaps (datos © colaboradores de OpenStreetMap, ODbL; zooms bajos con Natural Earth).
# Requiere `pmtiles` (https://github.com/protomaps/go-pmtiles/releases). GitHub Actions lo corre solo antes de compilar.
#
# Uso:  tools/maps/build_chile_base.sh [zoom-max=6] [fuente.pmtiles|URL]
# Salida: data/maps/base/chile-base.pmtiles y chile-base.json (la app los copia a sus assets).
set -euo pipefail
maxz="${1:-6}"
src="${2:-}"
# Chile continental con Chiloé y Magallanes (sur,oeste,norte,este). No incluye Rapa Nui ni Juan Fernández.
s=-56.0; w=-76.0; n=-17.4; e=-66.0
out=data/maps/base
mkdir -p "$out"
if [ -z "$src" ]; then
  # Protomaps publica una compilación por día y borra las viejas: prueba hoy y los 3 días anteriores.
  for d in 0 1 2 3; do
    day=$(date -u -d "-$d day" +%Y%m%d)
    if curl -sfI "https://build.protomaps.com/${day}.pmtiles" >/dev/null; then src="https://build.protomaps.com/${day}.pmtiles"; break; fi
  done
fi
[ -n "$src" ] || { echo "No encontré una compilación de Protomaps de los últimos días" >&2; exit 1; }
pmtiles extract "$src" "$out/chile-base.pmtiles" --bbox="${w},${s},${e},${n}" --maxzoom="$maxz"
bytes=$(stat -c %s "$out/chile-base.pmtiles")
mb=$(awk "BEGIN{printf \"%.1f\", $bytes/1048576}")
cat > "$out/chile-base.json" <<JSON
{
  "schema": "app-pesca/base-map",
  "file": "chile-base.pmtiles",
  "source": "$src",
  "builtAt": "$(date -u +%Y-%m-%d)",
  "maxZoom": $maxz,
  "sizeMB": $mb,
  "attribution": "© colaboradores de OpenStreetMap (ODbL) · Protomaps"
}
JSON
echo "Mapa base: $out/chile-base.pmtiles (${mb} MB, zoom 0-${maxz})"
if [ "$bytes" -gt $((25*1024*1024)) ]; then echo "AVISO: pesa más de 25 MB; baja el zoom máximo" >&2; fi
