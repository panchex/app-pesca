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


def way(*pts):
    return {"type": "way", "role": "outer", "geometry": [{"lon": x, "lat": y} for x, y in pts]}


def test_une_vias_desordenadas_en_un_anillo():
    # Cuadrado SINTÉTICO de 1° partido en tres vías, una invertida.
    members = [
        way((0, 0), (1, 0)),
        way((0, 1), (1, 1), (1, 0.5), (1, 0)),  # invertida respecto del recorrido
        way((0, 1), (0, 0)),
        {"type": "way", "role": "inner", "geometry": [{"lon": 0.2, "lat": 0.2}, {"lon": 0.3, "lat": 0.2}]},
    ]
    rings = bz.assemble_rings(members)
    assert len(rings) == 1
    r = rings[0]
    assert r[0] == r[-1]
    assert set(r) == {(0.0, 0.0), (1.0, 0.0), (1.0, 0.5), (1.0, 1.0), (0.0, 1.0)}


def test_simplifica_y_descarta_islotes():
    lado = [(x / 100, 0.0) for x in range(101)]  # 101 puntos en línea recta
    assert bz.simplify(lado, 0.001) == [(0.0, 0.0), (1.0, 0.0)]
    rel = {"members": [way((0, 0), (1, 0), (1, 1), (0, 1), (0, 0)), way((5, 5), (5.001, 5), (5.001, 5.001), (5, 5))]}
    shape = bz.shape_of(rel)
    assert len(shape) == 1 and shape[0][0] == shape[0][-1]


def test_add_shapes_con_respuesta_sintetica():
    data = {"regions": [{"id": "r1", "name": "R", "bbox": {}, "provinces": [{"id": "r11", "name": "P", "bbox": {}}]}]}
    sq = [way((0, 0), (1, 0), (1, 1), (0, 1), (0, 0))]
    resp = {"elements": [{"type": "relation", "id": 1, "members": sq}, {"type": "relation", "id": 11, "members": sq}]}
    assert bz.add_shapes(data, fetch=lambda q: resp, sleep=lambda s: None) == 2
    assert data["regions"][0]["rings"] and data["regions"][0]["provinces"][0]["rings"]


# --- Archivo anterior como respaldo (datos sintéticos, EJEMPLO, NO REAL) ---

def _lista(n=2):
    els = []
    for i in range(1, n + 1):
        els.append({"type": "relation", "id": i, "tags": {"admin_level": "4", "name": f"R{i}", "ISO3166-2": f"CL-X{i}"},
                    "bounds": {"minlat": -i - 1, "minlon": -72, "maxlat": -i, "maxlon": -70}})
        els.append({"type": "relation", "id": i * 10, "tags": {"admin_level": "6", "name": f"P{i}"},
                    "bounds": {"minlat": -i - 1, "minlon": -72, "maxlat": -i, "maxlon": -71}})
    return {"elements": els}


def _previo(tmp_path, n=2):
    data = bz.build(_lista(n))
    for z in bz._zones(data):
        z["rings"] = [[[0, 0], [1, 0], [1, 1], [0, 0]]]
    p = tmp_path / "previo.json"
    p.write_text(__import__("json").dumps(data), encoding="utf-8")
    return p


def _falla(q):
    raise RuntimeError("Overpass caído")


def test_sin_lista_usa_el_archivo_anterior(tmp_path, monkeypatch):
    import json
    monkeypatch.setattr(bz, "MIN_REGIONS", 2)
    prev = _previo(tmp_path)
    out = tmp_path / "out.json"
    monkeypatch.setattr("time.sleep", lambda s: None)
    assert bz.main(["x", str(out), "--previo", str(prev)], query=_falla, fetch=_falla) == 0
    assert bz.count_rings(json.loads(out.read_text())) == 4


def test_sin_lista_igual_pide_contornos_con_la_lista_anterior(tmp_path, monkeypatch):
    import json
    monkeypatch.setattr(bz, "MIN_REGIONS", 2)
    monkeypatch.setattr("time.sleep", lambda s: None)
    data = bz.build(_lista(2))  # anterior sin contornos
    prev = tmp_path / "previo.json"
    prev.write_text(json.dumps(data), encoding="utf-8")
    sq = [way((0, 0), (1, 0), (1, 1), (0, 1), (0, 0))]

    def fetch(q):
        ids = q.split("rel(id:")[1].split(")")[0].split(",")
        return {"elements": [{"type": "relation", "id": int(i), "members": sq} for i in ids]}
    out = tmp_path / "out.json"
    assert bz.main(["x", str(out), "--previo", str(prev)], query=_falla, fetch=fetch) == 0
    assert bz.count_rings(json.loads(out.read_text())) == 4


def test_sin_lista_ni_anterior_no_escribe(tmp_path):
    out = tmp_path / "out.json"
    assert bz.main(["x", str(out)], query=_falla) == 1
    assert not out.exists()


def test_contornos_que_fallan_salen_del_anterior(tmp_path, monkeypatch):
    import json
    monkeypatch.setattr(bz, "MIN_REGIONS", 2)
    monkeypatch.setattr("time.sleep", lambda s: None)
    prev = _previo(tmp_path)
    out = tmp_path / "out.json"
    assert bz.main(["x", str(out), "--previo", str(prev)], query=lambda q: _lista(), fetch=_falla) == 0
    assert bz.count_rings(json.loads(out.read_text())) == 4


def test_anterior_invalido_se_ignora(tmp_path):
    p = tmp_path / "malo.json"
    p.write_text("{no es json", encoding="utf-8")
    assert bz.load_previous(p) is None
    p.write_text('{"schema": "otro", "regions": []}', encoding="utf-8")
    assert bz.load_previous(p) is None


def test_add_shapes_se_detiene_si_overpass_no_responde():
    data = bz.build(_lista(5))
    llamadas = []

    def fetch(q):
        llamadas.append(q)
        raise RuntimeError("caído")
    assert bz.add_shapes(data, fetch=fetch, max_failures=2, sleep=lambda s: None) == 0
    assert len(llamadas) == 2


def test_add_shapes_reintenta_la_region_que_fallo():
    data = bz.build(_lista(2))
    sq = [way((0, 0), (1, 0), (1, 1), (0, 1), (0, 0))]
    veces = {"n": 0}

    def fetch(q):
        veces["n"] += 1
        if veces["n"] == 1:
            raise RuntimeError("429")
        ids = q.split("rel(id:")[1].split(")")[0].split(",")
        return {"elements": [{"type": "relation", "id": int(i), "members": sq} for i in ids]}
    assert bz.add_shapes(data, fetch=fetch, sleep=lambda s: None) == 4


def test_add_shapes_respeta_el_plazo():
    data = bz.build(_lista(3))
    t = iter([0, 0, 1000, 1000])
    assert bz.add_shapes(data, fetch=lambda q: {"elements": []}, deadline_s=10, clock=lambda: next(t),
                         sleep=lambda s: None) == 0
