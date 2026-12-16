# Estado del proyecto (15-12-2026)

App de pesca para Android nativo (Kotlin + Jetpack Compose), repo público `panchex/app-pesca`. Este archivo reemplaza a `ENTREGA.md` como estado vigente.

## Resumen

- La app compila en GitHub Actions y la versión de prueba **0.1.13** está publicada en la pre-release `debug-latest`. El dueño la instaló y la probó en su teléfono (0.1.11 en adelante).
- Al abrir, la app de prueba busca versión nueva, la baja sola y abre el instalador de Android (desde la 0.1.13).
- Núcleo Kotlin: 87 pruebas JUnit pasan. Herramientas Python: 17 pruebas pasan.
- El release firmado (`v*`) nunca se ha corrido: faltan los Secrets del keystore.
- Fase 2 (servidor): corren la API (solo `/api/health`), PostgreSQL + PostGIS, los archivos con rangos (`/mapas` y `/updates`) y 72 mapas por región y provincia. Cuentas y respaldo en la nube: sin hacer. Detalle y pruebas en `docs/server.md`.

## Por hito

| Hito | Estado | Probado |
|---|---|---|
| Proyecto Gradle `core` + `app`, Room, tema, respaldo export/import | Hecho | `core` con pruebas; el dueño abrió la app. Export/import no probado en teléfono |
| Mapa | Hecho | En línea con OpenFreeMap (se puede apagar en Ajustes), cae al mapa básico de Chile incluido en el APK si falla. Visto en el teléfono |
| Mapas sin conexión por región › provincia | Hecho | 16 regiones y 56 provincias desde OpenStreetMap. En el teléfono una descarga de provincia avanzaba al 58 %; no se vio terminar |
| Spots (privados, con sus capturas) | Hecho | Lógica con pruebas; pantallas vistas en el teléfono |
| Capturas (foto sin GPS, Guardar sin compartir) | Hecho | Lógica y limpieza de EXIF con pruebas; cámara sin probar en teléfono |
| Marea (motor armónico Kotlin) | Hecho | Igual a UTide en Python (< 1 mm) con datos sintéticos. **Sin constantes reales todavía** |
| Viento y oleaje (Open-Meteo) | Hecho | Con respuestas simuladas; la API real no se llamó desde las pruebas |
| Sol, luna, normativa (gris a los 45 días) | Hecho | Con pruebas |
| Alertas | Hecho | Motor con pruebas; avisos de WorkManager sin probar en teléfono |
| Viajes y gastos | Hecho | Con pruebas; pantallas sin revisar en teléfono |
| Tarjeta para compartir captura | Hecho | Sin EXIF ni lugar, con prueba |
| Interfaz (flecha volver, Guardar, confirmaciones, estados vacíos) | Hecho en ronda 2 | Solo parte vista en el teléfono |
| Autoactualización de la versión de prueba | Hecho | 0.1.11 → 0.1.12 confirmado por el dueño. Descarga automática de 0.1.13 sin probar |
| Release firmado `v*` y su autoactualización | Hecho en código | Nunca corrido |
| Fase 2 servidor: base, API de salud, archivos con rangos, mapas y espejo de updates | Hecho | Probado por el dominio público (`docs/server.md`) |
| Fase 2 cuentas y respaldo en la nube | Sin hacer | |

## Servidor (agente LXC)

- Corre en un LXC del dueño. La sincronización con GitHub es un timer de systemd cada 2 min (sin runner), con rollback si el despliegue falla.
- `/mapas/index.json` lista 16 regiones y 56 provincias, con tamaño y sha256 reales. Magallanes es la región más grande (103 MB). Total: unos 1,2 GB.
- `/updates/<canal>/update.json` y el APK se copian de las Releases cada 10 min, verificando tamaño y sha256. Canal `debug` ya espejado (0.1.14); `stable` sin Release todavía.
- Sin probar: una actualización completa de la app contra el servidor desde un teléfono.
- Pendiente del lado del servidor: respaldo de la base con prueba de restauración, Node 22, glyphs y sprites de los mapas, y cuentas (RF-20) y respaldo (RF-21).

## Dato real o de ejemplo

| Dato | Estado |
|---|---|
| Constantes de marea | SINTÉTICO, NO REAL. Falta correr el pipeline con la serie de UHSLC 684 (`docs/marea.md`) |
| Normativa | EJEMPLO, NO REAL |
| Cuerpos de agua | EJEMPLO, NO REAL |
| Especies | 35, POR VALIDAR por el dueño, sin fotos |
| Spots base | Lista vacía; el script de candidatos desde OpenStreetMap existe, sin publicar |
| Regiones y provincias para mapas | Reales (OpenStreetMap), generadas en CI |
| Mapa en línea | Real (OpenFreeMap, datos OpenStreetMap) |

No hay tablas del SHOA en el repo.

## Decisiones tomadas

- Solo Android nativo: Kotlin, Compose, MVVM; módulos `core` (JVM puro) y `app`.
- Repo público; la app se actualiza desde GitHub Releases. La versión de prueba usa una llave de prueba pública (`config/debug-test.keystore`); el release usa la llave de los Secrets.
- Versión de prueba en cada push a `main` (`0.1.<n>-prueba`); release solo con tag `vX.Y.Z`.
- Fuerza de marea = rango del ciclo (m) + velocidad (cm/h). Normativa en gris a los 45 días.
- Mapa en línea con OpenFreeMap: cada descarga sin conexión la pide el usuario, máximo 3.000 teselas y 50 MB, por sus condiciones de uso.
- Licencia MIT, sin anuncios ni analítica.
- Dos agentes: app en sandbox y servidor en un LXC del dueño, con GitHub de puente (`CLAUDE.md`).

## Pendiente o sin decidir

- **Mapas propios: en conversación, sin decidir.** Orden de preferencia del dueño: Proxmox propio, luego una nube con plan gratis, y si no, seguir con OpenFreeMap. Nada empezado del lado de la app.
- Pasar el repo a privado: rompe la autoactualización (baja de las Releases públicas). Salidas escritas en `docs/HANDOFF-LXC.md` (3c); nada cambiado aún.
- Crear los 4 Secrets del keystore y publicar el primer release `v0.x`.
- Constantes reales de marea y validación contra el SHOA (correo al SHOA en `docs/correo-shoa.md`).
- Normativa, cuerpos de agua, especies y spots base reales.
- Etiquetas de texto en el mapa sin conexión (necesitan fuentes locales).
- Pruebas instrumentadas de Android: no hay.
- `docs/mapas.md` describe el plan anterior (paquetes por provincia desde un servidor propio); el mapa actual usa OpenFreeMap.
- Fase 2: cuentas, respaldo en la nube y lo demás (ver `docs/HANDOFF-LXC.md`). Proveedor de correo y respaldo externo los define el dueño.
