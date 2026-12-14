# @app-pesca/tide-engine

Motor de predicción de marea en TypeScript, independiente de la interfaz.

- Síntesis armónica compatible con UTide (fase de Greenwich, corrección nodal exacta).
- `findExtremes`, `tideState` (altura, tendencia, velocidad en cm/h, rango del ciclo, minutos al próximo cambio), `series`, `nextExtremes`.
- Desfases (`withOffset`) por estación secundaria o ajuste manual, y `resolveSpotTide` con etiqueta de precisión por distancia.

Las rutinas `ut_astron` y `FUV` y las tablas de constituyentes (`src/ut_constants.json`) provienen de
UTide (Python), © Wesley Bowman y colaboradores, licencia MIT; basado en UTide para MATLAB de D. Codiga (2011).

Pruebas: `npm test` (incluye la validación cruzada con datos SINTÉTICOS generados por `tools/tides/make_crosscheck.py`).
