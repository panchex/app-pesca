# ENTREGA: App de pesca, Android nativo (Kotlin + Compose)

> Estado vigente: `docs/ESTADO.md` (este archivo es la entrega del 14-12 y quedó desactualizado en partes).

## Resumen en 10 líneas

1. Proyecto Gradle con dos módulos: `core` (Kotlin/JVM puro) y `app` (Jetpack Compose, MVVM).
2. `core` compila y sus **87 pruebas JUnit pasan** acá (marea, sol y luna, normativa, licencia, viajes, alertas, clima, spots, capturas, especies, respaldo, mapas).
3. El motor de marea es un port a Kotlin de UTide: frente a UTide en Python da menos de 1 mm de diferencia en la validación sintética.
4. El pipeline Python (`tools/`) ajusta constantes reales desde UHSLC 684 Puerto Montt; sus 15 pruebas pasan. No hay datos reales de marea todavía: la estación incluida es SINTÉTICA, NO REAL.
5. `app` tiene todas las pantallas de Fase 1: mapa (con mapa base de Chile dentro del APK, generado al compilar en Actions), spots, capturas con foto sin GPS, viajes, alertas, equipo, especies, normativa, perfil y licencia, ajustes, mapas offline, atribuciones y avisos.
6. El código está en `panchex/app-pesca` (público). **El APK debug compila en GitHub Actions** (65,2 MB) y cada push a main lo publica en https://github.com/panchex/app-pesca/releases/download/debug-latest/app-pesca-debug.apk. No se ha probado en un teléfono.
7. GitHub Actions compila el APK debug en cada push; al subir un tag `vX.Y.Z` publica una GitHub Release firmada, y la app instalada se ofrece a actualizarse al abrirla (Android pide confirmar).
8. Normativa, cuerpos de agua y paquetes de mapa son EJEMPLO, NO REAL; el catálogo de 35 especies está POR VALIDAR; la lista de spots base está vacía.
9. Esqueleto opcional de Fase 2 (Fastify + PostGIS) incluido, sin instalar ni probar. Nada desplegado.
10. Licencia MIT, sin anuncios, sin analítica, sin claves en el repo.

## Qué quedó hecho (por hito)

| Hito | Estado | Cómo se probó |
|---|---|---|
| H0/H1 proyecto Gradle, `core`, base Room, tema oscuro, export/import | Hecho en código | `core` compila y pasa pruebas (incluye respaldo .zip con rechazo de rutas peligrosas). Room, tema y pantallas de respaldo: sin compilar |
| H1 mapa base | Hecho en código | Mapa base de Chile (zoom 0 a 6) dentro del APK, generado en GitHub Actions desde OpenStreetMap vía Protomaps con `tools/maps/build_chile_base.sh`. **No lo pude generar acá** (build.protomaps.com bloqueado); en Actions pesa **1,3 MB**. Estilo offline probado en `core`; MapLibre con PMTiles locales sin ejecutar |
| H2 spots | Hecho | Reglas y autocompletado de cuerpos de agua con pruebas; pantallas sin compilar |
| H5 capturas | Hecho | Entorno automático, señuelos, estadísticas, tarjeta para compartir sin coordenadas: con pruebas. Cámara y galería sin compilar |
| H3 marea | Hecho | Motor Kotlin vs UTide (fixtures generados por Python): < 1 mm; extremos, fuerza, precisión por distancia y ajuste manual con pruebas |
| H4 viento y oleaje (Open-Meteo, CC BY 4.0) | Hecho | Adaptador probado con respuestas simuladas (Ktor MockEngine). **No se llamó a la API real** |
| H6 luna/sol y normativa | Hecho | Sol y luna con pruebas; normativa con regla general, tramos, fecha y gris a los 45 días con pruebas |
| H7 alertas | Hecho | Motor de ventanas con pruebas; programación con WorkManager sin compilar |
| H8 viajes | Hecho | Turno sugerido, acompañantes por apodo, gastos y recordatorio de licencia con pruebas |
| H9 ficha pública local | Hecho como tarjeta para compartir | Imagen nueva sin EXIF, sin lugar, hora ni coordenadas; se comprueba con prueba |
| H10 APK | Debug compila | `assembleDebug` pasa en GitHub Actions (APK de 65,2 MB, pre-release `debug-latest`). El release firmado no se ha corrido (faltan los Secrets). No probado en un teléfono |
| Actualización desde GitHub | Hecho en código | Versión desde el tag, lectura de `update.json`, rechazo de archivos sospechosos y SHA-256 con 11 pruebas en `core`; los pasos del workflow que calculan la versión y arman `update.json` probados acá con un APK falso. Descarga e instalador de Android sin compilar ni probar |
| Fase 2 (opcional) | Esqueleto | No probado |

## Ronda 2 (15-12): correcciones de la primera prueba en el teléfono

- Todas las pantallas: barra superior con título, flecha volver y Guardar visible (arriba y barra fija abajo); mensaje breve al guardar; confirmación antes de borrar.
- Captura nueva: Guardar solo registra y vuelve; compartir es opcional en el detalle. Spot más cercano preseleccionado.
- Spot: el detalle muestra sus capturas arriba con nombre de especie y botón Nueva captura.
- Mapa: OpenFreeMap en línea con caída al mapa básico; mapas sin conexión por región › provincia.
- Visual: paleta propia clara y oscura, avisos en recuadro con ícono, estados vacíos con acción, fecha y hora con selector, botones de 48 dp o más.
- APK de prueba se autoactualiza (pre-release `debug-latest`).

## Qué quedó pendiente

- Correr el release firmado (falta crear los Secrets del keystore).
- Etiquetas de texto en el mapa (necesitan fuentes locales).
- Constantes reales de marea (UHSLC 684) y su validación contra el SHOA.
- Normativa real, cuerpos de agua reales, validación del catálogo de especies y de los spots base.
- Pruebas instrumentadas de Android (Room, pantallas): no hay.
- Fase 2 real (cuentas, respaldo en la nube, cuotas del plan gratis).

## Qué NO pude probar

- El APK release firmado (el debug sí compila en Actions).
- La app en un teléfono o emulador: mapa, cámara, GPS, notificaciones, descarga de mapas, export/import.
- Las versiones de las librerías de Google (AndroidX, Compose BOM 2025.05.00, Room, CameraX, Play services): no pude consultarlas. Las de Maven Central (MapLibre 11.8.8, Ktor 3.1.3) sí existen.
- La API real de Open-Meteo.
- La autoactualización de punta a punta: crear la GitHub Release, descargar el APK en el teléfono y que Android lo instale encima.
- El job de release de GitHub Actions (el de debug y el de pruebas ya pasan).
- El esqueleto de Fase 2.

## Real o de ejemplo

| Dato | Estado |
|---|---|
| Constantes de marea | `data/tides/stations/sintetica-prueba.json`: SINTÉTICO, NO REAL |
| Puntos secundarios de marea | vacío |
| Normativa | `data/regulations/ejemplo.json`: EJEMPLO, NO REAL |
| Cuerpos de agua | `data/waterbodies/ejemplo.json`: EJEMPLO, NO REAL |
| Especies | 35 especies, POR VALIDAR por el dueño, sin fotos |
| Spots base | `data/spots-base/validated.json` vacío; el script `tools/osm/spot_candidates.py` produce candidatos sin publicar |
| Mapa base de Chile | Real (OpenStreetMap vía Protomaps), pero se genera en CI: el zip no lo trae |
| Paquetes de mapa por provincia | `data/maps/packs.json`: EJEMPLO (nombres y tamaños por confirmar) |
| Atribuciones y avisos | Reales: textos del documento y de cada fuente |

No hay tablas del SHOA en el repositorio.

## Decisiones y supuestos

- Room guarda el modelo de `core` como JSON más columnas de búsqueda; respaldo y base usan el mismo formato.
- Inyección manual (`AppContainer`), sin librería.
- Recordatorios con WorkManager, sin alarmas exactas: pueden llegar con algunos minutos de diferencia.
- Fotos: se vuelven a codificar en JPEG, lo que borra todo el EXIF (GPS incluido); antes se lee la hora.
- Mapas: mapa base de Chile incluido en el APK (zoom 0 a 6, sin nombres) y paquetes por provincia opcionales por https desde tu servidor. Capas del esquema Protomaps.
- Vencimiento de licencia: compra + duración − 1 día (`java.time`). Una mensual comprada el 31 de enero de 2027 vence el 27 de febrero; confírmalo con la regla de Sernapesca.
- "Ficha pública local" (H9) la interpreté como la tarjeta de captura para compartir, generada en el teléfono.
- Release firmado solo al subir un tag `vX.Y.Z`, para no firmar en cada push. El `versionCode` sale del tag (v0.2.0 = 2000), así nunca baja.
- Autoactualización: la app lee el `update.json` de la última GitHub Release del mismo repo. Decidiste dejar público el repo `panchex/app-pesca` (15-12-2026), y la app baja de sus Releases. El cambio de privado a público lo haces tú en GitHub: desde acá no se pueden cambiar los ajustes del repo. Android siempre pide confirmar la instalación; no hay instalación silenciosa.
- Números de emergencia: no los puse porque no los pude verificar.

## Comandos

```bash
./gradlew :core:test -PskipApp=true          # pruebas del núcleo, sin Android SDK
tools/maps/build_chile_base.sh 6             # mapa base de Chile para el APK (necesita pmtiles e internet)
./gradlew :app:assembleDebug                 # APK debug (necesita Android SDK, JDK 17)
pip install -r tools/requirements.txt && python3 -m pytest -q tools/tests
python3 tools/set_license.py MIT "Titular"   # cambiar licencia
git tag -a v0.2.0 -m "Qué cambió" && git push origin v0.2.0   # publicar versión: la app instalada la ofrece al abrirse
```

Marea real: ver `docs/marea.md`. Mapas: `docs/mapas.md`. Firma y Secrets: `docs/android.md`.

## Lo que te toca

1. Crear el repositorio vacío en GitHub y subir el código (pasos abajo).
2. Ver el primer resultado del workflow `android` y pasarme los errores de compilación si los hay.
3. Correr el pipeline de marea con la serie real de UHSLC 684 (`docs/marea.md`).
4. Enviar el correo al SHOA (`docs/correo-shoa.md`) y validar 20 pleamares y bajamares.
5. Validar el catálogo de especies y los candidatos de spots.
6. Cargar la normativa real (`tools/regulations/sernapesca_to_json.py`).
7. Generar y publicar los paquetes de mapa en tu servidor Proxmox (`docs/mapas.md`).
8. Crear el keystore y los 4 Secrets para el release. Guarda una copia: sin esa misma llave las versiones nuevas no se instalan encima.
9. Instalar la primera vez el APK de la Release (`app-pesca-v0.1.0.apk`, no el debug). Desde ahí, cada tag nuevo le llega a la app al abrirla.

## Subirlo a git

```bash
unzip app-pesca.zip && cd app-pesca
git remote add origin https://github.com/<tu-usuario>/<repo-vacio>.git
git push -u origin main
```

El zip ya trae el historial de git. Si prefieres que lo suba yo, crea un repositorio vacío y un token *fine-grained* limitado solo a ese repositorio (permiso Contents: lectura y escritura). No necesito tu cuenta ni un token amplio.

## Errores conocidos y riesgos

- La app compila pero no se ha abierto nunca: puede haber errores al ejecutarla.
- Versiones de librerías de Google no verificadas.
- La lectura de PMTiles desde `file://` en MapLibre Native está soportada en el código nativo de la versión usada, pero no se probó en un teléfono.
- Teléfonos sin servicios de Google: la ubicación (FusedLocationProvider) no funcionará.
- Open-Meteo puede cambiar campos; el adaptador ignora los desconocidos.
- Las alertas no son de rescate y dependen de que el teléfono tenga red cada pocas horas.
- Si se pierde el keystore, las versiones nuevas no se instalan encima: habría que exportar el respaldo, desinstalar e instalar de nuevo.
- La primera instalación de un APK fuera de Play Store la puede advertir Play Protect.

## Preguntas (máximo 10)

1. ¿Quieres el release firmado en cada push a `main` o solo con tags `vX.Y.Z` (como quedó)? Con tags controlas qué versión le llega al teléfono.
2. ¿"Ficha pública local" era la tarjeta de captura para compartir, o una ficha de spot pública?
3. ¿Qué dirección https tendrá tu servidor de mapas?
4. ¿Prefieres OSM como fuente de cuerpos de agua o una lista propia?
5. ¿Mantengo minSdk 26 (Android 8)?
6. ¿Agrego números de emergencia verificados a los avisos?
