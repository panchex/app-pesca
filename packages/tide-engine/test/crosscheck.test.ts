/**
 * Validación de punta a punta con datos SINTÉTICOS (no reales):
 * serie con constantes conocidas -> ajuste en Python (UTide) -> JSON -> motor TypeScript.
 * Fixtures generados por tools/tides/make_crosscheck.py.
 */
import { describe, expect, it } from 'vitest';
import crosscheck from './fixtures/crosscheck.json';
import stationJson from './fixtures/synthetic_station.json';
import { findExtremes, HarmonicModel, parseStation } from '../src';

const station = parseStation(stationJson);
const model = new HarmonicModel(station);

describe('motor armónico vs UTide (mismas constantes)', () => {
  it('reproduce utide.reconstruct en 400 instantes de 2026 a 2035 con error < 1 mm', () => {
    let maxErr = 0;
    for (const p of crosscheck.points) {
      const h = model.heightExact(new Date(p.t));
      maxErr = Math.max(maxErr, Math.abs(h - p.utide));
    }
    expect(maxErr).toBeLessThan(0.001);
  });

  it('heightAt con caché nodal difiere < 2 mm de heightExact', () => {
    let maxErr = 0;
    for (const p of crosscheck.points.slice(0, 100)) {
      const t = new Date(p.t);
      maxErr = Math.max(maxErr, Math.abs(model.heightAt(t) - model.heightExact(t)));
    }
    expect(maxErr).toBeLessThan(0.002);
  });
});

describe('motor armónico vs verdad sintética (constantes conocidas)', () => {
  it('error de altura RMS < 3 cm y máximo < 10 cm proyectando 14 a 24 años después de la serie', () => {
    let sq = 0;
    let maxErr = 0;
    for (const p of crosscheck.points) {
      const e = model.heightAt(new Date(p.t)) - p.truth;
      sq += e * e;
      maxErr = Math.max(maxErr, Math.abs(e));
    }
    const rms = Math.sqrt(sq / crosscheck.points.length);
    expect(rms).toBeLessThan(0.03);
    expect(maxErr).toBeLessThan(0.1);
  });

  it('las constantes ajustadas recuperan las verdaderas (A ± 1 cm, g ± 3°) en los constituyentes principales', () => {
    for (const tc of crosscheck.trueConstants) {
      const fitted = station.constituents.find((c) => c.name === tc.name);
      expect(fitted, tc.name).toBeDefined();
      expect(Math.abs(fitted!.A - tc.A), tc.name).toBeLessThan(0.01);
      if (tc.A >= 0.05) {
        const dg = ((((fitted!.g - tc.g) % 360) + 540) % 360) - 180;
        expect(Math.abs(dg), tc.name).toBeLessThan(3);
      }
    }
    expect(Math.abs(station.datum.meanM - crosscheck.trueMean)).toBeLessThan(0.01);
  });

  it('pleamares y bajamares: error de hora < 10 min y de altura < 15 cm (criterio del doc, sección 6)', () => {
    const [from, to] = crosscheck.truthExtremesWindow.map((s) => new Date(s));
    const ours = findExtremes(model, from, to);
    const truth = crosscheck.truthExtremes.filter((e) => {
      const t = new Date(e.time).getTime();
      return t > from.getTime() + 3_600_000 && t < to.getTime() - 3_600_000;
    });
    expect(truth.length).toBeGreaterThanOrEqual(10);
    for (const te of truth) {
      const tt = new Date(te.time).getTime();
      const match = ours.find((o) => o.type === te.type && Math.abs(o.time.getTime() - tt) < 3 * 3_600_000);
      expect(match, `${te.type} ${te.time}`).toBeDefined();
      expect(Math.abs(match!.time.getTime() - tt) / 60_000).toBeLessThan(10);
      expect(Math.abs(match!.height - te.height)).toBeLessThan(0.15);
    }
  });
});
