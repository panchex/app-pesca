"""Ajusta constantes armónicas a una serie horaria y genera el JSON versionado de la estación.

El JSON trae fuente, fecha, configuración del ajuste y error de validación (hold-out):
se ajusta con todos los años menos el último tramo, y se mide el error contra ese tramo
que el ajuste no vio. Salen constantes, no predicciones.

Ejemplo con la serie real (lo corre el dueño; ver docs/marea.md):
    python tools/tides/fit_harmonics.py --input h684.csv --format uhslc-csv \
        --station-id uhslc-684-puerto-montt --name "Puerto Montt (UHSLC 684)" \
        --lat <LAT> --lon <LON> --status real \
        --source-name "UHSLC, estación 684 Puerto Montt" \
        --citation "Caldwell, P. C., M. A. Merrifield, P. R. Thompson (2015), Sea level measured by tide gauges from global oceans — the Joint Archive for Sea Level holdings (NCEI Accession 0019568), Version 5.5, NOAA NCEI, doi:10.7289/V5V40S7W" \
        --out data/tides/stations/uhslc-684-puerto-montt.json
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import sys
from pathlib import Path

import numpy as np
import pandas as pd
import utide

sys.path.insert(0, str(Path(__file__).resolve().parent))
from series_io import Series, read_series  # noqa: E402

SCHEMA = "app-pesca/tide-station"
SCHEMA_VERSION = 1


def _iso(ts) -> str:
    return pd.Timestamp(ts).strftime("%Y-%m-%dT%H:%M:%SZ")


def fit(series: Series, lat: float, constit="auto", trend: bool = False):
    s = series.valid()
    if len(s) < 24 * 30:
        raise ValueError("serie muy corta: se necesitan al menos 30 días de datos válidos")
    coef = utide.solve(
        s.time, s.height_m, lat=lat, method="ols", conf_int="linear",
        trend=trend, nodal=True, constit=constit, verbose=False,
    )
    return coef


def predict(coef, times: pd.DatetimeIndex) -> np.ndarray:
    tide = utide.reconstruct(times, coef, min_SNR=0, verbose=False)
    return np.asarray(tide.h)


def build_station(args, coef, series: Series, train: Series, holdout: Series | None, min_snr: float) -> dict:
    names = [str(n) for n in coef.name]
    snr = np.asarray(coef.SNR) if "SNR" in coef else np.full(len(names), np.inf)
    keep = [i for i, _ in enumerate(names) if snr[i] >= min_snr]
    constituents = [
        {
            "name": names[i],
            "A": round(float(coef.A[i]), 6),
            "g": round(float(coef.g[i]), 4),
            "A_ci": round(float(coef.A_ci[i]), 6),
            "g_ci": round(float(coef.g_ci[i]), 4),
            "snr": round(float(snr[i]), 2),
        }
        for i in keep
    ]
    station = {
        "schema": SCHEMA,
        "schemaVersion": SCHEMA_VERSION,
        "id": args.station_id,
        "name": args.name,
        "lat": args.lat,
        "lon": args.lon,
        "status": args.status,
        "source": {
            "name": args.source_name,
            "citation": args.citation,
            "url": args.source_url,
            "seriesStart": _iso(series.time.min()),
            "seriesEnd": _iso(series.time.max()),
            "nObs": int(np.isfinite(series.height_m).sum()),
        },
        "fit": {
            "tool": f"utide {utide.__version__}",
            "method": "ols",
            "nodal": True,
            "trend": False,
            "fittedAt": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "constitSelection": args.constit,
            "trainStart": _iso(train.time.min()),
            "trainEnd": _iso(train.time.max()),
            "minSNR": min_snr,
        },
        "datum": {
            "meanM": round(float(coef.mean), 6),
            "chartDatumOffsetM": None,
            "description": "Alturas sobre el cero de la serie. Para mostrar sobre NRS hay que calibrar contra la tabla SHOA y fijar chartDatumOffsetM.",
        },
        "constituents": constituents,
    }
    if args.status != "real":
        station["label"] = "SINTÉTICO, NO REAL" if args.status == "sintetico" else "EJEMPLO, NO REAL"
    if holdout is not None and len(holdout.valid()) > 0:
        hv = holdout.valid()
        # predice solo con los constituyentes que quedan en el JSON (igual que el motor de la app)
        pred = utide.reconstruct(hv.time, coef, constit=[c["name"] for c in constituents], min_SNR=0, verbose=False).h
        resid = hv.height_m - pred
        station["validation"] = {
            "method": "hold-out: ajuste sin el último tramo y error contra ese tramo (incluye efecto meteorológico)",
            "holdoutStart": _iso(hv.time.min()),
            "holdoutEnd": _iso(hv.time.max()),
            "nObs": int(len(hv)),
            "rmseM": round(float(np.sqrt(np.nanmean(resid**2))), 4),
            "maxAbsErrorM": round(float(np.nanmax(np.abs(resid))), 4),
            "varianceExplainedPct": round(float(100 * (1 - np.nanvar(resid) / np.nanvar(hv.height_m))), 2),
        }
    else:
        station["validation"] = {"method": "sin hold-out (serie demasiado corta)"}
    return station


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--input", required=True)
    p.add_argument("--format", default="uhslc-csv", choices=["uhslc-csv", "generic-csv"])
    p.add_argument("--station-id", required=True)
    p.add_argument("--name", required=True)
    p.add_argument("--lat", type=float, required=True)
    p.add_argument("--lon", type=float, required=True)
    p.add_argument("--status", default="real", choices=["real", "sintetico", "ejemplo"])
    p.add_argument("--source-name", required=True)
    p.add_argument("--citation", default=None)
    p.add_argument("--source-url", default=None)
    p.add_argument("--years", type=float, default=19.0, help="años más recientes a usar (19 cubre el ciclo nodal)")
    p.add_argument("--holdout-days", type=float, default=365.0)
    p.add_argument("--constit", default="auto", help="'auto' o lista separada por comas")
    p.add_argument("--min-snr", type=float, default=2.0)
    p.add_argument("--out", required=True)
    args = p.parse_args(argv)

    series = read_series(args.input, args.format)
    end = series.time.max() + pd.Timedelta(hours=1)
    start = max(series.time.min(), end - pd.Timedelta(days=365.25 * args.years))
    series = series.window(start, end)
    split = end - pd.Timedelta(days=args.holdout_days)
    train = series.window(start, split)
    holdout = series.window(split, end)
    if len(train.valid()) < 24 * 30:
        train, holdout = series, None
    constit = args.constit if args.constit == "auto" else [c.strip() for c in args.constit.split(",")]
    coef = fit(train, args.lat, constit=constit)
    station = build_station(args, coef, series, train, holdout, args.min_snr)
    Path(args.out).parent.mkdir(parents=True, exist_ok=True)
    with open(args.out, "w") as f:
        json.dump(station, f, ensure_ascii=False, indent=1)
    v = station["validation"]
    print(f"ok {args.out}: {len(station['constituents'])} constituyentes, RMSE hold-out {v.get('rmseM')} m")
    return coef


if __name__ == "__main__":
    main()
