"""Lagos, lagunas y ríos con nombre de una región, para el autocompletar (RF-1.2).

Genera data/waterbodies/real/<region>.json con {id, name, type, regionCode, commune}.
La comuna se asigna por punto en polígono contra los límites comunales (admin_level=8) de OSM,
para distinguir nombres repetidos (por ejemplo, dos "Laguna Verde").

Ejemplo:
  python3 tools/osm/waterbodies.py --region CL-LL --out data/waterbodies/real/CL-LL.json
"""
from __future__ import annotations

import argparse
import json
from datetime import datetime, timezone

try:
    from overpass import element_point, point_in_ring, relation_rings, run_query
except ImportError:
    from .overpass import element_point, point_in_ring, relation_rings, run_query


def query_water(region_iso: str) -> str:
    return f"""[out:json][timeout:300];
area["ISO3166-2"="{region_iso}"]->.r;
(
  nwr["natural"="water"]["water"~"^(lake|lagoon|reservoir|pond)$"]["name"](area.r);
  way["waterway"="river"]["name"](area.r);
  relation["waterway"="river"]["name"](area.r);
);
out center tags;"""


def query_communes(region_iso: str) -> str:
    return f"""[out:json][timeout:300];
area["ISO3166-2"="{region_iso}"]->.r;
relation["boundary"="administrative"]["admin_level"="8"](area.r);
out geom tags;"""


def water_type(tags: dict) -> str | None:
    if tags.get("waterway") == "river":
        return "rio"
    if tags.get("natural") == "water":
        return "lago"
    return None


def build(water_json: dict, communes_json: dict, region_iso: str) -> dict:
    communes = [(el.get("tags", {}).get("name"), relation_rings(el)) for el in communes_json.get("elements", [])]
    items: dict[tuple[str, str, str | None], dict] = {}
    for el in water_json.get("elements", []):
        tags = el.get("tags", {})
        name = tags.get("name")
        t = water_type(tags)
        pt = element_point(el)
        if not name or not t or not pt:
            continue
        lat, lon = pt
        commune = next((n for n, rings in communes if any(point_in_ring(lon, lat, r) for r in rings)), None)
        key = (name, t, commune)
        if key in items:  # un río aparece en muchos tramos: se deja uno por comuna
            continue
        items[key] = {"id": f"osm-{el['type']}-{el['id']}", "name": name, "type": t, "regionCode": region_iso, "commune": commune}
    return {
        "schema": "app-pesca/waterbodies",
        "status": "real",
        "source": {"name": "OpenStreetMap vía Overpass", "license": "ODbL", "attribution": "© colaboradores de OpenStreetMap", "date": datetime.now(timezone.utc).date().isoformat()},
        "items": sorted(items.values(), key=lambda x: (x["name"], x["commune"] or "")),
    }


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--region", required=True, help="código ISO 3166-2, por ejemplo CL-LL")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    out = build(run_query(query_water(a.region)), run_query(query_communes(a.region)), a.region)
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
    print(f"{len(out['items'])} cuerpos de agua escritos en {a.out}")


if __name__ == "__main__":
    main()
