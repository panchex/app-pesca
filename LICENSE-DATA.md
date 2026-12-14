# Licencias de los datos

El código tiene su propia licencia (archivo `LICENSE`, MIT por defecto; cámbiala con `python3 tools/set_license.py`).
Los datos llevan las licencias y atribuciones de su fuente:

| Datos | Fuente | Licencia y atribución |
|---|---|---|
| Viento, ráfagas, oleaje | Open-Meteo.com | CC BY 4.0. Uso no comercial gratuito; para uso comercial revisar sus términos. |
| Series de nivel del mar para ajustar constantes | University of Hawaii Sea Level Center (UHSLC) | Citar: Caldwell, P. C., M. A. Merrifield, P. R. Thompson (2015), Sea level measured by tide gauges from global oceans — the Joint Archive for Sea Level holdings (NCEI Accession 0019568), Version 5.5, NOAA NCEI, doi:10.7289/V5V40S7W. |
| Mapas, lagos, ríos, candidatos a spots | OpenStreetMap | ODbL. "© colaboradores de OpenStreetMap". |
| Normativa de pesca recreativa | Sernapesca | Información pública. Mostrar fuente y fecha; no reemplaza la norma oficial. |
| Tablas de constituyentes de marea | UTide (Python) | MIT. |
| Catálogo de especies | Lista inicial propia | **POR VALIDAR POR EL DUEÑO.** Fotos solo con licencia libre (campo vacío por ahora). |

Datos que **no** se incluyen: tablas de marea del SHOA (no se redistribuyen).

Datos marcados en el repositorio:

- `SINTÉTICO, NO REAL`: estación de marea de prueba (`data/tides/stations/sintetica-prueba.json`).
- `EJEMPLO, NO REAL`: normativa, cuerpos de agua y paquetes de mapa de ejemplo.
- `POR VALIDAR POR EL DUEÑO`: catálogo de especies.
