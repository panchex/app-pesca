import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "especies"))
import reiniciar_catalogo as rc  # noqa: E402

VERIFICADO = {
    "version": "2026-12-18.1",
    "sources": [{"name": "fuente"}],
    "species": [
        {"id": "robalo", "scientificName": "Eleginops maclovinus", "commonName": "Róbalo", "aliases": ["robalo"],
         "waters": ["mar", "estuario"], "latMin": -45, "latMax": -18,
         "photo": {"url": "/datos/especies/fotos/robalo.jpg", "license": "CC BY"}, "notes": "texto", "status": "real"},
        {"id": "rollizo", "scientificName": "Pinguipes  chilensis", "commonName": "Rollizo", "conservation": {"x": 1}},
        {"id": "trucha", "scientificName": "Oncorhynchus mykiss", "commonName": "Trucha"},
        {"id": "", "scientificName": "Sin id", "commonName": "x"},
    ],
}


def test_deja_solo_la_seleccion_con_fichas_vacias():
    cat, faltan = rc.reiniciar(VERIFICADO, ["eleginops maclovinus", "Pinguipes chilensis", "Inventus falsus"], hoy="2026-12-18")
    assert [s["id"] for s in cat["species"]] == ["robalo", "rollizo"]
    assert faltan == ["Inventus falsus"]
    r = cat["species"][0]
    assert r == {"id": "robalo", "scientificName": "Eleginops maclovinus", "commonName": "Róbalo", "aliases": ["robalo"],
                 "waters": ["mar", "estuario"], "photo": None, "status": "por-validar"}
    assert "conservation" not in cat["species"][1]
    assert cat["status"] == "por-validar" and "Solicitar ficha" in cat["label"]
    assert "2026-12-18.1" in cat["note"]
    assert cat["sources"] == VERIFICADO["sources"]


def test_no_repite_y_falla_sin_ninguna(tmp_path, capsys):
    cat, _ = rc.reiniciar(VERIFICADO, ["Eleginops maclovinus", "Eleginops maclovinus"])
    assert len(cat["species"]) == 1
    v = tmp_path / "v.json"
    v.write_text(json.dumps(VERIFICADO), encoding="utf-8")
    sel = tmp_path / "s.json"
    sel.write_text(json.dumps({"especies": ["Nada nada"]}), encoding="utf-8")
    assert rc.main([str(v), "--seleccion", str(sel)]) == 1
    sel.write_text(json.dumps({"especies": ["Oncorhynchus mykiss"]}), encoding="utf-8")
    out = tmp_path / "o.json"
    assert rc.main([str(v), "--seleccion", str(sel), "--out", str(out)]) == 0
    assert json.loads(out.read_text(encoding="utf-8"))["species"][0]["id"] == "trucha"


def test_la_seleccion_del_repo_es_valida():
    sel = json.loads((Path(rc.__file__).with_name("playa-roca.json")).read_text(encoding="utf-8"))
    assert 15 <= len(sel["especies"]) <= 25
    assert len(set(map(rc.clave, sel["especies"]))) == len(sel["especies"])
