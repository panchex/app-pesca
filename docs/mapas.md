# Mapas sin conexión por provincia

La app no descarga teselas de internet al vuelo. Tiene dos niveles:

- **Mapa base de Chile, dentro del APK:** liviano (zoom 0 a 6), se ve sin descargar nada. Lo genera `tools/maps/build_chile_base.sh` desde el mapa base de Protomaps (OpenStreetMap). GitHub Actions lo corre antes de compilar y anota el tamaño en el resumen del job. Para compilar en tu equipo con mapa base: instala `pmtiles` y corre `tools/maps/build_chile_base.sh 6` antes de `./gradlew :app:assembleDebug`. Sin ese paso el APK sale sin mapa base y se ve un fondo liso. Cubre Chile continental; no incluye Rapa Nui ni Juan Fernández.
- **Paquetes por provincia, descarga opcional:** más detalle, los publicas en tu servidor.

Paquetes por provincia:

1. Instala `pmtiles` (go-pmtiles, https://github.com/protomaps/go-pmtiles/releases) en tu equipo.
2. Para cada provincia, obtén su rectángulo (bbox) desde el límite administrativo en OpenStreetMap y corre
   `tools/maps/extract_province.sh <id> <sur,oeste,norte,este>`. Usa el mapa base de Protomaps (datos OpenStreetMap, ODbL).
3. Sube `build/maps/*.pmtiles` a un servidor de archivos con HTTPS (en Fase 2, tu servidor).
4. Pon la dirección base al compilar (`MAPS_BASE_URL=https://tu-servidor/mapas`) o escríbela en la app: Más › Mapas offline. Solo se acepta `https`.
5. Actualiza `sizeMB` y `builtAt` en `data/maps/packs.json` y quita el `label` de ejemplo.

La app descarga el paquete una vez a su almacenamiento interno y MapLibre Native lo abre sin red (`pmtiles://file://...`).
El estilo (`MapStyle` en `core/.../maps/Maps.kt`) usa las capas `earth`, `water` y `roads` del esquema de Protomaps. No hay etiquetas de texto: necesitan fuentes (glyphs) locales, pendiente.
