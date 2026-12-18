#!/usr/bin/env python3
"""Reinicia el catálogo de especies a una selección corta (playa y roca) con las fichas vacías.

Del catálogo verificado se conservan solo la identidad de cada especie (id, nombre científico, nombre
común, alias y tipo de agua). Todo lo demás (fotos, rangos, conservación, notas, verificación) se borra:
las fichas se rehacen de a una, a pedido de los usuarios con "Solicitar ficha".

Uso:
  reiniciar_catalogo.py CATALOGO_VERIFICADO.json [--seleccion tools/especies/playa-roca.json] [--out nuevo.json]

Cruza por nombre científico (sin mayúsculas ni espacios de más). Una especie de la selección que no está
en el catálogo verificado NO se agrega (no se inventan datos): se informa por stderr. Sale con 1 si no
queda ninguna.
"""
import argparse
import datetime
import json
import sys
from pathlib import Path

CONSERVAR = ("id", "scientificName", "commonName", "aliases", "waters")
LABEL = "FICHAS EN CONSTRUCCIÓN: si falta la de tu especie, pídela con «Solicitar ficha»"
NOTA = ("Catálogo reiniciado a especies comunes de playa y roca, con las fichas vacías. Selección por "
        "validar por el dueño. Identidad de cada especie tomada del catálogo verificado {origen}.")


def clave(nombre: str) -> str:
    return " ".join(str(nombre).lower().split())


def reiniciar(verificado: dict, seleccion: list[str], hoy: str | None = None) -> tuple[dict, list[str]]:
    por_nombre = {}
    for s in verificado.get("species", []):
        if isinstance(s, dict) and s.get("scientificName") and s.get("id") and s.get("commonName"):
            por_nombre.setdefault(clave(s["scientificName"]), s)
    especies, faltan, vistos = [], [], set()
    for nombre in seleccion:
        s = por_nombre.get(clave(nombre))
        if s is None:
            faltan.append(nombre)
            continue
        if s["id"] in vistos:
            continue
        vistos.add(s["id"])
        nueva = {k: s[k] for k in CONSERVAR if k in s}
        nueva["photo"] = None
        nueva["status"] = "por-validar"
        especies.append(nueva)
    origen = verificado.get("version") or verificado.get("generatedAt") or ""
    cat = {
        "status": "por-validar",
        "label": LABEL,
        "note": NOTA.format(origen=origen).replace("  ", " ").strip(),
        "generatedAt": hoy or datetime.date.today().isoformat(),
        "sources": verificado.get("sources", []),
        "species": especies,
    }
    return cat, faltan


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("verificado")
    ap.add_argument("--seleccion", default=str(Path(__file__).with_name("playa-roca.json")))
    ap.add_argument("--out", default="-")
    a = ap.parse_args(argv)
    verificado = json.loads(Path(a.verificado).read_text(encoding="utf-8"))
    seleccion = json.loads(Path(a.seleccion).read_text(encoding="utf-8"))["especies"]
    cat, faltan = reiniciar(verificado, seleccion)
    for f in faltan:
        print(f"no está en el catálogo verificado, queda fuera: {f}", file=sys.stderr)
    if not cat["species"]:
        print("ninguna especie de la selección está en el catálogo verificado", file=sys.stderr)
        return 1
    texto = json.dumps(cat, ensure_ascii=False, indent=2) + "\n"
    if a.out == "-":
        sys.stdout.write(texto)
    else:
        Path(a.out).write_text(texto, encoding="utf-8")
    print(f"{len(cat['species'])} especies, {len(faltan)} fuera de la selección", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
