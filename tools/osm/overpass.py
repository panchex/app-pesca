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
# Servidores públicos alternativos de Overpass (mismos datos de OSM). Se prueban en orden si el anterior falla.
FALLBACK_ENDPOINTS = (
    "https://overpass.kumi.systems/api/interpreter",
    "https://overpass.private.coffee/api/interpreter",
    "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
)
USER_AGENT = "app-pesca-tools/0.1 (+https://github.com/)"


def run_query(query: str, endpoint: str = DEFAULT_ENDPOINT, timeout: int = 180, pause_s: float = 2.0) -> dict:
    data = urllib.parse.urlencode({"data": query}).encode()
    req = urllib.request.Request(endpoint, data=data, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        text = r.read().decode("utf-8", errors="replace")
    try:
        out = json.loads(text)
    except ValueError:
        import re
        plain = " ".join(re.sub(r"<[^>]+>", " ", text).split())
        i = plain.find("rror")
        raise ValueError("respuesta no JSON: " + (plain[max(0, i - 10):][:500] if i >= 0 else plain[-500:])) from None
    time.sleep(pause_s)
    return out


def run_query_any(query: str, endpoints=None, timeout: int = 180, attempts: int = 3, wait_s: float = 30.0) -> dict:
    """Como run_query, pero prueba varios servidores. Lanza el último error si todos fallan."""
    import sys
    last: Exception | None = None
    for ep in endpoints or (DEFAULT_ENDPOINT, *FALLBACK_ENDPOINTS):
        for intento in range(attempts):
            try:
                return run_query(query, endpoint=ep, timeout=timeout)
            except Exception as e:  # red, HTTP 429/502/504, JSON incompleto
                print(f"Overpass {ep} falló (intento {intento + 1}): {e}", file=sys.stderr)
                last = e
                if intento + 1 < attempts:
                    time.sleep(wait_s * (intento + 1))
    raise last if last else RuntimeError("sin servidores Overpass")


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
