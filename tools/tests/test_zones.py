"""Pruebas de build_zones con una respuesta de Overpass SINTÉTICA (no son límites reales)."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "maps"))
import build_zones as bz  # noqa: E402


def rel(i, level, name, s, w, n, e, **tags):
    return {"type": "relation", "id": i, "bounds": {"minlat": s, "minlon": w, "maxlat": n, "maxlon": e},
            "tags": {"admin_level": level, "name": name, **tags}}


RESULT = {"elements": [
    rel(1, "4", "Región Sur", -44, -75, -40, -71, **{"ISO3166-2": "CL-ZZ"}),
    rel(11, "6", "Provincia Sur A", -42, -74, -40.5, -72),
    rel(12, "6", "Provincia Sur B", -44, -75, -42, -72),
    rel(11, "6", "Provincia Sur A", -42, -74, -40.5, -72),  # repetida (subarea y capital)
    rel(2, "4", "Región Norte", -20, -70, -18, -68, **{"ISO3166-2": "CL-YY"}),
    rel(21, "6", "Provincia Norte", -20, -70, -18, -68),
    {"type": "relation", "id": 99, "tags": {"admin_level": "6", "name": "sin bounds"}},
]}


def test_agrupa_regiones_y_provincias_de_norte_a_sur():
    regs = bz.parse(RESULT)
    assert [r["name"] for r in regs] == ["Región Norte", "Región Sur"]
    sur = regs[1]
    assert sur["ref"] == "CL-ZZ"
    assert [p["name"] for p in sur["provinces"]] == ["Provincia Sur A", "Provincia Sur B"]
    assert sur["bbox"] == {"south": -44.0, "west": -75.0, "north": -40.0, "east": -71.0}


def test_build_trae_esquema_y_fuente():
    d = bz.build(RESULT)
    assert d["schema"] == "app-pesca/zones-v1"
    assert "OpenStreetMap" in d["source"] and d["attribution"]


def test_query_pide_regiones_chilenas_y_provincias():
    assert '"ISO3166-2"~"^CL-"' in bz.QUERY and '"admin_level"="6"' in bz.QUERY and "out tags bb" in bz.QUERY


def test_update_json(tmp_path):
    sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "release"))
    import make_update_json as mu
    apk = tmp_path / "app-pesca-debug.apk"
    apk.write_bytes(b"abc")
    assert mu.main(["x", str(tmp_path), apk.name, "cl.apppesca.app.debug", "100012", "0.1.0-prueba.12", "debug-latest", "Notas"]) == 0
    import json
    m = json.loads((tmp_path / "update.json").read_text())
    assert m["sha256"] == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    assert m["versionCode"] == 100012 and m["tag"] == "debug-latest" and m["sizeBytes"] == 3 and m["notes"] == "Notas"


def test_run_query_any_prueba_el_siguiente_servidor(monkeypatch):
    import overpass
    llamados = []

    def falso(query, endpoint, timeout):
        llamados.append(endpoint)
        if endpoint == "a":
            raise OSError("sin red")
        return {"elements": [], "desde": endpoint}

    monkeypatch.setattr(overpass, "run_query", falso)
    assert overpass.run_query_any("q", endpoints=("a", "b"), attempts=1)["desde"] == "b"
    assert llamados == ["a", "b"]


def test_orden_iso_aunque_valparaiso_incluya_islas():
    def reg(i, ref, n, s):
        return {"type": "relation", "id": i, "tags": {"admin_level": "4", "name": ref, "ISO3166-2": ref},
                "bounds": {"minlat": s, "minlon": -110.0 if ref == "CL-VS" else -72.0, "maxlat": n, "maxlon": -70.0}}
    els = [reg(3, "CL-VS", -26.2, -34.0), reg(2, "CL-AT", -25.3, -29.5), reg(1, "CL-RM", -32.9, -34.3)]
    assert [r["ref"] for r in bz.parse({"elements": els})] == ["CL-AT", "CL-VS", "CL-RM"]
