# Mareas: estaciones reales y validación contra lo medido

Generado 2026-12-19 05:38 UTC por `tools/tides/estaciones_chile.py` (workflow `mareas`).

- Constantes: ajuste UTide a la serie horaria de UHSLC (hasta 6 años; UTide corrige el ciclo nodal); hold-out = error contra el último año que el ajuste no vio.
- Validación: predicho menos medido en el mareógrafo IOC más cercano (≤ 5 km), últimos 30 días, sin el nivel medio de la ventana.
  Incluye el efecto del viento y la presión, que ninguna tabla predice.
- Cero: marea más baja calculada en 19 años (aprox. del NRS del SHOA, no oficial).

Antes (estación `sintetica-prueba`, la que usaba la app) contra el mismo mareógrafo de Puerto Montt: RMS altura 1.117 m, hora de pleamar/bajamar 83.1 min de media (máx 120.0 min).

| Estación | UHSLC | IOC | RMS altura (m) | Hora pleamar/bajamar media (min) | Máx (min) | Hold-out RMS (m) | Cero (m) | Nota |
|---|---|---|---|---|---|---|---|---|
| Arica | 83 | enap | 0.045 | 10.2 | 30.0 | 0.1231 | 0.65 |  |
| Antofagasta | 80 | anto | 0.034 | 6.7 | 80.0 | 0.1565 | 0.71 |  |
| Caldera | 88 | cald | 0.044 | 6.6 | 30.0 | 0.1308 | 0.75 |  |
| Valparaiso | 81 | valp | 0.059 | 6.0 | 20.0 | 0.1306 | 0.85 |  |
| Juan Fernandez | 21 | juan | 0.049 | 6.6 | 30.0 | 0.0757 | 0.65 |  |
| Puerto Montt | 684 | pmon | 0.113 | 15.7 | 70.0 | 0.1398 | 3.75 |  |
