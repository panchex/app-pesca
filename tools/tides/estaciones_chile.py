"""Estaciones de marea REALES de Chile: baja series de UHSLC, ajusta constantes y las valida contra mareógrafos.

Lo corre el workflow "mareas" de GitHub Actions (necesita red). Pasos por estación:
1. Lista las estaciones de UHSLC en la costa de Chile (ERDDAP de UHSLC, serie horaria "fast delivery").
2. Baja hasta 19 años de serie horaria y ajusta las constantes con fit_harmonics.py (hold-out del último año).
3. Cero de alturas aproximado: la marea astronómica más baja (LAT) calculada con esas constantes en 19 años.
   No es el NRS oficial del SHOA, pero queda cerca; así la app muestra alturas comparables con las tablas
   (que dan la altura sobre el NRS) y no "sobre el nivel medio". Se marca como aproximado.
4. Validación contra lo medido: mareógrafo de IOC Sea Level Monitoring más cercano (hasta 5 km), últimos 30 días.
   Error de altura (RMS, sin el nivel medio de la ventana) y error de hora de pleamares y bajamares.

Uso:
    python3 tools/tides/estaciones_chile.py --out data/tides/stations --reporte docs/mareas-validacion.md
"""
from __future__ import annotations

import argparse
import datetime as dt
import io
import json
import math
import sys
import urllib.parse
import urllib.request
from pathlib import Path

import numpy as np
import pandas as pd
import utide

sys.path.insert(0, str(Path(__file__).resolve().parent))
import fit_harmonics  # noqa: E402

ERDDAP = "https://uhslc.soest.hawaii.edu/erddap/tabledap/global_hourly_fast.csv"
IOC = "https://www.ioc-sealevelmonitoring.org/service.php"
UA = {"user-agent": "app-pesca-tides (github.com/panchex/app-pesca)"}
CITA = ("Caldwell, P. C., M. A. Merrifield, P. R. Thompson (2015), Sea level measured by tide gauges from global "
        "oceans — the Joint Archive for Sea Level holdings (NCEI Accession 0019568), Version 5.5, NOAA NCEI, "
        "doi:10.7289/V5V40S7W")


def bajar(url: str, timeout: int = 180, intentos: int = 4) -> bytes:
    import time
    for k in range(intentos):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read()
        except Exception:
            if k == intentos - 1:
                raise
            time.sleep(20 * (k + 1))
    raise RuntimeError("inalcanzable")


def erddap_csv(query: str) -> pd.DataFrame:
    # ERDDAP: primera fila nombres, segunda unidades.
    return pd.read_csv(io.BytesIO(bajar(ERDDAP + "?" + query)), skiprows=[1])


def lon180(x: float) -> float:
    return x - 360 if x > 180 else x


def estaciones_uhslc() -> pd.DataFrame:
    df = erddap_csv("station_name,uhslc_id,latitude,longitude&distinct()")
    df["longitude"] = df["longitude"].map(lon180)
    chile = df[(df.latitude.between(-56.5, -17.6)) & (df.longitude.between(-80.0, -68.5))]
    # Isla de Pascua y Juan Fernández quedan fuera por longitud; las de la costa continental entran.
    return chile.drop_duplicates("uhslc_id").sort_values("latitude", ascending=False)


def serie_uhslc(uid: int, desde: str) -> pd.DataFrame:
    q = f"time,sea_level&uhslc_id={uid}&time>={desde}"
    df = erddap_csv(urllib.parse.quote(q, safe="=&,"))
    df["time"] = pd.to_datetime(df["time"], utc=True)
    df["height_m"] = pd.to_numeric(df["sea_level"], errors="coerce") / 1000.0
    return df[["time", "height_m"]]


def ioc_estaciones() -> list[dict]:
    data = json.loads(bajar(f"{IOC}?query=stationlist&showall=a"))
    return [d for d in data if d.get("Lat") is not None and d.get("Lon") is not None]


def km(lat1, lon1, lat2, lon2) -> float:
    p = math.pi / 180
    a = math.sin((lat2 - lat1) * p / 2) ** 2 + math.cos(lat1 * p) * math.cos(lat2 * p) * math.sin((lon2 - lon1) * p / 2) ** 2
    return 12742 * math.asin(math.sqrt(a))


def ioc_observado(code: str, dias: int = 30, fin: dt.datetime | None = None) -> pd.Series:
    fin = fin or dt.datetime.now(dt.timezone.utc).replace(microsecond=0)
    ini = fin - dt.timedelta(days=dias)
    f = lambda t: t.strftime("%Y-%m-%d %H:%M:%S")  # noqa: E731
    q = urllib.parse.urlencode({"query": "data", "code": code, "timestart": f(ini), "timestop": f(fin), "format": "json"})
    filas = json.loads(bajar(f"{IOC}?{q}", timeout=90, intentos=2))
    if not filas:
        return pd.Series(dtype=float)
    df = pd.DataFrame(filas)
    # El sensor con más datos (igual que server/src/mareas-validacion.ts).
    sensor = df["sensor"].value_counts().idxmax()
    df = df[df["sensor"] == sensor]
    t = pd.to_datetime(df["stime"], utc=True)
    v = pd.to_numeric(df["slevel"], errors="coerce")
    s = pd.Series(v.values, index=t).dropna().sort_index()
    s = s[~s.index.duplicated()]
    # Promedios de 10 min y limpieza de picos (> 5 desviaciones de la mediana móvil).
    # Promedio de 10 min fechado al centro del tramo (resample lo fecha al inicio: serían 5 min de desfase).
    s = s.resample("10min").mean().dropna()
    s.index = s.index + pd.Timedelta(minutes=5)
    med = s.rolling(13, center=True, min_periods=5).median()
    dev = (s - med).abs()
    return s[dev <= 5 * dev.median() + 0.05]


def extremos(s: pd.Series, ventana_h: float = 3.0) -> list[tuple[pd.Timestamp, float, str]]:
    """Pleamares y bajamares: máximos y mínimos locales en ±ventana_h."""
    paso = (s.index[1] - s.index[0]).total_seconds() / 3600 if len(s) > 1 else 1
    w = max(3, int(round(2 * ventana_h / paso)) | 1)
    mx = s.rolling(w, center=True).max()
    mn = s.rolling(w, center=True).min()
    out = []
    for t, v in s.items():
        if v == mx.get(t):
            out.append((t, float(v), "alta"))
        elif v == mn.get(t):
            out.append((t, float(v), "baja"))
    # elimina repetidos pegados (mesetas)
    limpio = []
    for e in out:
        if limpio and e[2] == limpio[-1][2] and (e[0] - limpio[-1][0]).total_seconds() < 3 * 3600:
            continue
        limpio.append(e)
    return limpio


def validar(coef, nombres: list[str], obs: pd.Series) -> dict | None:
    if len(obs) < 6 * 24 * 7:
        return None
    pred = pd.Series(utide.reconstruct(obs.index.tz_convert(None), coef, constit=nombres, min_SNR=0, verbose=False).h, index=obs.index)
    e = (pred - pred.mean()) - (obs - obs.mean())
    # Extremos: lo medido se suaviza 1 h para no tomar el oleaje como pleamar.
    eo = extremos(obs.rolling(7, center=True, min_periods=4).mean().dropna())
    ep = extremos(pred)
    dts, dhs = [], []
    for t, v, tipo in eo:
        cand = [p for p in ep if p[2] == tipo and abs((p[0] - t).total_seconds()) <= 2 * 3600]
        if not cand:
            continue
        p = min(cand, key=lambda p: abs((p[0] - t).total_seconds()))
        dts.append((p[0] - t).total_seconds() / 60)
        dhs.append((p[1] - pred.mean()) - (v - obs.mean()))
    dts, dhs = np.array(dts), np.array(dhs)
    return {
        "desde": obs.index.min().strftime("%Y-%m-%dT%H:%MZ"),
        "hasta": obs.index.max().strftime("%Y-%m-%dT%H:%MZ"),
        "rmsAlturaM": round(float(np.sqrt(np.mean(e**2))), 3),
        "maxAlturaM": round(float(np.max(np.abs(e))), 3),
        "extremos": int(len(dts)),
        "horaMediaAbsMin": round(float(np.mean(np.abs(dts))), 1) if len(dts) else None,
        "horaMaxAbsMin": round(float(np.max(np.abs(dts))), 1) if len(dts) else None,
        "alturaExtremoMediaAbsM": round(float(np.mean(np.abs(dhs))), 3) if len(dhs) else None,
    }


def lat_calculada(coef, nombres: list[str]) -> float:
    """Marea astronómica más baja en 19 años (cada 15 min), relativa al nivel medio."""
    ahora = pd.Timestamp.now(tz="UTC").tz_convert(None).floor("D")
    t = pd.date_range(ahora - pd.Timedelta(days=365.25 * 9.5), ahora + pd.Timedelta(days=365.25 * 9.5), freq="15min")
    h = np.asarray(utide.reconstruct(t, coef, constit=nombres, min_SNR=0, verbose=False).h) - coef.mean
    return float(np.min(h))


def coef_de_json(plantilla, est: dict):
    """Coeficientes UTide con las amplitudes y fases de otro JSON de estación (para medir la estación anterior).
    Usa la plantilla de un ajuste real; los constituyentes que el JSON no trae quedan en cero."""
    import copy
    c = copy.deepcopy(plantilla)
    tabla = {x["name"]: x for x in est["constituents"]}
    for i, n in enumerate(c.name):
        x = tabla.get(str(n))
        c.A[i] = x["A"] if x else 0.0
        c.g[i] = x["g"] if x else 0.0
    c.mean = est["datum"]["meanM"]
    return c


def ioc_anual(code: str, meses: int = 7) -> pd.Series:
    """Meses de lo medido por un mareógrafo IOC (pedidos de 30 días), en promedios de 10 min."""
    fin = dt.datetime.now(dt.timezone.utc).replace(minute=0, second=0, microsecond=0)
    partes = []
    for k in range(meses):
        try:
            partes.append(ioc_observado(code, 30, fin - dt.timedelta(days=30 * k)))
        except Exception as e:
            print(f"  {code}: tramo {k} sin datos ({e})", flush=True)
    if not partes:
        return pd.Series(dtype=float)
    s = pd.concat(partes).sort_index()
    s = s[~s.index.duplicated()]
    return s  # promedios de 10 min ya fechados al centro (UTide no necesita serie horaria)


def estacion_ioc(d: dict, out: Path, work: Path, s: pd.Series) -> dict:
    code = d.get("Code") or d.get("code")
    nombre = str(d.get("Location") or d.get("location") or code).strip()
    lat, lon = float(d["Lat"]), float(d["Lon"])
    sid = f"ioc-{slug(code)}-{slug(nombre)}"[:60].strip("-")
    fila = {"id": sid, "nombre": nombre, "uhslc": "", "ioc": code, "lat": round(lat, 4), "lon": round(lon, 4)}
    ok = s.dropna()
    if len(ok) < 6 * 24 * 120:
        fila["omitida"] = f"IOC con pocos datos ({len(ok) // 6} horas)"; return fila
    csv = work / f"ioc-{code}.csv"
    pd.DataFrame({"time": s.index, "height_m": s.values}).to_csv(csv, index=False)
    destino = out / f"{sid}.json"
    coef = fit_harmonics.main([
        "--input", str(csv), "--format", "generic-csv", "--station-id", sid,
        "--name", f"{nombre} (IOC {code})", "--lat", str(round(lat, 4)), "--lon", str(round(lon, 4)),
        "--status", "real", "--source-name", f"IOC Sea Level Monitoring, mareógrafo {code} {nombre} (últimos meses, promedios de 10 min)",
        "--source-url", f"https://www.ioc-sealevelmonitoring.org/station.php?code={code}",
        "--citation", "Flanders Marine Institute (VLIZ); Intergovernmental Oceanographic Commission (IOC) (2026): Sea level station monitoring facility. doi:10.14284/482",
        "--years", "1.2", "--holdout-days", "30", "--out", str(destino),
    ])
    est = json.loads(destino.read_text())
    nombres = [c["name"] for c in est["constituents"]]
    lat_m = lat_calculada(coef, nombres)
    est["datum"].update({"chartDatumOffsetM": round(-lat_m, 3), "chartDatumSource": "lat-calculada",
                         "description": "Alturas sobre la marea astronómica más baja calculada con estas constantes en 19 años (aprox. del NRS; no es el NRS oficial del SHOA)."})
    fila["ceroM"] = round(-lat_m, 2)
    fila["holdoutRmsM"] = est.get("validation", {}).get("rmseM")
    # Validación: los últimos 30 días quedaron fuera del ajuste (hold-out).
    obs = ioc_observado(code)
    v = validar(coef, nombres, obs)
    if v:
        v.update({"fuente": "IOC Sea Level Monitoring (30 días fuera del ajuste)", "codigo": code, "distanciaKm": 0})
        est["validationObserved"] = v
        fila.update(v)
    est["observation"] = {"provider": "ioc", "code": code}
    destino.write_text(json.dumps(est, ensure_ascii=False, indent=1))
    return fila


def slug(s: str) -> str:
    import unicodedata
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()
    return "".join(c if c.isalnum() else "-" for c in s).strip("-").replace("--", "-")


def modo_ioc(args, out: Path, work: Path):
    for f in out.glob("ioc-*.json"):
        f.unlink()  # se rehacen todas
    hechas = [(e["lat"], e["lon"]) for e in (json.loads(f.read_text()) for f in out.glob("uhslc-*.json"))]
    ioc = ioc_estaciones()
    extra = [d for d in ioc if -56.5 <= float(d["Lat"]) <= -18.0 and -76.5 <= float(d["Lon"]) <= -71.5 + 3.0
             and "dart" not in str(d.get("Location", "")).lower()
             and all(km(float(d["Lat"]), float(d["Lon"]), a, b) > 20 for a, b in hechas)]
    # Un sensor por lugar: el código sin número (el principal) si existe.
    por_lugar: dict[tuple, dict] = {}
    for d in sorted(extra, key=lambda d: (str(d.get("Code"))[-1].isdigit(), str(d.get("Code")))):
        por_lugar.setdefault((round(float(d["Lat"]), 2), round(float(d["Lon"]), 2)), d)
    extra = list(por_lugar.values())
    print(f"IOC Chile sin UHSLC cerca: {len(extra)}", flush=True)
    from concurrent.futures import ThreadPoolExecutor

    def bajar_uno(d):
        try:
            return d, ioc_anual(d.get("Code") or d.get("code"), args.meses), None
        except Exception as e:
            return d, None, e
    filas = []
    # Las descargas van en paralelo; los ajustes, de a uno.
    with ThreadPoolExecutor(6) as ex:
        for d, serie, err in ex.map(bajar_uno, extra):
            try:
                if err:
                    raise err
                f = estacion_ioc(d, out, work, serie)
            except Exception as e:
                f = {"id": str(d.get("Code")), "nombre": str(d.get("Location") or d.get("Code")), "ioc": d.get("Code"), "error": str(e)[:300]}
            # Calidad mínima: si el ajuste no explica lo medido, el mareógrafo no sirve (sensor malo o con saltos).
            malo = (not f.get("error") and not f.get("omitida")
                    and (f.get("rmsAlturaM") is None or f["rmsAlturaM"] > 0.25))
            # (el hold-out no se usa: no le quita el nivel medio y castiga los saltos del cero del sensor)
            if malo:
                (out / f"{f['id']}.json").unlink(missing_ok=True)
                f["omitida"] = f"descartado por calidad (RMS {f.get('rmsAlturaM')} m, hold-out {f.get('holdoutRmsM')} m)"
            print(f.get("id"), json.dumps(f, ensure_ascii=False), flush=True)
            filas.append(f)
    lineas = ["# Mareas: mareógrafos IOC de Chile (constantes con sus últimos meses)", "",
              f"Generado {dt.datetime.now(dt.timezone.utc):%Y-%m-%d %H:%M} UTC. Validación: los últimos 30 días quedan fuera del ajuste.", "",
              "| Mareógrafo | IOC | RMS altura (m) | Hora pleamar/bajamar media (min) | Máx (min) | Cero (m) | Nota |", "|---|---|---|---|---|---|---|"]
    for f in sorted(filas, key=lambda f: -(f.get("lat") or 0)):
        lineas.append(f"| {f['nombre']} | {f.get('ioc', '')} | {f.get('rmsAlturaM', '')} | {f.get('horaMediaAbsMin', '')} | "
                      f"{f.get('horaMaxAbsMin', '')} | {f.get('ceroM', '')} | {f.get('omitida') or f.get('error') or ''} |")
    rep = Path(args.reporte); rep.parent.mkdir(parents=True, exist_ok=True); rep.write_text("\n".join(lineas) + "\n")
    print("\n".join(lineas))


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--out", default="data/tides/stations")
    p.add_argument("--reporte", default="docs/mareas-validacion.md")
    p.add_argument("--work", default="/tmp/mareas")
    p.add_argument("--solo", default="", help="ids UHSLC separados por coma (vacío = todas las de Chile)")
    p.add_argument("--modo", default="uhslc", choices=["uhslc", "ioc"],
                   help="uhslc: estaciones de UHSLC; ioc: mareógrafos IOC sin estación UHSLC a menos de 20 km")
    p.add_argument("--meses", type=int, default=7, help="modo ioc: meses de datos por mareógrafo")
    args = p.parse_args(argv)
    out, work = Path(args.out), Path(args.work)
    out.mkdir(parents=True, exist_ok=True); work.mkdir(parents=True, exist_ok=True)

    if args.modo == "ioc":
        return modo_ioc(args, out, work)
    lista = estaciones_uhslc()
    if args.solo:
        lista = lista[lista.uhslc_id.isin([int(x) for x in args.solo.split(",")])]
    print(f"UHSLC Chile: {len(lista)} estaciones", flush=True)
    try:
        ioc = ioc_estaciones()
    except Exception as e:  # sin IOC igual se ajusta; solo falta la validación
        print(f"IOC no responde: {e}", flush=True); ioc = []

    desde = (pd.Timestamp.now(tz="UTC") - pd.Timedelta(days=365.25 * 6 + 30)).strftime("%Y-%m-%dT00:00:00Z")
    filas = []
    for _, r in lista.iterrows():
        uid, nombre, lat, lon = int(r.uhslc_id), str(r.station_name).strip(), float(r.latitude), float(r.longitude)
        sid = f"uhslc-{uid}-{slug(nombre)}"
        fila = {"id": sid, "nombre": nombre, "uhslc": uid, "lat": round(lat, 4), "lon": round(lon, 4)}
        try:
            print(sid, "bajando serie", flush=True)
            serie = serie_uhslc(uid, desde)
            print(sid, len(serie), "horas; ajustando", flush=True)
            ok = serie.dropna()
            if len(ok) < 24 * 365 * 2:
                fila["omitida"] = f"serie corta ({len(ok)} horas)"; filas.append(fila); print(sid, fila["omitida"], flush=True); continue
            if ok.time.max() < pd.Timestamp.now(tz="UTC") - pd.Timedelta(days=3 * 365):
                fila["omitida"] = f"sin datos desde {ok.time.max():%Y-%m}"; filas.append(fila); print(sid, fila["omitida"], flush=True); continue
            csv = work / f"{uid}.csv"
            serie.to_csv(csv, index=False)
            destino = out / f"{sid}.json"
            coef = fit_harmonics.main([
                "--input", str(csv), "--format", "generic-csv", "--station-id", sid,
                "--name", f"{nombre.title()} (UHSLC {uid})", "--lat", str(round(lat, 4)), "--lon", str(round(lon, 4)),
                "--status", "real", "--source-name", f"UHSLC, estación {uid} {nombre.title()} (fast delivery, horaria)",
                "--source-url", f"https://uhslc.soest.hawaii.edu/stations/?stn={uid:03d}#levels",
                "--citation", CITA, "--years", "6", "--holdout-days", "365", "--out", str(destino),
            ])
            est = json.loads(destino.read_text())
            nombres = [c["name"] for c in est["constituents"]]

            lat_m = lat_calculada(coef, nombres)
            est["datum"]["chartDatumOffsetM"] = round(-lat_m, 3)
            est["datum"]["chartDatumSource"] = "lat-calculada"
            est["datum"]["description"] = (
                "Alturas sobre la marea astronómica más baja calculada con estas constantes en 19 años (aprox. del NRS; "
                "no es el NRS oficial del SHOA). chartDatumOffsetM = nivel medio sobre ese cero.")
            fila["ceroM"] = round(-lat_m, 2)
            fila["holdoutRmsM"] = est.get("validation", {}).get("rmseM")

            cerca = sorted(((km(lat, lon, float(d["Lat"]), float(d["Lon"])), d) for d in ioc), key=lambda x: x[0])
            if cerca and cerca[0][0] <= 5:
                d = cerca[0][1]
                code = d.get("Code") or d.get("code")
                fila["ioc"] = code
                try:
                    v = validar(coef, nombres, ioc_observado(code))
                    if v:
                        v.update({"fuente": "IOC Sea Level Monitoring", "codigo": code, "distanciaKm": round(cerca[0][0], 2)})
                        est["validationObserved"] = v
                        est["observation"] = {"provider": "ioc", "code": code}
                        fila.update(v)
                        # La estación que usaba la app hasta ahora (sintética), medida contra lo mismo.
                        for previa in out.glob("sintetica*.json"):
                            pe = json.loads(previa.read_text())
                            if km(lat, lon, pe["lat"], pe["lon"]) <= 30:
                                vp = validar(coef_de_json(coef, pe), nombres, ioc_observado(code))
                                if vp:
                                    fila["antes"] = {"estacion": pe["id"], **vp}
                except Exception as e:
                    fila["iocError"] = str(e)[:200]
            destino.write_text(json.dumps(est, ensure_ascii=False, indent=1))
            print(sid, json.dumps(fila, ensure_ascii=False), flush=True)
        except Exception as e:
            fila["error"] = str(e)[:300]; print(sid, "ERROR", e, flush=True)
        filas.append(fila)

    rep = Path(args.reporte); rep.parent.mkdir(parents=True, exist_ok=True)
    (work / "resumen.json").write_text(json.dumps(filas, ensure_ascii=False, indent=1))
    lineas = [
        "# Mareas: estaciones reales y validación contra lo medido", "",
        f"Generado {dt.datetime.now(dt.timezone.utc):%Y-%m-%d %H:%M} UTC por `tools/tides/estaciones_chile.py` (workflow `mareas`).", "",
        "- Constantes: ajuste UTide a la serie horaria de UHSLC (hasta 6 años; UTide corrige el ciclo nodal); hold-out = error contra el último año que el ajuste no vio.",
        "- Validación: predicho menos medido en el mareógrafo IOC más cercano (≤ 5 km), últimos 30 días, sin el nivel medio de la ventana.",
        "  Incluye el efecto del viento y la presión, que ninguna tabla predice.",
        "- Cero: marea más baja calculada en 19 años (aprox. del NRS del SHOA, no oficial).", "",
        "| Estación | UHSLC | IOC | RMS altura (m) | Hora pleamar/bajamar media (min) | Máx (min) | Hold-out RMS (m) | Cero (m) | Nota |",
        "|---|---|---|---|---|---|---|---|---|",
    ]
    antes = [f for f in filas if f.get("antes")]
    for f in antes:
        a = f["antes"]
        lineas[-2:-2] = [f"Antes (estación `{a['estacion']}`, la que usaba la app) contra el mismo mareógrafo de {f['nombre']}: "
                         f"RMS altura {a['rmsAlturaM']} m, hora de pleamar/bajamar {a['horaMediaAbsMin']} min de media "
                         f"(máx {a['horaMaxAbsMin']} min).", ""]
    for f in filas:
        nota = f.get("omitida") or f.get("error") or f.get("iocError") or ""
        lineas.append(f"| {f['nombre']} | {f['uhslc']} | {f.get('ioc', '')} | {f.get('rmsAlturaM', '')} | {f.get('horaMediaAbsMin', '')} | "
                      f"{f.get('horaMaxAbsMin', '')} | {f.get('holdoutRmsM', '')} | {f.get('ceroM', '')} | {nota} |")
    rep.write_text("\n".join(lineas) + "\n")
    print("\n".join(lineas))


if __name__ == "__main__":
    main()
