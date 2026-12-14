"""Serie sintética con constantes conocidas, para validar el pipeline de punta a punta.

SINTÉTICO, NO REAL: las amplitudes y fases de abajo son inventadas a propósito para
probar el software. No describen ningún lugar de Chile.
"""
from __future__ import annotations

import numpy as np
import pandas as pd
import utide

# SINTÉTICO, NO REAL. Amplitud en metros, fase de Greenwich en grados.
TRUE_CONSTANTS = {
    "M2": (2.10, 115.0),
    "S2": (0.65, 160.0),
    "N2": (0.42, 95.0),
    "K2": (0.18, 155.0),
    "K1": (0.27, 40.0),
    "O1": (0.18, 10.0),
    "P1": (0.09, 35.0),
    "Q1": (0.035, 350.0),
    "M4": (0.06, 210.0),
    "MS4": (0.035, 260.0),
    "SA": (0.08, 200.0),
    "SSA": (0.03, 120.0),
}
TRUE_MEAN = 3.50  # metros sobre el cero de la serie sintética
SYNTH_LAT = -41.5  # latitud de prueba (afecta las correcciones nodales)


def _template_coef(names, lat):
    """Arma un `coef` de UTide válido ajustando una serie dummy y reemplazando A y g."""
    t = pd.date_range("2000-01-01", periods=24 * 400, freq="h")
    rng = np.random.default_rng(0)
    coef = utide.solve(t, rng.normal(size=len(t)), lat=lat, constit=list(names), trend=False,
                       nodal=True, method="ols", conf_int="none", verbose=False)
    return coef


def truth_coef(lat: float = SYNTH_LAT):
    names = list(TRUE_CONSTANTS)
    coef = _template_coef(names, lat)
    order = [str(n) for n in coef.name]
    coef.A = np.array([TRUE_CONSTANTS[n][0] for n in order])
    coef.g = np.array([TRUE_CONSTANTS[n][1] for n in order])
    coef.mean = TRUE_MEAN
    return coef


def truth_height(times: pd.DatetimeIndex, lat: float = SYNTH_LAT) -> np.ndarray:
    return np.asarray(utide.reconstruct(times, truth_coef(lat), min_SNR=0, verbose=False).h)


def make_series(start="2010-01-01", years=3.0, noise_m=0.05, gap_fraction=0.03, seed=42, lat=SYNTH_LAT):
    """Serie horaria con ruido AR(1) (imita efecto meteorológico) y huecos aleatorios."""
    n = int(round(years * 365.25 * 24))
    t = pd.date_range(start, periods=n, freq="h")
    h = truth_height(t, lat)
    rng = np.random.default_rng(seed)
    e = np.empty(n)
    phi = 0.9
    e[0] = 0.0
    w = rng.normal(scale=noise_m * np.sqrt(1 - phi**2), size=n)
    for i in range(1, n):
        e[i] = phi * e[i - 1] + w[i]
    y = h + e
    y[rng.random(n) < gap_fraction] = np.nan
    return t, y


def write_uhslc_csv(path, t, y):
    """Escribe en el formato horario de UHSLC (mm, -32767 = faltante) para probar el lector."""
    with open(path, "w") as f:
        for ti, yi in zip(t, y, strict=True):
            v = -32767 if not np.isfinite(yi) else int(round(yi * 1000))
            f.write(f"{ti.year},{ti.month},{ti.day},{ti.hour},{v}\n")
