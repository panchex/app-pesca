"""Pruebas del pipeline de marea con datos SINTÉTICOS (no reales)."""
import json
import sys
from pathlib import Path

import numpy as np
import pandas as pd
import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tides"))
import fit_harmonics  # noqa: E402
import series_io  # noqa: E402
import synthetic  # noqa: E402


def test_lee_uhslc_con_faltantes(tmp_path):
    p = tmp_path / "h.csv"
    p.write_text("2001,1,1,0,1234\n2001,1,1,1,-32767\n2001,1,1,2,1300\n")
    s = series_io.read_uhslc_csv(str(p))
    assert len(s) == 3
    assert s.height_m[0] == pytest.approx(1.234)
    assert np.isnan(s.height_m[1])
    assert s.time[2] == pd.Timestamp("2001-01-01 02:00")
    assert len(s.valid()) == 2


def test_lee_csv_generico(tmp_path):
    p = tmp_path / "g.csv"
    p.write_text("time,height_m\n2020-01-01T00:00:00Z,1.5\n2020-01-01T01:00:00-04:00,1.7\n")
    s = series_io.read_generic_csv(str(p))
    assert s.time[1] == pd.Timestamp("2020-01-01 05:00")


def test_uhslc_sin_filas_validas_falla(tmp_path):
    p = tmp_path / "h.csv"
    p.write_text("encabezado,sin,datos\n")
    with pytest.raises(ValueError):
        series_io.read_uhslc_csv(str(p))


@pytest.fixture(scope="module")
def fitted(tmp_path_factory):
    tmp = tmp_path_factory.mktemp("fit")
    t, y = synthetic.make_series(years=2.0)
    csv = tmp / "s.csv"
    synthetic.write_uhslc_csv(csv, t, y)
    out = tmp / "st.json"
    fit_harmonics.main([
        "--input", str(csv), "--station-id", "x", "--name", "X", "--lat", "-41.5", "--lon", "-72.9",
        "--status", "sintetico", "--source-name", "sintética", "--holdout-days", "120", "--out", str(out),
    ])
    return json.loads(out.read_text())


def test_recupera_constantes_conocidas(fitted):
    by = {c["name"]: c for c in fitted["constituents"]}
    for name, (a, g) in synthetic.TRUE_CONSTANTS.items():
        assert name in by, name
        assert abs(by[name]["A"] - a) < 0.012, name
        if a >= 0.05:
            dg = (by[name]["g"] - g + 180) % 360 - 180
            assert abs(dg) < 3, name
    assert abs(fitted["datum"]["meanM"] - synthetic.TRUE_MEAN) < 0.01


def test_json_versionado_con_fuente_fecha_y_validacion(fitted):
    assert fitted["schema"] == "app-pesca/tide-station"
    assert fitted["schemaVersion"] == 1
    assert fitted["status"] == "sintetico"
    assert "NO REAL" in fitted["label"]
    assert fitted["source"]["seriesStart"] and fitted["source"]["nObs"] > 0
    assert fitted["fit"]["fittedAt"].endswith("Z")
    v = fitted["validation"]
    # ruido AR(1) de 5 cm: el error de hold-out debe rondar ese valor
    assert 0.02 < v["rmseM"] < 0.08
    assert v["varianceExplainedPct"] > 99


def test_estacion_real_no_lleva_etiqueta(tmp_path):
    t, y = synthetic.make_series(years=0.3)
    csv = tmp_path / "s.csv"
    synthetic.write_uhslc_csv(csv, t, y)
    out = tmp_path / "st.json"
    fit_harmonics.main([
        "--input", str(csv), "--station-id", "x", "--name", "X", "--lat", "-41.5", "--lon", "-72.9",
        "--status", "real", "--source-name", "s", "--holdout-days", "30", "--constit", "M2,S2,N2,K1,O1",
        "--out", str(out),
    ])
    st = json.loads(out.read_text())
    assert "label" not in st
    assert [c["name"] for c in st["constituents"]][:2] == ["M2", "S2"]
