"""Candidatos a spots base desde OpenStreetMap (RF-10.3).

IMPORTANTE: el resultado son CANDIDATOS SIN VALIDAR. No se publican en la app como spots
validados. El dueño los revisa uno a uno y solo los aprobados pasan a data/spots-base/validated.json.

Busca en un rectángulo:
  - lugares marcados para pesca (leisure=fishing)
  - muelles y espigones (man_made=pier, man_made=breakwater, man_made=groyne)
  - rampas de botes (leisure=slipway)
  - estacionamientos a menos de N metros del agua (acceso por camino)

Ejemplo (Llanquihue, aproximado):
  python3 tools/osm/spot_candidates.py --bbox -41.9,-73.6,-40.9,-72.2 --out /tmp/candidatos-llanquihue.geojson
"""
from __future__ import annotations

import argparse
import json
import math
from datetime import datetime, timezone

try:
    from overpass import element_point, run_query
except ImportError:  # al importarse como paquete en las pruebas
    from .overpass import element_point, run_query

KINDS = {
    ("leisure", "fishing"): "lugar-de-pesca",
    ("man_made", "pier"): "muelle",
    ("man_made", "breakwater"): "espigon",
    ("man_made", "groyne"): "espigon",
    ("leisure", "slipway"): "rampa",
    ("amenity", "parking"): "estacionamiento-cerca-del-agua",
}


def build_query(bbox: tuple[float, float, float, float], parking_near_water_m: int = 150) -> str:
    s, w, n, e = bbox
    b = f"({s},{w},{n},{e})"
    return f"""[out:json][timeout:180];
(
  nwr["leisure"="fishing"]{b};
  nwr["man_made"~"^(pier|breakwater|groyne)$"]{b};
  nwr["leisure"="slipway"]{b};
)->.a;
(
  way["natural"="water"]{b};
  way["natural"="coastline"]{b};
  way["waterway"="river"]{b};
)->.agua;
nwr["amenity"="parking"](around.agua:{parking_near_water_m})->.p;
(.a; .p;);
out center tags;"""


def classify(tags: dict) -> str | None:
    for (k, v), kind in KINDS.items():
        if tags.get(k) == v:
            return kind
    return None


def to_candidates(overpass_json: dict, source_date: str | None = None) -> dict:
    """Convierte la respuesta de Overpass en GeoJSON de candidatos sin validar. Quita duplicados a < 30 m."""
    feats = []
    seen: list[tuple[float, float]] = []
    for el in overpass_json.get("elements", []):
        pt = element_point(el)
        tags = el.get("tags", {})
        kind = classify(tags)
        if not pt or not kind:
            continue
        lat, lon = pt
        if any(_dist_m(lat, lon, a, b) < 30 for a, b in seen):
            continue
        seen.append((lat, lon))
        feats.append({
            "type": "Feature",
            "geometry": {"type": "Point", "coordinates": [round(lon, 6), round(lat, 6)]},
            "properties": {
                "osmId": f"{el['type']}/{el['id']}",
                "kind": kind,
                "name": tags.get("name"),
                "status": "candidato-sin-validar",
            },
        })
    return {
        "type": "FeatureCollection",
        "status": "candidato-sin-validar",
        "label": "CANDIDATOS SIN VALIDAR: no publicar como spots validados",
        "source": {"name": "OpenStreetMap vía Overpass", "license": "ODbL", "attribution": "© colaboradores de OpenStreetMap", "date": source_date or datetime.now(timezone.utc).date().isoformat()},
        "features": feats,
    }


def _dist_m(a_lat: float, a_lon: float, b_lat: float, b_lon: float) -> float:
    r = 6371000.0
    p1, p2 = math.radians(a_lat), math.radians(b_lat)
    dp, dl = p2 - p1, math.radians(b_lon - a_lon)
    h = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(h))


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--bbox", required=True, help="sur,oeste,norte,este (grados)")
    ap.add_argument("--parking-m", type=int, default=150)
    ap.add_argument("--endpoint", default=None)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    bbox = tuple(float(x) for x in a.bbox.split(","))
    if len(bbox) != 4:
        raise SystemExit("--bbox necesita 4 números")
    q = build_query(bbox, a.parking_m)  # type: ignore[arg-type]
    data = run_query(q, a.endpoint) if a.endpoint else run_query(q)
    out = to_candidates(data)
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
    print(f"{len(out['features'])} candidatos SIN VALIDAR escritos en {a.out}")


if __name__ == "__main__":
    main()
