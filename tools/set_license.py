#!/usr/bin/env python3
"""Cambia la licencia del código en un paso: python3 tools/set_license.py <MIT|Apache-2.0|propietaria> ["Titular"].

Reescribe LICENSE. Los datos tienen su propia licencia (LICENSE-DATA.md).
"""
import datetime
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def text(lic: str, holder: str, year: int) -> str:
    if lic == "MIT":
        return (ROOT / "tools" / "licenses" / "MIT.txt").read_text().format(year=year, holder=holder)
    if lic == "Apache-2.0":
        return (ROOT / "tools" / "licenses" / "Apache-2.0.txt").read_text().format(year=year, holder=holder)
    if lic == "propietaria":
        return (f"Copyright (c) {year} {holder}. Todos los derechos reservados.\n\n"
                "No se permite copiar, modificar ni distribuir este software sin autorización escrita del titular.\n")
    raise SystemExit(f"Licencia no soportada: {lic}. Opciones: MIT, Apache-2.0, propietaria")


def main(argv):
    lic = argv[1] if len(argv) > 1 else "MIT"
    holder = argv[2] if len(argv) > 2 else "El titular del proyecto"
    (ROOT / "LICENSE").write_text(text(lic, holder, datetime.date.today().year))
    print(f"Licencia del código: {lic}. Revisa docs/LICENCIAS.md.")


if __name__ == "__main__":
    main(sys.argv)
