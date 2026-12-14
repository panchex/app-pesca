"""Pruebas de los scripts OSM y de normativa con respuestas y planillas SINTÉTICAS (no reales)."""
import json
import sys
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "osm"))
sys.path.insert(0, str(ROOT / "regulations"))

import spot_candidates as sc  # noqa: E402
import waterbodies as wb  # noqa: E402
import sernapesca_to_json as sj  # noqa: E402

OVERPASS = {
    "elements": [
        {"type": "node", "id": 1, "lat": -41.5, "lon": -72.9, "tags": {"leisure": "fishing", "name": "Punto A"}},
        {"type": "way", "id": 2, "center": {"lat": -41.50001, "lon": -72.90001}, "tags": {"man_made": "pier"}},  # duplicado a < 30 m
        {"type": "way", "id": 3, "center": {"lat": -41.6, "lon": -73.0}, "tags": {"man_made": "pier", "name": "Muelle B"}},
        {"type": "node", "id": 4, "lat": -41.7, "lon": -73.1, "tags": {"amenity": "parking"}},
        {"type": "node", "id": 5, "lat": -41.8, "lon": -73.2, "tags": {"shop": "bakery"}},
    ]
}


def test_query_contiene_bbox_y_tipos():
    q = sc.build_query((-41.9, -73.6, -40.9, -72.2))
    assert "(-41.9,-73.6,-40.9,-72.2)" in q
    assert 'leisure"="fishing' in q and "slipway" in q and "around.agua:150" in q


def test_candidatos_sin_validar_y_sin_duplicados():
    out = sc.to_candidates(OVERPASS, "2026-12-14")
    assert out["status"] == "candidato-sin-validar"
    assert "SIN VALIDAR" in out["label"]
    kinds = [f["properties"]["kind"] for f in out["features"]]
    assert kinds == ["lugar-de-pesca", "muelle", "estacionamiento-cerca-del-agua"]
    assert all(f["properties"]["status"] == "candidato-sin-validar" for f in out["features"])
    assert out["source"]["license"] == "ODbL"


def square(lon0, lat0, d=0.1):
    return [{"lon": lon0, "lat": lat0}, {"lon": lon0 + d, "lat": lat0}, {"lon": lon0 + d, "lat": lat0 + d}, {"lon": lon0, "lat": lat0 + d}, {"lon": lon0, "lat": lat0}]


def test_cuerpos_de_agua_con_comuna():
    water = {"elements": [
        {"type": "way", "id": 10, "center": {"lat": -41.05, "lon": -73.05}, "tags": {"natural": "water", "water": "lake", "name": "Laguna Verde"}},
        {"type": "way", "id": 11, "center": {"lat": -41.05, "lon": -72.95}, "tags": {"natural": "water", "water": "lake", "name": "Laguna Verde"}},
        {"type": "way", "id": 12, "center": {"lat": -41.06, "lon": -73.04}, "tags": {"waterway": "river", "name": "Río X"}},
        {"type": "way", "id": 13, "center": {"lat": -41.07, "lon": -73.03}, "tags": {"waterway": "river", "name": "Río X"}},
    ]}
    communes = {"elements": [
        {"type": "relation", "id": 1, "tags": {"name": "Comuna Uno"}, "members": [{"role": "outer", "geometry": square(-73.1, -41.1)}]},
        {"type": "relation", "id": 2, "tags": {"name": "Comuna Dos"}, "members": [{"role": "outer", "geometry": square(-73.0, -41.1)}]},
    ]}
    out = wb.build(water, communes, "CL-LL")
    lagunas = [i for i in out["items"] if i["name"] == "Laguna Verde"]
    assert sorted(i["commune"] for i in lagunas) == ["Comuna Dos", "Comuna Uno"]
    assert len([i for i in out["items"] if i["name"] == "Río X"]) == 1  # tramos del mismo río en una comuna
    assert all(i["regionCode"] == "CL-LL" for i in out["items"])


def test_fechas_de_normativa():
    assert sj.parse_date("14-11") == "11-14"
    assert sj.parse_date("01/12/2026") == "2026-12-01"
    assert sj.parse_date(datetime(2027, 1, 15)) == "2027-01-15"
    assert sj.parse_date("") is None


def test_planilla_sintetica_xlsx(tmp_path):
    import openpyxl

    mapping = json.loads((ROOT / "regulations" / "mapping.example.json").read_text(encoding="utf-8"))
    head = list(mapping["columns"].values())
    wb_ = openpyxl.Workbook()
    ws = wb_.active
    ws.append(head)
    ws.append(["Lago", "General", "Los Lagos", "", "", "Temporada", "14-11", "03-05", "", "", "Temporada (SINTÉTICO)", "Res. 0"])
    ws.append(["Río", "Río Prueba", "Los Lagos", "desembocadura", "Trucha arcoíris", "Talla mínima", "", "", "25,5", "", "Talla (SINTÉTICO)", "Res. 1"])
    ws.append(["Pozo", "x", "Los Lagos", "", "", "Veda", "", "", "", "", "", ""])
    p = tmp_path / "normativa.xlsx"
    wb_.save(p)
    out, problems = sj.convert(sj.read_rows(p), mapping, {"name": "Sernapesca", "url": "https://www.sernapesca.cl", "sourceDate": "2026-12-01"})
    assert len(out["rules"]) == 2 and len(problems) == 1
    r0, r1 = out["rules"]
    assert r0["bodyName"] is None and r0["from"] == "11-14" and r0["to"] == "05-03" and r0["regionCode"] == "CL-LL"
    assert r1["section"] == "desembocadura" and r1["speciesId"] == "trucha-arcoiris" and r1["minSizeCm"] == 25.5
    assert out["status"] == "real" and out["source"]["sourceDate"] == "2026-12-01"
