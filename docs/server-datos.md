# Servidor: datos versionados, clima y mareas

Documento del agente LXC. Complementa `docs/server.md`. Fuente de verdad del contrato: el plan de back del dueño; lo que cambió respecto de ese texto está en "Cambios propuestos".

## Patrón único: `/datos/<tipo>/`

`GET /datos/<tipo>/index.json` (siempre 200; sin versiones devuelve `vigente: null` y `versiones: []`).

```json
{ "schema": "app-pesca/data-index", "tipo": "config", "vigente": "2026-12-16.1",
  "versiones": [ { "version": "2026-12-16.1", "file": "2026-12-16.1.json", "sha256": "…", "sizeBytes": 1353,
                   "publishedAt": "2026-12-16T13:21:00.000Z", "sourceDate": "2026-12-16", "status": "real", "notes": "" } ] }
```

- Tipos: `normativa`, `especies`, `guias`, `spots-base`, `mareas-estaciones`, `mareas-puntos`, `config`.
- Archivos inmutables: se escriben una vez (modo de solo lectura, `wx`), nunca se borran ni sobrescriben. Retención: indefinida (el requisito es 2 años).
- `index.json` se escribe de forma atómica (archivo temporal + `rename`). Cabeceras: `index.json` → `no-cache`; el resto → `public, max-age=31536000, immutable`. Range (206) como en `/mapas`.
- Versión = fecha de Chile + contador del día (`2026-12-16.2`).
- Publicar deja la versión en `status: borrador`. Solo `aprobar` la hace `vigente` (`status: real`). Volver a una versión anterior es aprobarla de nuevo. Se hace por orden del dueño.
- Cada tipo se valida al publicar (forma mínima, ids únicos, licencias de fotos CC0/CC BY/CC BY-SA, citas en normativa). Se rechazan ejemplos (`status: ejemplo` / "NO REAL") y estaciones de marea que no sean reales.
- Imágenes: `/datos/especies/fotos/<id>.jpg` y `/datos/guias/img/<nombre>`; también write-once (`datos-cli imagen`). La licencia, el autor y la fuente van en el JSON del catálogo o de la guía.

Operación (en el LXC, como `dev`, desde `/srv/app-pesca/deploy/server`, con el `.env` cargado):

```
node dist/datos-cli.js publicar <tipo> <archivo.json> --fecha-fuente YYYY-MM-DD [--notas "..."]
node dist/datos-cli.js aprobar  <tipo> <version>
node dist/datos-cli.js listar [tipo]
node dist/datos-cli.js verificar
node dist/datos-cli.js imagen <especies|guias> <nombre.jpg> <archivo>
```

> **Ruteo en el borde:** el servidor de archivos (puerto 8081 de la red de servicios) ya responde `/datos/*` y `/mareas/*`, pero el borde que publica el dominio debe enviar esas dos rutas al mismo destino que `/mapas` y `/updates`. Sin esa regla, `/datos` y `/mareas/validacion.json` dan 404 desde fuera. `/api/*` ya funciona.

## `/api/health`

Además de `ok` y `db`: `datos` (vigente y cantidad de versiones por tipo), `sincronizacion` (`ultimaExitosa` y, por trabajo, `ultimoOk` y `fallasSeguidas`), `avisosPendientes` y `alertas` (trabajos con 3 fallas seguidas).

## Trabajos programados (systemd, plantilla `app-pesca-job@.service`)

| Trabajo | Cuándo | Qué hace |
|---|---|---|
| `normativa` | 06:15 | Revisa los listados de Sernapesca y Subpesca (`server/fuentes-normativa.json`). Detecta enlaces nuevos o retirados, guarda el informe y avisa. |
| `mareas-validacion` | 04:10 | Predicho vs observado (IOC) por estación real; escribe `/mareas/validacion.json`. |
| `datos-verificar` | 04:40 | Comprueba el sha256 de cada archivo de `/datos`. |
| `avisos` | cada hora | Reintenta abrir los issues que no se pudieron abrir. |
| `updates-mirror` | cada 2 min | Espejo de las Releases (ver `docs/server.md`). |

Cada ejecución guarda su estado en `state/jobs/<nombre>.json` y el log queda en el journal (`journalctl -u 'app-pesca-job@*'`). Con 3 fallas seguidas se abre un issue en el repo **si el `.env` tiene `GITHUB_TOKEN` con permiso de issues**; sin token, el aviso queda en `state/avisos/` y se ve en `/api/health` (`avisosPendientes`, `alertas`).

## Normativa

- Vigilancia, no interpretación: el servidor no inventa reglas. Si cambia un listado, deja `state/normativa/cambios/<fecha>-<fuente>.md` y avisa con el diff de enlaces.
- El borrador de datos lo prepara una persona con `tools/regulations/sernapesca_to_json.py` (necesita la planilla real y su mapeo, que aún no existen) y se publica con `datos-cli`.
- Límite: los listados de Sernapesca no incluyen las vedas extraordinarias regionales; esas aparecen como noticias o resoluciones sueltas. Hoy no se vigilan.

## Clima: `GET /api/clima`

Proxy de Open-Meteo. Parámetros: `lat`, `lon` (obligatorios, solo Chile), `desde`, `hasta` (YYYY-MM-DD, máx. 31 días), `fuente=viento|marino`. Devuelve el mismo JSON de Open-Meteo que lee `OpenMeteo.kt` más `_cache: {fetchedAt, stale}`.

- Celda: coordenadas redondeadas a `config.weather.gridRoundingDeg`; TTL `config.weather.cacheTtlMinutes`; ambos salen de la config vigente (o `config/app-config.json` si no hay).
- Si Open-Meteo falla: devuelve lo último en caché con `stale: true` y `X-Cache: STALE`; sin caché, 502 `fuente_no_disponible`.
- Errores: 400 `parametros_invalidos` / `fuera_de_rango` / `rango_muy_largo`; 429 (120 por minuto por IP); 502.
- La caché vive en Postgres (`clima_cache`), sobrevive a reinicios.

## Mareas: `GET /api/mareas`

`estacion` (o `punto`), `desde`, `hasta` (máx. 8 días), `paso` (5–60 min), `alturas=0` para solo extremos. Ejemplo de respuesta:

```json
{ "estacion": {"id":"sintetica-prueba","status":"sintetico","label":"SINTÉTICO, NO REAL"},
  "desde":"2026-12-14T00:00:00.000Z","hasta":"2026-12-17T00:00:00.000Z","pasoMinutos":60,
  "cero":"nivel_medio_sin_calibrar","fuente":"armonico","oficial":null,
  "extremos":[{"t":"2026-12-14T00:55:48.339Z","alturaM":-1.534,"tipo":"bajamar"}],
  "alturas":[{"t":"2026-12-14T00:00:00.000Z","alturaM":-1.37}] }
```

- El cálculo es un port a TypeScript de `core/.../tides` (mismo modelo y mismas tablas `ut_constants.json`). Prueba: `npm test` en `server/` compara contra `crosscheck.json` de UTide; diferencia máxima 1,5e-11 m y 1,3 min en los extremos.
- `GET /api/mareas/estaciones` lista estaciones y puntos. Errores: 400, 404 `estacion_desconocida` / `punto_desconocido`.
- `oficial` es siempre `null`: no hay ni se copia la tabla del SHOA.
- Las estaciones salen del tipo `mareas-estaciones` vigente; mientras no haya ninguna, de `data/tides/stations/` del repo (hoy solo la sintética, marcada como no real).

### Validación

- Diaria: `mareas-validacion` compara, por estación real con `observation: {provider:"ioc", code:"valp"}`, predicho y observado sin el nivel medio de cada ventana (promedios de 10 min) y escribe `/mareas/validacion.json` con RMS y máximo de los últimos 7 y 30 días. Hoy no hay estaciones reales, así que el archivo lista la sintética como omitida. La parte de descarga y comparación se probó con datos reales de Valparaíso (IOC) y contra sí misma (error 0).
- Anual, manual: `node dist/shoa-validar.js <estacion> <tabla.csv>` con CSV `fecha_hora_utc,tipo,altura_m` (`pleamar|bajamar`). Calcula error de hora y altura, marca la estación si pasa 10 min o 15 cm y **no guarda la tabla**. Probado con tablas generadas desde el propio modelo (4 min / 3 cm: pasa; 18 min: marca).

## Respaldo

`backup.sh` (diario 03:30) respalda Postgres con restauración de prueba y, además, `/datos`, `/mareas` y `state/` en un `.tgz` verificado. La copia fuera del LXC sigue pendiente (ver `docs/server.md`).

## Cambios propuestos respecto del plan

1. `mareas-estaciones` es un paquete por versión: `{ "schema": "app-pesca/tide-stations", "schemaVersion": 1, "stations": [ …cada una con el formato de data/tides/stations/*.json… ] }`.
2. Cada estación real puede llevar `observation: { "provider": "ioc", "code": "valp" }` para la validación diaria.
3. `/api/clima` se llama dos veces, como el adaptador actual: `fuente=viento` y `fuente=marino`, con `desde` y `hasta`.
4. Open-Meteo: el plan gratuito es solo para uso no comercial y la app tiene planes de pago (`config.plans`). Antes de lanzar hay que contratar su plan comercial; el servidor tomará la clave de una variable de entorno cuando exista.
5. Los avisos por issue necesitan `GITHUB_TOKEN` con permiso de issues; hoy el token previsto es de solo lectura.

## Cambios de 2026-12-16 (fotos, status y spots)

- **Fotos de especies**: se sirven desde `/datos/especies/fotos/<id>.jpg` (copia propia, no enlaces a Commons). El crédito va en el JSON de cada especie: `photo = {url, license, author, sourceUrl, licenseDetail, licenseUrl, title, origin}`. Sin foto con licencia libre: `photo: null`.
- **Tamaño**: el lado mayor de toda imagen publicada con `datos-cli imagen` no puede pasar de **1600 px** (el servidor la rechaza si pasa; no redimensiona). `infra/especies/verificar.py` reduce cada foto a 1600 px con Pillow (`apt install python3-pil`) antes de publicarla. Las imágenes son de escritura única: para corregir una, se publica con otro nombre (ej. `congrio-colorado-1600.jpg`) y se apunta desde una versión nueva del catálogo.
- **Especies sin foto**: `python3 infra/especies/verificar.py fotos --reintentar` vuelve a buscar solo las que quedaron sin foto (categoría de Commons, Wikidata P18, búsqueda en Commons, iNaturalist taxón y observaciones; solo CC0 / CC BY / CC BY-SA con autor). Luego `armar`, `datos-cli imagen especies <id>.jpg` solo para las fotos nuevas (las existentes son de escritura única), `publicar especies` y `aprobar`. El build de la app embebe el catálogo vigente y sus fotos (`tools/release/embed_species.py`).
- **Status**: la fuente de verdad es el `status` de la versión en `index.json` (`borrador` o `real`). `aprobar` lo pasa a `real` y fija `vigente`. Los archivos de versión son inmutables (su sha256 está en el índice), por eso su contenido no se reescribe al aprobar: una versión que se va a aprobar se publica ya con el `status` del documento en `real`.
- **spots-base, campo `fishingType`**: obligatorio en cada item de `items[]`. Valores: `mar_playa`, `mar_roca`, `mar_bote`, `rio`, `lago_playa`, `lago_roca`, o `null` si no se puede clasificar. Si el item trae `waterType`, debe corresponder (`mar_*` con `mar`, `rio` con `rio`, `lago_*` con `lago`). El validador rechaza otros valores, la ausencia del campo e ids duplicados. Ejemplo: `{"id":"...","name":"...","lat":0,"lon":0,"waterType":"mar","fishingType":"mar_roca"}`.
