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


# --- Contornos simplificados (para saber en qué región y provincia cae un spot, en el teléfono) ---

SHAPE_TOLERANCE = 0.005  # grados (~500 m)
MIN_RING_SPAN = 0.02     # se descartan islotes más chicos que esto (grados)


def _key(p: tuple[float, float]) -> tuple[float, float]:
    return (round(p[0], 7), round(p[1], 7))


def assemble_rings(members: list[dict]) -> list[list[tuple[float, float]]]:
    """Une las vías "outer" de una relación (con `out geom`) en anillos cerrados de (lon, lat)."""
    ways = []
    for m in members:
        if m.get("type") != "way" or m.get("role", "outer") not in ("outer", ""):
            continue
        pts = [(float(g["lon"]), float(g["lat"])) for g in m.get("geometry") or [] if g]
        if len(pts) >= 2:
            ways.append(pts)
    rings: list[list[tuple[float, float]]] = []
    while ways:
        ring = ways.pop(0)
        changed = True
        while _key(ring[0]) != _key(ring[-1]) and changed:
            changed = False
            for i, w in enumerate(ways):
                if _key(w[0]) == _key(ring[-1]):
                    ring = ring + w[1:]
                elif _key(w[-1]) == _key(ring[-1]):
                    ring = ring + w[-2::-1]
                elif _key(w[-1]) == _key(ring[0]):
                    ring = w[:-1] + ring
                elif _key(w[0]) == _key(ring[0]):
                    ring = w[:0:-1] + ring
                else:
                    continue
                ways.pop(i)
                changed = True
                break
        if _key(ring[0]) == _key(ring[-1]) and len(ring) >= 4:
            rings.append(ring)
    return rings


def _perp(p, a, b) -> float:
    (x, y), (x1, y1), (x2, y2) = p, a, b
    dx, dy = x2 - x1, y2 - y1
    if dx == 0 and dy == 0:
        return ((x - x1) ** 2 + (y - y1) ** 2) ** 0.5
    return abs(dy * x - dx * y + x2 * y1 - y2 * x1) / (dx * dx + dy * dy) ** 0.5


def simplify(pts: list[tuple[float, float]], tol: float) -> list[tuple[float, float]]:
    """Douglas-Peucker sin recursión."""
    if len(pts) < 3:
        return pts
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        best, idx = 0.0, -1
        for i in range(a + 1, b):
            d = _perp(pts[i], pts[a], pts[b])
            if d > best:
                best, idx = d, i
        if idx >= 0 and best > tol:
            keep[idx] = True
            stack += [(a, idx), (idx, b)]
    return [p for p, k in zip(pts, keep) if k]


def shape_of(rel_el: dict, tol: float = SHAPE_TOLERANCE) -> list[list[list[float]]]:
    out = []
    for ring in assemble_rings(rel_el.get("members", [])):
        xs = [p[0] for p in ring]
        ys = [p[1] for p in ring]
        if max(xs) - min(xs) < MIN_RING_SPAN and max(ys) - min(ys) < MIN_RING_SPAN:
            continue
        # Se simplifica el anillo partido en dos para que el primer y el último punto no se pierdan.
        h = len(ring) // 2
        r = simplify(ring[: h + 1], tol)[:-1] + simplify(ring[h:], tol)
        if len(r) >= 4:
            out.append([[round(x, 4), round(y, 4)] for x, y in r])
    return out


def add_shapes(data: dict, fetch=None, max_failures: int = 2, deadline_s: float = 720, clock=None) -> int:
    """
    Agrega "rings" a cada región y provincia. Una consulta por región. Devuelve cuántas zonas quedaron con contorno.
    Si Overpass falla [max_failures] veces seguidas o se pasa [deadline_s], se detiene: la app usa los rectángulos.
    """
    import time
    fetch = fetch or (lambda q: overpass.run_query_any(q, timeout=300, attempts=2))
    clock = clock or time.monotonic
    start = clock()
    n = 0
    failures = 0
    for r in data["regions"]:
        if failures >= max_failures or clock() - start > deadline_s:
            print("Overpass no responde: se dejan los rectángulos para las regiones que faltan", file=sys.stderr)
            break
        ids = [r["id"][1:]] + [p["id"][1:] for p in r["provinces"]]
        try:
            res = fetch("[out:json][timeout:240];rel(id:" + ",".join(ids) + ");out geom;")
            failures = 0
        except Exception as e:  # sin contorno: la app usa el rectángulo
            failures += 1
            print(f"Sin contornos para {r['name']}: {e}", file=sys.stderr)
            continue
        by_id = {f"r{el['id']}": el for el in res.get("elements", []) if el.get("type") == "relation"}
        for z in [r, *r["provinces"]]:
            el = by_id.get(z["id"])
            rings = shape_of(el) if el else []
            if rings:
                z["rings"] = rings
                n += 1
        time.sleep(2)
    return n


def main(argv: list[str]) -> int:
    args = [a for a in argv[1:] if not a.startswith("--")]
    out = Path(args[0]) if args else Path("data/maps/zones/chile-zonas.json")
    data = build(overpass.run_query_any(QUERY, timeout=660))
    n_reg = len(data["regions"])
    n_prov = sum(len(r["provinces"]) for r in data["regions"])
    if n_reg < MIN_REGIONS:
        print(f"Solo {n_reg} regiones: no se escribe el archivo", file=sys.stderr)
        return 1
    out.parent.mkdir(parents=True, exist_ok=True)
    # Primero la lista con rectángulos (si los contornos fallan o se cortan, la lista ya quedó escrita).
    out.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    if "--sin-contornos" not in argv:
        print(f"{add_shapes(data)} zonas con contorno", file=sys.stderr)
        out.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{n_reg} regiones, {n_prov} provincias -> {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
