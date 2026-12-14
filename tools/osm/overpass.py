"""Cliente mínimo de Overpass (OpenStreetMap). Sin claves. Datos © colaboradores de OSM (ODbL).

Uso responsable: una consulta a la vez, con pausa entre llamadas. El User-Agent es genérico
(no incluye datos personales).
"""
from __future__ import annotations

import json
import time
import urllib.parse
import urllib.request

DEFAULT_ENDPOINT = "https://overpass-api.de/api/interpreter"
USER_AGENT = "app-pesca-tools/0.1 (+https://github.com/)"


def run_query(query: str, endpoint: str = DEFAULT_ENDPOINT, timeout: int = 180, pause_s: float = 2.0) -> dict:
    data = urllib.parse.urlencode({"data": query}).encode()
    req = urllib.request.Request(endpoint, data=data, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        out = json.loads(r.read().decode("utf-8"))
    time.sleep(pause_s)
    return out


def element_point(el: dict) -> tuple[float, float] | None:
    """(lat, lon) de un nodo, o el centro de una vía/relación pedida con `out center`."""
    if "lat" in el and "lon" in el:
        return float(el["lat"]), float(el["lon"])
    c = el.get("center")
    if c:
        return float(c["lat"]), float(c["lon"])
    return None


def point_in_ring(lon: float, lat: float, ring: list[tuple[float, float]]) -> bool:
    inside = False
    j = len(ring) - 1
    for i in range(len(ring)):
        xi, yi = ring[i]
        xj, yj = ring[j]
        if (yi > lat) != (yj > lat) and lon < (xj - xi) * (lat - yi) / (yj - yi + 1e-300) + xi:
            inside = not inside
        j = i
    return inside


def relation_rings(el: dict) -> list[list[tuple[float, float]]]:
    """Anillos exteriores de una relación pedida con `out geom` (aproximación: une los 'outer')."""
    rings: list[list[tuple[float, float]]] = []
    for m in el.get("members", []):
        if m.get("role") == "outer" and m.get("geometry"):
            rings.append([(p["lon"], p["lat"]) for p in m["geometry"]])
    return rings
