"""Regiones y provincias de Chile con su rectángulo (bbox), desde OpenStreetMap vía Overpass.

Genera data/maps/zones/chile-zonas.json, que la app usa para la lista desplegable
"región > provincias" de la descarga de mapas sin conexión. No se escribe a mano. Si Overpass no
responde, se usa el último archivo bueno (--previo); sin él, no se genera nada y la app muestra que la
lista no está disponible.

Uso:  python3 tools/maps/build_zones.py [salida.json] [--previo anterior.json] [--sin-contornos]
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


def add_shapes(data: dict, fetch=None, max_failures: int = 6, deadline_s: float = 720, clock=None,
               sleep=None, tries_per_region: int = 3) -> int:
    """
    Agrega "rings" a cada región y provincia. Una consulta por región. Devuelve cuántas zonas quedaron con contorno.
    Overpass a veces limita por exceso de consultas: una región que falla se reintenta al final de la cola (hasta
    [tries_per_region] veces) con una pausa creciente. Se detiene tras [max_failures] fallas seguidas o al pasar
    [deadline_s]; lo que falte sale del archivo anterior (ver fill_from_previous) o queda con su rectángulo.
    """
    import time
    fetch = fetch or (lambda q: overpass.run_query_any(q, timeout=120, attempts=1))
    clock = clock or time.monotonic
    sleep = sleep or time.sleep
    start = clock()
    n = 0
    failures = 0
    queue = [(r, 0) for r in data["regions"]]
    while queue:
        if failures >= max_failures or clock() - start > deadline_s:
            print("Overpass no responde: se dejan sin contorno las regiones que faltan", file=sys.stderr)
            break
        r, tries = queue.pop(0)
        ids = [r["id"][1:]] + [p["id"][1:] for p in r["provinces"]]
        try:
            res = fetch("[out:json][timeout:240];rel(id:" + ",".join(ids) + ");out geom;")
            failures = 0
        except Exception as e:  # se reintenta al final; si no, la app usa el rectángulo
            failures += 1
            print(f"Sin contornos para {r['name']} (intento {tries + 1}): {e}", file=sys.stderr)
            if tries + 1 < tries_per_region:
                queue.append((r, tries + 1))
            sleep(min(60, 10 * failures))
            continue
        by_id = {f"r{el['id']}": el for el in res.get("elements", []) if el.get("type") == "relation"}
        for z in [r, *r["provinces"]]:
            el = by_id.get(z["id"])
            rings = shape_of(el) if el else []
            if rings:
                z["rings"] = rings
                n += 1
        sleep(2)
    return n


# --- Archivo anterior (el último bueno): respaldo cuando Overpass falla ---

def _zones(data: dict):
    for r in data.get("regions", []):
        yield r
        yield from r.get("provinces", [])


def count_rings(data: dict) -> int:
    return sum(1 for z in _zones(data) if z.get("rings"))


def load_previous(path: Path | None) -> dict | None:
    """Lee el archivo anterior si existe y es válido (esquema correcto y las 16 regiones)."""
    if not path or not path.is_file():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    if data.get("schema") != SCHEMA or len(data.get("regions", [])) < MIN_REGIONS:
        return None
    return data


def fill_from_previous(data: dict, prev: dict | None) -> int:
    """Copia el contorno del archivo anterior a cada zona que quedó sin él (mismo id de OSM). Devuelve cuántas."""
    if not prev:
        return 0
    old = {z["id"]: z["rings"] for z in _zones(prev) if z.get("rings")}
    n = 0
    for z in _zones(data):
        if not z.get("rings") and z["id"] in old:
            z["rings"] = old[z["id"]]
            n += 1
    return n


def _write(out: Path, data: dict) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")


def _option(argv: list[str], name: str) -> str | None:
    for i, a in enumerate(argv):
        if a == name and i + 1 < len(argv):
            return argv[i + 1]
        if a.startswith(name + "="):
            return a.split("=", 1)[1]
    return None


BUDGET_S = 900  # todo el script cabe en ~15 min, dentro del paso de 20 min del workflow


def main(argv: list[str], query=None, fetch=None, clock=None) -> int:
    """
    --previo ARCHIVO: el último chile-zonas.json bueno. Si Overpass no entrega la lista, se usa la de ese
    archivo; los contornos que no lleguen también salen de él.
    """
    import time
    clock = clock or time.monotonic
    start = clock()
    # Un intento por servidor (4 servidores, 3 min cada uno): si ninguno responde, se usa el anterior.
    query = query or (lambda q: overpass.run_query_any(q, timeout=180, attempts=1))
    prev_arg = _option(argv, "--previo")
    rest, skip = [], False
    for a in argv[1:]:
        if skip:
            skip = False
            continue
        if a == "--previo":
            skip = True
            continue
        if not a.startswith("--"):
            rest.append(a)
    out = Path(rest[0]) if rest else Path("data/maps/zones/chile-zonas.json")
    prev = load_previous(Path(prev_arg)) if prev_arg else None

    try:
        data = build(query(QUERY))
    except Exception as e:
        print(f"Overpass no entregó la lista: {e}", file=sys.stderr)
        data = None
    if data is None or len(data["regions"]) < MIN_REGIONS:
        if not prev:
            print("Sin lista de regiones y sin archivo anterior: no se escribe nada", file=sys.stderr)
            return 1
        # La lista de regiones y provincias casi no cambia: se usa la anterior y se intentan igual los contornos.
        print("Se usa la lista del archivo anterior", file=sys.stderr)
        data = json.loads(json.dumps(prev))
    n_reg = len(data["regions"])
    n_prov = sum(len(r["provinces"]) for r in data["regions"])
    # Primero la lista con rectángulos (si los contornos fallan o se cortan, la lista ya quedó escrita).
    fill_from_previous(data, prev)
    _write(out, data)
    if "--sin-contornos" not in argv:
        for z in _zones(data):  # se piden de nuevo; lo que no llegue vuelve a salir del anterior
            z.pop("rings", None)
        restante = max(0.0, BUDGET_S - (clock() - start))
        nuevos = add_shapes(data, fetch=fetch, deadline_s=min(720.0, restante), clock=clock)
        viejos = fill_from_previous(data, prev)
        print(f"{nuevos} zonas con contorno nuevo, {viejos} del archivo anterior", file=sys.stderr)
        _write(out, data)
    print(f"{n_reg} regiones, {n_prov} provincias, {count_rings(data)} con contorno -> {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
