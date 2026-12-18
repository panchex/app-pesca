import hashlib
import http.server
import json
import sys
import threading
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "release"))
import embed_species  # noqa: E402

JPEG = b"\xff\xd8" + b"\x00" * 3000 + b"\xff\xd9"


def serve(files: dict[str, bytes]):
    class H(http.server.BaseHTTPRequestHandler):
        def do_GET(self):  # noqa: N802
            body = files.get(self.path)
            if body is None:
                self.send_response(404); self.end_headers(); return
            self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)

        def log_message(self, *a):
            pass

    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv, f"http://127.0.0.1:{srv.server_address[1]}"


def catalogo():
    return json.dumps({"status": "real", "label": "x", "species": [
        {"id": "a", "scientificName": "Aa aa", "commonName": "A", "photo": {"url": "/datos/especies/fotos/a.jpg", "license": "CC BY", "author": "y", "sourceUrl": "https://y"}},
        {"id": "b", "scientificName": "Bb bb", "commonName": "B", "photo": {"url": "/datos/especies/fotos/b.jpg", "license": "CC0", "author": "z", "sourceUrl": "https://z"}},
        {"id": "c", "scientificName": "Cc cc", "commonName": "C", "photo": {"url": "/datos/../secreto.jpg", "license": "CC0", "author": "z", "sourceUrl": "https://z"}},
        {"id": "d", "scientificName": "Dd dd", "commonName": "D", "photo": None},
    ]}).encode()


def index(raw: bytes, status="real", sha=None):
    return json.dumps({"vigente": "v2", "versiones": [
        {"version": "v1", "file": "v1.json", "sha256": "0" * 64, "status": "real"},
        {"version": "v2", "file": "v2.json", "sha256": sha or hashlib.sha256(raw).hexdigest(), "status": status},
    ]}).encode()


def test_embebe_catalogo_y_fotos(tmp_path):
    raw = catalogo()
    srv, base = serve({"/datos/especies/index.json": index(raw), "/datos/especies/v2.json": raw,
                       "/datos/especies/fotos/a.jpg": JPEG, "/datos/especies/fotos/b.jpg": b"<html>no</html>"})
    try:
        fotos = tmp_path / "fotos"
        fotos.mkdir()
        (fotos / "vieja.jpg").write_bytes(JPEG)
        r = embed_species.embed(base, tmp_path / "catalog.json", fotos)
    finally:
        srv.shutdown()
    assert r["version"] == "v2" and r["species"] == 4 and r["withPhoto"] == 3 and r["embedded"] == 1
    assert (tmp_path / "catalog.json").read_bytes() == raw
    assert sorted(p.name for p in fotos.iterdir()) == ["a.jpg"]
    assert len(r["failed"]) == 1 and r["failed"][0].startswith("b.jpg")


@pytest.mark.parametrize("status,sha", [("borrador", None), ("real", "1" * 64)])
def test_sin_vigente_o_sha_malo_no_toca_el_repo(tmp_path, status, sha):
    raw = catalogo()
    srv, base = serve({"/datos/especies/index.json": index(raw, status, sha), "/datos/especies/v2.json": raw})
    out = tmp_path / "catalog.json"
    out.write_text("original")
    try:
        with pytest.raises(ValueError):
            embed_species.embed(base, out, tmp_path / "fotos")
    finally:
        srv.shutdown()
    assert out.read_text() == "original"


def test_base_y_nombres():
    with pytest.raises(ValueError):
        embed_species.check_base("http://dominio.cl")
    with pytest.raises(ValueError):
        embed_species.check_base("https://dominio.cl/ruta")
    assert embed_species.check_base("https://dominio.cl/") == "https://dominio.cl"
    assert embed_species.photo_name("/datos/especies/fotos/a.jpg") == "a.jpg"
    assert embed_species.photo_name("/datos/especies/fotos/../a.jpg") is None
    assert embed_species.photo_name("https://commons.wikimedia.org/a.jpg") is None
