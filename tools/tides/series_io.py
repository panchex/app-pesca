"""Lectura de series horarias de nivel del mar.

Formatos soportados:
- uhslc-csv: CSV horario de UHSLC (año, mes, día, hora, nivel en mm; -32767 = dato faltante).
- generic-csv: CSV con encabezado `time,height_m` (time en ISO 8601 UTC).
"""
from __future__ import annotations

import csv
from dataclasses import dataclass

import numpy as np
import pandas as pd

UHSLC_MISSING = -32767


@dataclass
class Series:
    time: pd.DatetimeIndex  # UTC, sin zona (naive)
    height_m: np.ndarray  # NaN = faltante

    def __len__(self) -> int:
        return len(self.time)

    def valid(self) -> "Series":
        m = np.isfinite(self.height_m)
        return Series(self.time[m], self.height_m[m])

    def window(self, start, end) -> "Series":
        m = (self.time >= pd.Timestamp(start)) & (self.time < pd.Timestamp(end))
        return Series(self.time[m], self.height_m[m])


def read_uhslc_csv(path: str) -> Series:
    times, vals = [], []
    with open(path, newline="") as f:
        for row in csv.reader(f):
            if not row or not row[0].strip().lstrip("-").isdigit():
                continue  # encabezados o líneas vacías
            y, mo, d, h, v = (int(float(x)) for x in row[:5])
            times.append(pd.Timestamp(year=y, month=mo, day=d) + pd.Timedelta(hours=h))
            vals.append(np.nan if v == UHSLC_MISSING else v / 1000.0)
    if not times:
        raise ValueError(f"{path}: no se encontraron filas año,mes,día,hora,valor")
    return Series(pd.DatetimeIndex(times), np.asarray(vals, dtype=float))


def read_generic_csv(path: str) -> Series:
    df = pd.read_csv(path)
    if not {"time", "height_m"}.issubset(df.columns):
        raise ValueError(f"{path}: se esperan columnas time,height_m")
    t = pd.to_datetime(df["time"], utc=True).dt.tz_convert(None)
    return Series(pd.DatetimeIndex(t), df["height_m"].to_numpy(dtype=float))


def read_series(path: str, fmt: str) -> Series:
    if fmt == "uhslc-csv":
        return read_uhslc_csv(path)
    if fmt == "generic-csv":
        return read_generic_csv(path)
    raise ValueError(f"formato desconocido: {fmt}")
