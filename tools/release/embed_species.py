"""Mete en el APK el catálogo de especies VIGENTE del servidor y sus fotos.

Uso: python3 tools/release/embed_species.py BASE [--catalogo data/species/catalog.json] [--fotos data/species/fotos]

BASE es el servidor propio ("https://dominio"). Lee /datos/especies/index.json, toma la versión vigente con
status "real", la baja, comprueba su sha256 y la guarda como catálogo embebido. Después baja las fotos que el
catálogo sirve desde el mismo servidor (/datos/especies/fotos/<archivo>.jpg) a la carpeta de fotos, que la app
lee como assets: así la app trae fotos aunque no tenga red. La licencia y el autor ya vienen en el catálogo.

Si no hay versión vigente o algo no calza, no toca el catálogo del repo y sale con código 1. Una foto que no
baje se deja fuera (la app la pide al servidor cuando tenga red). Solo biblioteca estándar.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import urllib.request
from pathlib import Path

UA = "app-pesca-ci/embed-species (+https://github.com/panchex/app-pesca)"
SAFE_FILE = re.compile(r"^[A-Za-z0-9._-]{1,120}$")
PHOTO_PREFIX = "/datos/especies/fotos/"
MAX_CATALOG = 20 * 1024 * 1024
MAX_PHOTO = 2 * 1024 * 1024


def get(url: str, limit: int, timeout: float = 30) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=timeout) as r:  # noqa: S310 (URL armada desde BASE)
        data = r.read(limit + 1)
    if len(data) > limit:
        raise ValueError(f"{url}: más de {limit} bytes")
    return data


def check_base(base: str) -> str:
    b = base.strip().rstrip("/")
    if not re.match(r"^https://[A-Za-z0-9.-]+(:\d+)?$", b) and not re.match(r"^http://127\.0\.0\.1:\d+$", b):
        raise ValueError("BASE debe ser https://dominio, sin ruta")
    return b


def current_version(index: dict) -> dict:
    vig = index.get("vigente")
    for v in index.get("versiones") or []:
        if v.get("version") == vig and v.get("status") == "real":
            f = v.get("file") or ""
            if not SAFE_FILE.match(f) or ".." in f or not re.match(r"^[0-9a-f]{64}$", v.get("sha256") or ""):
                raise ValueError(f"versión vigente con archivo o sha256 inválido: {f!r}")
            return v
    raise ValueError("el servidor no tiene versión vigente aprobada (status real)")


def photo_name(url: str) -> str | None:
    if not isinstance(url, str) or not url.startswith(PHOTO_PREFIX):
        return None
    name = url[len(PHOTO_PREFIX):]
    if not name.endswith(".jpg") or not SAFE_FILE.match(name) or ".." in name:
        return None
    return name


def is_jpeg(b: bytes) -> bool:
    return len(b) > 2000 and b[:2] == b"\xff\xd8"


def embed(base: str, catalog_out: Path, photos_out: Path) -> dict:
    b = check_base(base)
    index = json.loads(get(f"{b}/datos/especies/index.json", 1024 * 1024))
    v = current_version(index)
    raw = get(f"{b}/datos/especies/{v['file']}", MAX_CATALOG)
    if hashlib.sha256(raw).hexdigest() != v["sha256"]:
        raise ValueError(f"{v['file']}: sha256 no coincide con el índice")
    cat = json.loads(raw)
    species = cat.get("species") if isinstance(cat, dict) else None
    if not isinstance(species, list) or not species:
        raise ValueError("el catálogo vigente no trae species[]")

    photos_out.mkdir(parents=True, exist_ok=True)
    wanted, ok, failed = set(), [], []
    for s in species:
        p = s.get("photo") if isinstance(s, dict) else None
        name = photo_name(p.get("url")) if isinstance(p, dict) else None
        if not name or name in wanted:
            continue
        wanted.add(name)
        try:
            data = get(f"{b}{PHOTO_PREFIX}{name}", MAX_PHOTO)
            if not is_jpeg(data):
                raise ValueError("no es JPEG")
            (photos_out / name).write_bytes(data)
            ok.append(name)
        except Exception as e:  # noqa: BLE001 (una foto que falla no detiene el resto)
            failed.append(f"{name}: {e}")
    # Fotos viejas que el catálogo ya no usa no van al APK.
    for f in photos_out.glob("*.jpg"):
        if f.name not in wanted:
            f.unlink()
    catalog_out.parent.mkdir(parents=True, exist_ok=True)
    catalog_out.write_bytes(raw)
    return {"version": v["version"], "species": len(species), "withPhoto": sum(1 for s in species if isinstance(s, dict) and s.get("photo")),
            "embedded": len(ok), "failed": failed}


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("base")
    ap.add_argument("--catalogo", default="data/species/catalog.json")
    ap.add_argument("--fotos", default="data/species/fotos")
    a = ap.parse_args(argv[1:])
    try:
        r = embed(a.base, Path(a.catalogo), Path(a.fotos))
    except Exception as e:  # noqa: BLE001
        print(f"No se embebió el catálogo del servidor: {e}", file=sys.stderr)
        return 1
    print(f"Catálogo {r['version']}: {r['species']} especies, {r['withPhoto']} con foto, {r['embedded']} fotos en el APK")
    for f in r["failed"]:
        print(f"  foto omitida: {f}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
