/**
 * Síntesis armónica: h(t) = media + Σ F·A·cos(2π(U+V) − g).
 * Misma convención que utide.reconstruct (fase de Greenwich, corrección nodal exacta, sin tendencia).
 */
import { CONST, constituentIndex } from './constituents';
import { computeFUV } from './fuv';
import type { TideStation } from './station';
import { MS_PER_HOUR, toMs, toUtideDays } from './time';

/** Curva de marea síncrona en metros, con tiempo en ms UTC. */
export interface TideCurve {
  heightAt(ms: number): number;
  /** derivada en metros por hora */
  rateAt(ms: number): number;
  /** nivel medio de la curva (m) */
  readonly meanM: number;
}

const DEG = Math.PI / 180;

export class HarmonicModel implements TideCurve {
  readonly meanM: number;
  private readonly idx: Int32Array;
  private readonly amp: Float64Array;
  private readonly phase: Float64Array; // radianes
  private readonly omega: Float64Array; // radianes por hora
  private readonly lat: number;
  // caché de F y U: varían con el ciclo nodal (18,6 años); se recalculan cada 6 horas
  private cacheKey = Number.NaN;
  private cacheF: Float64Array | null = null;
  private cacheU: Float64Array | null = null;

  constructor(station: Pick<TideStation, 'lat' | 'constituents' | 'datum'>) {
    this.meanM = station.datum.meanM;
    this.lat = station.lat;
    const n = station.constituents.length;
    this.idx = new Int32Array(n);
    this.amp = new Float64Array(n);
    this.phase = new Float64Array(n);
    this.omega = new Float64Array(n);
    station.constituents.forEach((c, k) => {
      const i = constituentIndex(c.name);
      this.idx[k] = i;
      this.amp[k] = c.A;
      this.phase[k] = c.g * DEG;
      this.omega[k] = 2 * Math.PI * CONST[i].freq;
    });
  }

  /** Altura exacta (F, U y V evaluados en el instante). Es la referencia para pruebas. */
  heightExact(t: Date | number): number {
    const jd = toUtideDays(t);
    const { F, U, V } = computeFUV(jd, this.lat);
    let h = this.meanM;
    for (let k = 0; k < this.idx.length; k++) {
      const i = this.idx[k];
      h += F[i] * this.amp[k] * Math.cos(2 * Math.PI * (U[i] + V[i]) - this.phase[k]);
    }
    return h;
  }

  private fu(ms: number): { F: Float64Array; U: Float64Array } {
    const key = Math.floor(ms / (6 * MS_PER_HOUR));
    if (key !== this.cacheKey || !this.cacheF || !this.cacheU) {
      const { F, U } = computeFUV(toUtideDays((key + 0.5) * 6 * MS_PER_HOUR), this.lat);
      this.cacheF = F;
      this.cacheU = U;
      this.cacheKey = key;
    }
    return { F: this.cacheF, U: this.cacheU };
  }

  /** Altura con F y U en caché (diferencia < 1 mm frente a heightExact). V siempre exacto. */
  heightAt(t: Date | number): number {
    const ms = toMs(t);
    const { F, U } = this.fu(ms);
    const { V } = computeFUV(toUtideDays(ms), this.lat);
    let h = this.meanM;
    for (let k = 0; k < this.idx.length; k++) {
      const i = this.idx[k];
      h += F[i] * this.amp[k] * Math.cos(2 * Math.PI * (U[i] + V[i]) - this.phase[k]);
    }
    return h;
  }

  /** dh/dt en m/h (derivada analítica con la frecuencia de cada constituyente). */
  rateAt(t: Date | number): number {
    const ms = toMs(t);
    const { F, U } = this.fu(ms);
    const { V } = computeFUV(toUtideDays(ms), this.lat);
    let r = 0;
    for (let k = 0; k < this.idx.length; k++) {
      const i = this.idx[k];
      r -= F[i] * this.amp[k] * this.omega[k] * Math.sin(2 * Math.PI * (U[i] + V[i]) - this.phase[k]);
    }
    return r;
  }
}
