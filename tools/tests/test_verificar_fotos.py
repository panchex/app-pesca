import importlib.util
import os
from pathlib import Path


def cargar(tmp_path):
    os.environ["ESPWORK"] = str(tmp_path)
    ruta = Path(__file__).resolve().parents[2] / "infra" / "especies" / "verificar.py"
    spec = importlib.util.spec_from_file_location("verificar", ruta)
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


def pagina(titulo, lic="CC BY-SA 4.0", autor="Ana Pérez", ancho=2000, mime="image/jpeg"):
    return {"title": titulo, "imageinfo": [{"mime": mime, "width": ancho, "thumburl": "https://upload.example/t.jpg", "descriptionurl": "https://commons.example/x",
                                            "extmetadata": {"LicenseShortName": {"value": lic}, "Artist": {"value": f"<a href='#'>{autor}</a>"}, "LicenseUrl": {"value": "https://cc"}}}]}


def test_commons_filtra_licencia_nombre_y_tamano(tmp_path):
    v = cargar(tmp_path)
    pages = {"1": pagina("File:Odontesthes regia 01.jpg"), "2": pagina("File:Odontesthes regia NC.jpg", lic="CC BY-NC 4.0"),
             "3": pagina("File:IMG_0001.jpg"), "4": pagina("File:Odontesthes regia chico.jpg", ancho=500),
             "5": pagina("File:Odontesthes regia drawing.jpg")}
    out = v.commons_parse(pages, "Odontesthes regia", "Pejerrey de mar")
    assert [c["titulo"] for c in out] == ["File:Odontesthes regia 01.jpg"]
    assert out[0]["licencia"] == "CC BY-SA" and out[0]["autor"] == "Ana Pérez"
    # Desde Wikidata P18 el título no tiene que nombrar la especie.
    assert [c["titulo"] for c in v.commons_parse(pages, "Odontesthes regia", exigir_nombre=False)] == ["File:Odontesthes regia 01.jpg", "File:IMG_0001.jpg"]


def test_inat_observaciones(tmp_path):
    v = cargar(tmp_path)
    data = {"results": [
        {"id": 1, "taxon": {"name": "Otra especie"}, "user": {"login": "x"}, "photos": [{"id": 9, "license_code": "cc-by", "url": "https://s/photos/9/square.jpg"}]},
        {"id": 2, "taxon": {"name": "Eleginops maclovinus"}, "user": {"name": "", "login": "pesca_cl"},
         "photos": [{"id": 10, "license_code": "cc-by-nc", "url": "https://s/photos/10/square.jpg"}, {"id": 11, "license_code": "CC0", "url": "https://s/photos/11/square.jpg"}]},
    ]}
    c = v.inat_obs_parse(data, "Eleginops maclovinus")
    assert c["licencia"] == "CC0" and c["autor"] == "pesca_cl" and c["miniatura"] == "https://s/photos/11/large.jpg"
    assert c["paginaUrl"] == "https://www.inaturalist.org/photos/11" and c["origen"] == "inaturalist"
    assert v.inat_obs_parse({"results": []}, "Eleginops maclovinus") is None
