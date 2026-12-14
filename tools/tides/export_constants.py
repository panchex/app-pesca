"""Exporta las tablas de constituyentes de UTide a JSON para el motor TypeScript.

Las tablas (const, sat, shallow) vienen de UTide (licencia MIT), que a su vez
las toma de t_tide (Pawlowicz et al. 2002) y de Foreman (IOS). Exportarlas
garantiza que el motor TypeScript use exactamente las mismas frecuencias,
números de Doodson y correcciones nodales con que se ajustaron las constantes.

Uso:
    python tools/tides/export_constants.py packages/tide-engine/src/ut_constants.json
"""
import json
import sys

import numpy as np
import utide
from utide._ut_constants import ut_constants as uc


def _clean(a):
    a = np.asarray(a, dtype=float)
    return [None if np.isnan(x) else (int(x) if float(x).is_integer() else float(x)) for x in a.ravel()]


def build():
    c, s, sh = uc.const, uc.sat, uc.shallow
    const = []
    for i, name in enumerate(c.name):
        const.append({
            "name": str(name),
            "freq": float(c.freq[i]),
            "doodson": _clean(c.doodson[i]),
            "semi": None if np.isnan(c.semi[i]) else float(c.semi[i]),
            "ishallow": None if np.isnan(c.ishallow[i]) else int(c.ishallow[i]),
            "nshallow": None if np.isnan(c.nshallow[i]) else int(c.nshallow[i]),
        })
    sat = {
        "iconst": [int(x) for x in s.iconst],
        "deldood": [[float(v) for v in row] for row in s.deldood],
        "phcorr": [float(x) for x in s.phcorr],
        "amprat": [float(x) for x in s.amprat],
        "ilatfac": [int(x) for x in s.ilatfac],
    }
    shallow = {
        "iconst": [int(x) for x in sh.iconst],
        "iname": [int(x) for x in sh.iname],
        "coef": [float(x) for x in sh.coef],
    }
    return {
        "source": f"UTide {utide.__version__} (MIT), tablas de t_tide/Foreman",
        "const": const,
        "sat": sat,
        "shallow": shallow,
    }


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "ut_constants.json"
    with open(out, "w") as f:
        json.dump(build(), f, separators=(",", ":"))
    print("ok", out)
