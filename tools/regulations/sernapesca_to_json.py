"""Convierte la planilla de normativa de pesca recreativa (Sernapesca) al espejo JSON de la app.

No conozco el formato exacto del Excel vigente, así que las columnas se mapean con un archivo
de configuración (regulations/mapping.example.json). Ajusta el mapeo cuando tengas la planilla real.

Salida: data/regulations/real/<fecha>.json con schema app-pesca/regulations v1.

Ejemplo:
  python3 tools/regulations/sernapesca_to_json.py --input normativa.xlsx --sheet 0 \
      --mapping tools/regulations/mapping.example.json --source-date 2026-12-01 \
      --source-url https://www.sernapesca.cl --out data/regulations/real/2026-12-01.json
"""
from __future__ import annotations

import argparse
import csv
import json
import re
import unicodedata
from datetime import date, datetime
from pathlib import Path


def norm(s: str) -> str:
    return unicodedata.normalize("NFD", str(s)).encode("ascii", "ignore").decode().lower().strip()


def read_rows(path: Path, sheet: int | str = 0, header_row: int = 1) -> list[dict]:
    if path.suffix.lower() in (".csv", ".txt"):
        with open(path, encoding="utf-8-sig", newline="") as f:
            return list(csv.DictReader(f))
    import openpyxl  # solo si es Excel

    wb = openpyxl.load_workbook(path, data_only=True, read_only=True)
    ws = wb.worksheets[sheet] if isinstance(sheet, int) else wb[sheet]
    rows = list(ws.iter_rows(values_only=True))
    head = [str(h).strip() if h is not None else "" for h in rows[header_row - 1]]
    return [dict(zip(head, r)) for r in rows[header_row:] if any(v not in (None, "") for v in r)]


_MD = re.compile(r"^\s*(\d{1,2})[-/.](\d{1,2})\s*$")
_DMY = re.compile(r"^\s*(\d{1,2})[-/.](\d{1,2})[-/.](\d{4})\s*$")
_YMD = re.compile(r"^\s*(\d{4})-(\d{2})-(\d{2})")


def parse_date(v) -> str | None:
    """Devuelve 'MM-DD' (cada año) o 'YYYY-MM-DD' (fecha fija). Acepta fechas de Excel."""
    if v in (None, ""):
        return None
    if isinstance(v, (datetime, date)):
        return v.strftime("%Y-%m-%d")
    s = str(v)
    if m := _YMD.match(s):
        return f"{m[1]}-{m[2]}-{m[3]}"
    if m := _DMY.match(s):
        return f"{int(m[3]):04d}-{int(m[2]):02d}-{int(m[1]):02d}"
    if m := _MD.match(s):
        return f"{int(m[2]):02d}-{int(m[1]):02d}"
    raise ValueError(f"fecha no reconocida: {v!r}")


def num(v) -> float | None:
    if v in (None, ""):
        return None
    return float(str(v).replace(",", "."))


def convert(rows: list[dict], mapping: dict, source: dict) -> tuple[dict, list[str]]:
    cols = mapping["columns"]
    wmap = {norm(k): v for k, v in mapping["waterTypes"].items()}
    kmap = {norm(k): v for k, v in mapping["kinds"].items()}
    smap = {norm(k): v for k, v in mapping.get("species", {}).items()}
    rmap = {norm(k): v for k, v in mapping.get("regions", {}).items()}
    general = {norm(x) for x in mapping.get("generalBodyValues", ["", "general", "todos"])}
    rules, problems = [], []
    for i, r in enumerate(rows, start=2):
        g = lambda key: r.get(cols[key]) if cols.get(key) else None  # noqa: E731
        try:
            wt = wmap.get(norm(g("waterType") or ""))
            kind = kmap.get(norm(g("kind") or ""), "otra")
            if wt is None:
                raise ValueError(f"tipo de agua desconocido: {g('waterType')!r}")
            body = g("bodyName")
            sp = g("species")
            reg = g("region")
            rule = {
                "id": f"fila-{i}",
                "waterType": wt,
                "bodyName": None if body is None or norm(body) in general else str(body).strip(),
                "regionCode": rmap.get(norm(reg), reg) if reg else None,
                "section": (str(g("section")).strip() or None) if g("section") else None,
                "speciesId": smap.get(norm(sp), norm(sp).replace(" ", "-")) if sp and norm(sp) not in general else None,
                "kind": kind,
                "text": str(g("text") or "").strip(),
                "citation": str(g("citation") or "").strip(),
            }
            f, t = parse_date(g("from")), parse_date(g("to"))
            if f:
                rule["from"] = f
            if t:
                rule["to"] = t
            if (ms := num(g("minSizeCm"))) is not None:
                rule["minSizeCm"] = ms
            if (q := num(g("dailyQuota"))) is not None:
                rule["dailyQuota"] = int(q)
            rules.append(rule)
        except ValueError as e:
            problems.append(f"fila {i}: {e}")
    return {"schema": "app-pesca/regulations", "schemaVersion": 1, "status": "real", "source": source, "rules": rules}, problems


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--input", required=True)
    ap.add_argument("--sheet", default="0")
    ap.add_argument("--header-row", type=int, default=1)
    ap.add_argument("--mapping", required=True)
    ap.add_argument("--source-date", required=True, help="fecha de los datos de Sernapesca, YYYY-MM-DD")
    ap.add_argument("--source-url", default="https://www.sernapesca.cl")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    sheet = int(a.sheet) if a.sheet.isdigit() else a.sheet
    rows = read_rows(Path(a.input), sheet, a.header_row)
    mapping = json.loads(Path(a.mapping).read_text(encoding="utf-8"))
    out, problems = convert(rows, mapping, {"name": "Sernapesca", "url": a.source_url, "sourceDate": a.source_date})
    Path(a.out).write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"{len(out['rules'])} reglas escritas en {a.out}")
    for p in problems:
        print("AVISO:", p)


if __name__ == "__main__":
    main()
