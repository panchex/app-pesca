"""Genera los archivos de validación cruzada Python -> TypeScript.

1. Serie sintética (constantes conocidas) escrita en formato UHSLC.
2. Ajuste con fit_harmonics.py (el mismo comando que se usa con la serie real).
3. Referencias: predicción de utide.reconstruct con las constantes ajustadas, la verdad sin
   ruido y las pleamares y bajamares de la verdad (muestreo de 1 minuto).

El motor TypeScript lee estos archivos en packages/tide-engine/test/crosscheck.test.ts.

Uso: python tools/tides/make_crosscheck.py packages/tide-engine/test/fixtures
"""
from __future__ import annotations

import json
import sys
import tempfile
from pathlib import Path

import numpy as np
import pandas as pd
import utide

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import fit_harmonics  # noqa: E402
import synthetic  # noqa: E402


def _iso(ts):
    return pd.Timestamp(ts).strftime("%Y-%m-%dT%H:%M:%SZ")


def find_extremes(t: pd.DatetimeIndex, h: np.ndarray):
    out = []
    d = np.diff(h)
    for i in range(1, len(d)):
        if d[i - 1] > 0 and d[i] <= 0:
            out.append({"time": _iso(t[i]), "height": float(h[i]), "type": "high"})
        elif d[i - 1] < 0 and d[i] >= 0:
            out.append({"time": _iso(t[i]), "height": float(h[i]), "type": "low"})
    return out


def main(outdir: str):
    out = Path(outdir)
    out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        t, y = synthetic.make_series()
        csv = Path(tmp) / "synthetic_uhslc.csv"
        synthetic.write_uhslc_csv(csv, t, y)
        station_path = out / "synthetic_station.json"
        fit_harmonics.main([
            "--input", str(csv), "--format", "uhslc-csv",
            "--station-id", "sintetica-prueba", "--name", "Estación sintética de prueba",
            "--lat", str(synthetic.SYNTH_LAT), "--lon", "-72.9", "--status", "sintetico",
            "--source-name", "Serie sintética generada por tools/tides/synthetic.py (SINTÉTICO, NO REAL)",
            "--holdout-days", "180", "--out", str(station_path),
        ])
    station = json.loads(station_path.read_text())
    names = [c["name"] for c in station["constituents"]]

    # coef equivalente al JSON, para que utide prediga exactamente lo que el JSON describe
    tmpl = synthetic._template_coef(names, station["lat"])
    order = [str(n) for n in tmpl.name]
    byname = {c["name"]: c for c in station["constituents"]}
    tmpl.A = np.array([byname[n]["A"] for n in order])
    tmpl.g = np.array([byname[n]["g"] for n in order])
    tmpl.mean = station["datum"]["meanM"]

    rng = np.random.default_rng(7)
    base = pd.Timestamp("2026-01-01")
    secs = np.sort(rng.integers(0, int(10 * 365.25 * 86400), size=400))
    tp = pd.DatetimeIndex(base + pd.to_timedelta(secs, unit="s"))
    ref = np.asarray(utide.reconstruct(tp, tmpl, min_SNR=0, verbose=False).h)
    truth = synthetic.truth_height(tp)

    # extremos de la verdad, 3 días de diciembre 2026, muestreo de 1 minuto
    tf = pd.date_range("2026-12-14", "2026-12-17", freq="min")
    hf = synthetic.truth_height(tf)
    ext = find_extremes(tf, hf)

    true_consts = [{"name": k, "A": v[0], "g": v[1]} for k, v in synthetic.TRUE_CONSTANTS.items()]
    fixture = {
        "label": "SINTÉTICO, NO REAL",
        "utideVersion": utide.__version__,
        "trueMean": synthetic.TRUE_MEAN,
        "trueConstants": true_consts,
        "points": [{"t": _iso(a), "utide": float(b), "truth": float(c)} for a, b, c in zip(tp, ref, truth, strict=True)],
        "truthExtremes": ext,
        "truthExtremesWindow": [_iso(tf[0]), _iso(tf[-1])],
    }
    (out / "crosscheck.json").write_text(json.dumps(fixture, indent=1))
    print("ok", out / "crosscheck.json", len(fixture["points"]), "puntos,", len(ext), "extremos")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "packages/tide-engine/test/fixtures")
