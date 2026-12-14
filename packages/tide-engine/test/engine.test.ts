import { describe, expect, it } from 'vitest';
import stationJson from './fixtures/synthetic_station.json';
import {
  combineOffsets,
  constituentIndex,
  distanceKm,
  findExtremes,
  HarmonicModel,
  nextExtremes,
  parseStation,
  precisionFor,
  resolveSpotTide,
  StationFormatError,
  tideState,
  toUtideDays,
  utAstron,
  withOffset,
  type TideCurve,
  type TideStation,
} from '../src';

const station = parseStation(stationJson);
const model = new HarmonicModel(station);
const H = 3_600_000;

/** Curva analítica simple: coseno de 12 h, para probar el análisis sin depender de la astronomía. */
function cosineCurve(amp = 1, periodH = 12, mean = 0): TideCurve {
  const w = (2 * Math.PI) / (periodH * H);
  return {
    meanM: mean,
    heightAt: (ms) => mean + amp * Math.cos(w * ms),
    rateAt: (ms) => -amp * Math.sin(w * ms) * w * H,
  };
}

describe('tiempo y astronomía', () => {
  it('convierte a días ordinales igual que Python (1970-01-01 = 719163)', () => {
    expect(toUtideDays(new Date('1970-01-01T00:00:00Z'))).toBe(719163);
    expect(toUtideDays(new Date('2000-01-01T12:00:00Z'))).toBeCloseTo(730120.5, 9);
  });
  it('las derivadas astronómicas son consistentes con diferencias finitas', () => {
    const jd = 740000.25;
    const a = utAstron(jd).astro;
    const b = utAstron(jd + 1e-4).astro;
    const der = utAstron(jd).ader;
    for (let i = 1; i < 6; i++) expect((b[i] - a[i]) / 1e-4).toBeCloseTo(der[i], 4);
  });
  it('encuentra constituyentes por nombre', () => {
    expect(constituentIndex('m2')).toBe(constituentIndex('M2'));
    expect(() => constituentIndex('XX9')).toThrow();
  });
});

describe('formato de estación', () => {
  it('rechaza una estación no real sin etiqueta NO REAL', () => {
    const bad = { ...station, label: undefined } as unknown as TideStation;
    expect(() => parseStation(bad)).toThrow(StationFormatError);
  });
  it('rechaza esquema desconocido o constituyente inválido', () => {
    expect(() => parseStation({ ...station, schema: 'otro' })).toThrow(StationFormatError);
    expect(() => parseStation({ ...station, constituents: [{ name: 'ZZ', A: 1, g: 0 }] })).toThrow(StationFormatError);
  });
});

describe('análisis de la curva', () => {
  it('encuentra pleamares y bajamares de un coseno con precisión de segundos', () => {
    const c = cosineCurve();
    const ext = findExtremes(c, 1 * H, 25 * H);
    expect(ext.map((e) => e.type)).toEqual(['low', 'high', 'low', 'high']);
    expect(Math.abs(ext[0].time.getTime() - 6 * H)).toBeLessThan(2000);
    expect(ext[1].height).toBeCloseTo(1, 6);
  });

  it('estado: tendencia, tiempo al cambio, rango del ciclo y velocidad', () => {
    const c = cosineCurve(1.5, 12, 3);
    const s = tideState(c, 3 * H); // a mitad de bajante: pleamar en 0 h, bajamar en 6 h
    expect(s.trend).toBe('bajando');
    expect(s.next.type).toBe('low');
    expect(s.minutesToNext).toBe(180);
    expect(s.cycleRangeM).toBeCloseTo(3, 4);
    // velocidad máxima de un coseno: A·ω = 1,5 m · 2π/12 h ≈ 78,5 cm/h, bajando
    expect(s.rateCmPerHour).toBeCloseTo(-78.54, 1);
    expect(s.meanCycleRateCmPerHour).toBeCloseTo(50, 1);
  });

  it('filtra oscilaciones menores al umbral', () => {
    const w = (2 * Math.PI) / (12 * H);
    const wiggle: TideCurve = {
      meanM: 0,
      heightAt: (ms) => Math.cos(w * ms) + 0.004 * Math.cos(8 * w * ms),
      rateAt: (ms) => (-Math.sin(w * ms) * w - 0.032 * Math.sin(8 * w * ms) * w) * H,
    };
    const ext = findExtremes(wiggle, 1 * H, 25 * H, { stepMinutes: 5 });
    expect(ext.map((e) => e.type)).toEqual(['low', 'high', 'low', 'high']);
  });

  it('nextExtremes devuelve los próximos n en orden', () => {
    const ext = nextExtremes(model, new Date('2027-03-01T00:00:00Z'), 4);
    expect(ext).toHaveLength(4);
    for (let i = 1; i < 4; i++) {
      expect(ext[i].time.getTime()).toBeGreaterThan(ext[i - 1].time.getTime());
      expect(ext[i].type).not.toBe(ext[i - 1].type);
    }
  });

  it('la derivada analítica coincide con diferencias finitas en el modelo armónico', () => {
    const t = Date.parse('2028-06-01T05:00:00Z');
    const fd = (model.heightAt(t + 30_000) - model.heightAt(t - 30_000)) / (60_000 / H);
    expect(model.rateAt(t)).toBeCloseTo(fd, 3);
  });
});

describe('desfases y precisión', () => {
  it('un desfase de hora mueve los extremos y escala la altura', () => {
    const base = cosineCurve(1, 12, 2);
    const off = withOffset(base, { timeMinutes: 30, heightFactor: 1.2, heightOffsetM: 0.1 });
    const e0 = findExtremes(base, 1 * H, 13 * H);
    const e1 = findExtremes(off, 1 * H, 13 * H);
    expect((e1[0].time.getTime() - e0[0].time.getTime()) / 60_000).toBeCloseTo(30, 0);
    expect(e1[1].height).toBeCloseTo(2 + 1.2 * 1 + 0.1, 5);
  });
  it('combina desfases de estación secundaria y ajuste manual', () => {
    const c = combineOffsets({ timeMinutes: 20, heightFactor: 1.1, heightOffsetM: 0.05 }, { timeMinutes: -5, heightFactor: 1, heightOffsetM: 0.02 });
    expect(c).toEqual({ timeMinutes: 15, heightFactor: 1.1, heightOffsetM: 0.07 });
  });
  it('etiqueta de precisión por distancia', () => {
    expect(precisionFor({ distanceKm: 3 }).level).toBe('alta');
    expect(precisionFor({ distanceKm: 20 }).level).toBe('media');
    expect(precisionFor({ distanceKm: 50 }).level).toBe('baja');
    expect(precisionFor({ distanceKm: 300 }).level).toBe('muy-baja');
    expect(precisionFor({ distanceKm: 300, manuallyAdjusted: true }).level).toBe('ajustada');
  });
  it('distancia haversine conocida (1° de latitud ≈ 111,2 km)', () => {
    expect(distanceKm(-41, -73, -42, -73)).toBeCloseTo(111.2, 0);
  });
});

describe('marea por spot', () => {
  it('lagos y ríos no muestran marea', () => {
    expect(resolveSpotTide({ lat: -41.1, lon: -72.8, waterType: 'lago' }, [station]).kind).toBe('sin-marea');
    expect(resolveSpotTide({ lat: -41.1, lon: -72.8, waterType: 'rio' }, [station]).kind).toBe('sin-marea');
  });
  it('sin estaciones devuelve sin-estacion', () => {
    expect(resolveSpotTide({ lat: -41.5, lon: -72.9, waterType: 'mar' }, []).kind).toBe('sin-estacion');
  });
  it('elige la estación o punto secundario más cercano y aplica su desfase', () => {
    const r = resolveSpotTide({ lat: -42.0, lon: -73.5, waterType: 'mar' }, [station], [
      { id: 'p1', name: 'Punto de prueba', lat: -42.01, lon: -73.49, referenceStationId: station.id, offset: { timeMinutes: 25, heightFactor: 0.9, heightOffsetM: 0 }, status: 'ejemplo' },
    ]);
    expect(r.kind).toBe('ok');
    if (r.kind !== 'ok') return;
    expect(r.secondary?.id).toBe('p1');
    expect(r.precision.level).toBe('alta');
    expect(r.offset.timeMinutes).toBe(25);
  });
  it('el ajuste manual cambia la etiqueta a "ajustada"', () => {
    const r = resolveSpotTide({ lat: -41.5, lon: -72.9, waterType: 'mar', manualOffset: { timeMinutes: 10, heightFactor: 1, heightOffsetM: 0 } }, [station]);
    expect(r.kind === 'ok' && r.precision.level).toBe('ajustada');
  });
});
