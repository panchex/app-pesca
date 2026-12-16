# Servidor (Fase 2): estado y operación

Mantiene el agente del LXC. Sin IPs, hosts ni dominios: esos van en el `.env` del servidor, fuera de git.
Última actualización: 15-12-2026.

## Qué corre

| Servicio | Qué hace | Puerto |
|---|---|---|
| `app-pesca-api` | API Fastify (TypeScript). Todas las rutas bajo `/api`. Hoy solo `GET /api/health` | `API_PORT` (8080) |
| `app-pesca-files` | Archivos estáticos con rangos HTTP: `/mapas/*` y `/updates/*` | `FILES_PORT` (8081) |
| PostgreSQL 17 + PostGIS 3.5 | Base `app_pesca`, solo en localhost. Migraciones numeradas en `server/migrations` | 5432 (local) |
| `app-pesca-sync.timer` | Cada 2 min: `git fetch`; si cambió `server/` o `infra/`, redespliega con rollback | |
| `app-pesca-updates.timer` | Cada 10 min: copia `update.json` y el APK de las Releases a `/updates/<canal>/` | |

Los servicios escuchan solo en la interfaz de servicio y el firewall solo deja entrar desde el borde. No hay runner de GitHub.

## Contrato público

- `GET /api/health` → `200 {"ok":true,"db":true}`; `503` si la base no responde. Contrato en `server/openapi.yaml`.
- `/mapas/index.json` (`app-pesca/map-index-v1`): lista `packs` con regiones y provincias. Campos: `id`, `name`, `tipo` (`region` | `provincia`), `parentId`, `file`, `sizeBytes`, `sha256`, `builtAt`, `maxZoom`, `bbox` `[oeste, sur, este, norte]` y `ref` (solo regiones).
- `/mapas/<id>.pmtiles`: un archivo por región (16) y por provincia (56), con los ids `rNNN` de `data/maps/zones/chile-zonas.json`.
- `/updates/<canal>/update.json` y el APK en la misma carpeta. Canales: `debug` (pre-release `debug-latest`) y `stable` (última Release `v*`).
- `/mapas` y `/updates` responden `206` con `Range`. `/updates` va con `Cache-Control: no-cache`.

## Mapas

- Origen: build diario de Protomaps (`20261215`), extraído con `pmtiles extract` usando los rectángulos de `chile-zonas.json`, zoom máximo 14. Datos © colaboradores de OpenStreetMap (ODbL).
- Total: 72 archivos, unos 1,2 GB. Región más grande: Magallanes (103 MB). Provincia más grande: Última Esperanza (44 MB).
- Los rectángulos son los del límite OSM: el de Valparaíso incluye Rapa Nui y Juan Fernández, y los de provincias vecinas se solapan.
- El mapa de una región incluye sus provincias: si la app baja una región, no necesita las provincias sueltas.
- Las capas son las de Protomaps Basemap (`earth`, `water`, `roads`, `buildings`, `landuse`, `landcover`, `places`, `pois`, `boundaries`). El detalle de canales y ríos chicos del sur depende de OpenStreetMap.
- Para regenerar: `pmtiles extract <build>.pmtiles <id>.pmtiles --bbox=oeste,sur,este,norte --maxzoom=14` y luego rehacer `index.json` con el tamaño y el sha256 reales de cada archivo.
- Glyphs y sprites de Protomaps (`protomaps/basemaps-assets`, fuentes Noto Sans con licencia OFL) en `/mapas/fonts/{fontstack}/{range}.pbf` y `/mapas/sprites/v4/{light,dark,white,grayscale,black}[@2x].{json,png}`. Se instalan con `infra/fetch-map-assets.sh`. Probados por el dominio (200 y Range 206). La app aún no los usa: el estilo de `core/.../maps/Maps.kt` no tiene etiquetas.

## Auto-update desde el servidor

`infra/sync-updates.sh` baja de las Releases el `update.json` y el APK, comprueba tamaño y sha256 contra el `update.json`, copia primero el APK y al final el `update.json` (rename atómico) y conserva los 3 APK más nuevos. Si algo no cuadra, no publica nada.
Si el repo pasa a privado hace falta `GITHUB_TOKEN` en el `.env` del servidor: token fine-grained, solo lectura, solo Contents de este repo.
El servidor registra el User-Agent de cada consulta a `/updates`, para confirmar qué versión de la app preguntó.
Cloudflare: hay una regla de caché que omite la caché para `/updates/*`.

## Despliegue y rollback

`infra/sync.sh` hace `git merge --ff-only` en el clon de despliegue, `npm ci`, build, migraciones y reinicio de los servicios, y comprueba `/api/health`. Si algo falla vuelve al commit anterior y no reintenta el commit malo hasta que llegue otro. Las migraciones no se revierten: deben ser compatibles hacia atrás.

## Qué se probó y cómo

- API: `curl` a `/api/health` por la red de servicio y por el dominio público → 200.
- Archivos: `Range` sobre `.pmtiles` → 206 con `Content-Range`, también por el dominio. La raíz da 404 y un intento de salir de la carpeta da 403.
- Índice: el sha256 de los 72 archivos coincide con `index.json`.
- Espejo de updates: se copió la versión de prueba 0.1.14 con tamaño y sha256 verificados; `stable` no tiene Release todavía.
- Rollback: probado en un repo de prueba aparte con un commit que rompe la compilación: volvió al commit anterior, los servicios siguieron sanos y no reintentó.
- Cloudflare: `/updates/*` responde `cf-cache-status: DYNAMIC`.

## Sin probar o pendiente

- Cuentas (RF-20), respaldo en la nube (RF-21) y el resto de la Fase 2: no existen.
- La migración `001_init.sql` se aplicó sin errores, pero sus tablas no tienen código que las use.
- Copia externa del respaldo de la base: sin hacer (el respaldo local sí existe, ver abajo).
- Node 22 LTS instalado con infra/install-node.sh (tarball oficial verificado con sha256, en /opt, enlazado en /usr/local/bin); las unidades usan /usr/local/bin/node. Si se actualiza, repetir el script con la nueva versión v22.
- Correo transaccional: lo decide el dueño.
- No se probó una actualización completa de la app contra el servidor desde un teléfono.

## Respaldo de la base de datos

- `app-pesca-backup.timer` corre a diario (03:30, con retraso aleatorio de hasta 5 min) `infra/backup.sh`: `pg_dump` en formato custom a `/srv/app-pesca/backups/` (14 días de retención).
- Cada respaldo se restaura en una base temporal (`app_pesca_restore_test`) y se comparan las tablas con la original; si no coinciden, el servicio falla y queda en `systemctl status app-pesca-backup`. La base temporal se borra siempre.
- Restaurar a mano: `pg_restore --clean --if-exists --no-owner -d app_pesca <archivo>.dump` como `postgres`.
- Los respaldos están en el mismo disco que la base: protegen contra borrados o errores, no contra perder el contenedor. Falta una copia fuera del LXC: decisión del dueño, queda para el lanzamiento de la versión final, con almacenamiento en la nube (se mencionó Backblaze B2, a confirmar). Hasta entonces solo existe el respaldo local.

## Datos, clima y mareas

Ver `docs/server-datos.md`: `/datos/<tipo>/`, `/api/clima`, `/api/mareas`, trabajos programados y validación de mareas.

- Cuentas, planes y respaldo en la nube (propuesta de contrato): [server-cuentas.md](server-cuentas.md)
