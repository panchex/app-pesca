"""Regiones y provincias de Chile con su rectángulo (bbox), desde OpenStreetMap vía Overpass.

Genera data/maps/zones/chile-zonas.json, que la app usa para la lista desplegable
"región > provincias" de la descarga de mapas sin conexión. No se escribe a mano: si Overpass no
responde, no se genera nada y la app muestra que la lista no está disponible.

Uso:  python3 tools/maps/build_zones.py [salida.json]
Datos © colaboradores de OpenStreetMap (ODbL).
"""
from __future__ import annotations

import json
import sys
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "osm"))
import overpass  # noqa: E402

SCHEMA = "app-pesca/zones-v1"
MIN_REGIONS = 16

# Por cada región (admin_level 4, código ISO CL-xx): primero la región y después sus provincias
# (admin_level 6), que son las que la región lista como "subarea" o cuya capital está dentro de ella.
QUERY = """
[out:json][timeout:300];
rel["boundary"="administrative"]["admin_level"="4"]["ISO3166-2"~"^CL-"]->.regs;
foreach.regs->.r(
  .r out tags bb;
  rel(r.r:"subarea")["boundary"="administrative"]["admin_level"="6"];
  out tags bb;
);
"""

# Orden geográfico de norte a sur (códigos ISO 3166-2:CL). Las islas oceánicas estiran el
# recuadro de Valparaíso, por eso no se ordena solo por latitud.
NORTE_A_SUR = ["CL-AP", "CL-TA", "CL-AN", "CL-AT", "CL-CO", "CL-VS", "CL-RM", "CL-LI",
               "CL-ML", "CL-NB", "CL-BI", "CL-AR", "CL-LR", "CL-LL", "CL-AI", "CL-MA"]


def _bbox(el: dict) -> dict | None:
    b = el.get("bounds")
    if not b:
        return None
    return {
        "south": round(float(b["minlat"]), 4),
        "west": round(float(b["minlon"]), 4),
        "north": round(float(b["maxlat"]), 4),
        "east": round(float(b["maxlon"]), 4),
    }


def _name(tags: dict) -> str:
    return tags.get("name:es") or tags.get("name") or ""


def parse(result: dict) -> list[dict]:
    """Agrupa la salida de QUERY en regiones con sus provincias (orden norte a sur)."""
    regions: list[dict] = []
    current: dict | None = None
    for el in result.get("elements", []):
        tags = el.get("tags", {})
        bbox = _bbox(el)
        if el.get("type") != "relation" or bbox is None or not _name(tags):
            continue
        level = tags.get("admin_level")
        if level == "4":
            current = {"id": f"r{el['id']}", "name": _name(tags), "ref": tags.get("ISO3166-2"), "bbox": bbox, "provinces": []}
            regions.append(current)
        elif level == "6" and current is not None:
            pid = f"r{el['id']}"
            if all(p["id"] != pid for p in current["provinces"]):
                current["provinces"].append({"id": pid, "name": _name(tags), "bbox": bbox})
    for r in regions:
        r["provinces"].sort(key=lambda p: -p["bbox"]["north"])
    def orden(r):
        ref = r.get("ref")
        return (NORTE_A_SUR.index(ref), 0.0) if ref in NORTE_A_SUR else (len(NORTE_A_SUR), -r["bbox"]["north"])
    regions.sort(key=orden)
    return regions


def build(result: dict) -> dict:
    regions = parse(result)
    return {
        "schema": SCHEMA,
        "source": "OpenStreetMap vía Overpass API (límites administrativos, admin_level 4 y 6)",
        "generatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "attribution": "© colaboradores de OpenStreetMap (ODbL)",
        "regions": regions,
    }


def main(argv: list[str]) -> int:
    out = Path(argv[1]) if len(argv) > 1 else Path("data/maps/zones/chile-zonas.json")
    data = build(overpass.run_query_any(QUERY, timeout=660))
    n_reg = len(data["regions"])
    n_prov = sum(len(r["provinces"]) for r in data["regions"])
    if n_reg < MIN_REGIONS:
        print(f"Solo {n_reg} regiones: no se escribe el archivo", file=sys.stderr)
        return 1
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"{n_reg} regiones, {n_prov} provincias -> {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
