# Marea: pipeline, motor y validación

## Qué hay

1. `tools/tides/fit_harmonics.py` (Python, UTide 0.4.0): ajusta constantes armónicas a una serie horaria y escribe un JSON versionado (`app-pesca/tide-station` v1) con fuente, fecha, configuración y error de validación (hold-out del último año).
2. `core/src/main/kotlin/cl/apppesca/core/tides` (Kotlin, módulo `core`): altura en un instante, pleamares y bajamares, tiempo al próximo cambio, **fuerza** (rango del ciclo en m + velocidad en cm/h), desfases por estación secundaria o ajuste manual, y etiqueta de precisión por distancia (10, 30 y 80 km, configurable en `config/app-config.json`).
3. Validación sintética de punta a punta: `tools/tides/make_crosscheck.py` crea una serie con constantes conocidas (SINTÉTICO, NO REAL), la ajusta con el script y deja fixtures; `core/src/test/kotlin/cl/apppesca/core/tides/CrosscheckTest.kt` predice con el motor Kotlin y compara.

## Correr la validación sintética

```bash
pip install -r tools/requirements.txt
python3 tools/tides/make_crosscheck.py core/src/test/resources
./gradlew :core:test -PskipApp=true
python3 -m pytest -q tools/tests
```

Resultado en el entorno de desarrollo (14-12-2026): motor Kotlin frente a UTide < 1 mm; frente a la verdad sintética RMS < 3 cm; extremos < 10 min y < 15 cm; M2 recuperada 2,0998 m / 115,00° (verdad 2,10 m / 115°).

## Estaciones reales (automático)

El workflow `mareas` de GitHub Actions corre `tools/tides/estaciones_chile.py`: baja las series horarias de UHSLC de Chile, ajusta constantes, calcula el cero (marea más baja en 19 años, aprox. del NRS) y las valida contra el mareógrafo IOC más cercano. Después suma los mareógrafos IOC sin estación UHSLC cerca, con sus últimos meses. Resultados en `docs/mareas-validacion.md` y `docs/mareas-validacion-ioc.md`. El servidor revisa a diario el error contra lo medido (`/mareas/validacion.json`).

## Manual: serie real de UHSLC (estación 684, Puerto Montt)

No pude descargar la serie desde mi entorno (el host estaba bloqueado). Pasos:

1. Abre la ficha de la estación 684 en https://uhslc.soest.hawaii.edu/ y copia **latitud y longitud** de la estación y el enlace al CSV horario *research quality*. Suele tener la forma
   `https://uhslc.soest.hawaii.edu/data/csv/rqds/pacific/hourly/h684a.csv` (verifica la letra final y la carpeta en la ficha).
2. Descarga y ajusta:

```bash
curl -L -o /tmp/h684.csv "<URL DEL CSV HORARIO>"
python3 tools/tides/fit_harmonics.py --input /tmp/h684.csv --format uhslc-csv \
  --station-id uhslc-684-puerto-montt --name "Puerto Montt (UHSLC 684)" \
  --lat <LAT> --lon <LON> --status real \
  --source-name "UHSLC, estación 684 Puerto Montt" \
  --source-url "<URL DE LA FICHA>" \
  --citation "Caldwell, P. C., M. A. Merrifield, P. R. Thompson (2015), Sea level measured by tide gauges from global oceans — the Joint Archive for Sea Level holdings (NCEI Accession 0019568), Version 5.5, NOAA NCEI, doi:10.7289/V5V40S7W" \
  --years 19 --holdout-days 365 \
  --out data/tides/stations/uhslc-684-puerto-montt.json
```

3. Revisa en el JSON `validation.rmseM` (esperable del orden de 0,1 a 0,2 m por efectos meteorológicos) y `validation.varianceExplainedPct`.
4. Al existir una estación `real`, la app deja de usar la sintética automáticamente.

## Validación contra el SHOA (criterio del documento)

Compara 20 o más pleamares y bajamares de la tabla del SHOA para Puerto Montt con lo que muestra la app (mismo día y hora):

- Hora: diferencia **menor a 10 min**.
- Altura: diferencia **menor a 15 cm**, **después** de restar el nivel medio, porque la app muestra alturas sobre el nivel medio mientras no tengas el desfase al nivel de reducción de sondas (NRS). Cuando lo tengas, pon `datum.chartDatumOffsetM` en el JSON (metros que hay que sumar al nivel medio para llegar al NRS) y la app mostrará alturas sobre NRS.
- No subas las tablas del SHOA al repositorio (`.gitignore` ignora carpetas `shoa*`).

## Estaciones secundarias y ajuste manual

- `data/tides/secondary/puntos.json`: puntos con desfase de hora (min), factor de altura y corrección (m) respecto de una estación de referencia. Vacío: no tengo desfases reales.
- En la ficha de un spot de mar, "Ajustar marea de este spot" guarda un desfase propio; la etiqueta pasa a "Ajustada por ti".

## Fuentes con clave (opcionales, no activadas)

Stormglass y WorldTides pueden implementarse como otra `TideSource` (`core/.../tides/TideSource.kt`). Claves en `.env`, nunca en el repositorio.
