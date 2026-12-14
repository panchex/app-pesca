# Mapas sin conexión por provincia

1. Instala `pmtiles` (go-pmtiles) en tu equipo.
2. Para cada provincia, obtén su rectángulo (bbox) desde el límite administrativo en OpenStreetMap y corre
   `tools/maps/extract_province.sh <id> <sur,oeste,norte,este>`.
3. Sube `build/maps/*.pmtiles` a un servidor de archivos con HTTPS y CORS para el origen de la app
   (en Fase 2, el contenedor `app-pesca-fotos` o el proxy `borde-v20`).
4. Compila la app con `VITE_MAPS_BASE_URL=https://tu-servidor/mapas npm run build`.
5. Actualiza `sizeMB` y `builtAt` en `data/maps/packs.json` y quita el `label` de ejemplo.

La app descarga el paquete una vez a la Cache Storage del teléfono y lo abre sin red (`FileSource` de PMTiles).
Los nombres de capa del estilo (`water`, `landuse`, `roads`) siguen el esquema de Protomaps; si usas otra fuente, ajusta `packStyle` en `app/src/modules/maps.ts`.
