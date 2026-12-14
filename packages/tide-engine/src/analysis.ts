/** Análisis de una curva: pleamares y bajamares, estado actual, rango del ciclo y velocidad de cambio. */
import type { TideCurve } from './model';
import type { ExtremeType, TideExtreme } from './source';
import { MS_PER_HOUR, MS_PER_MINUTE, toMs } from './time';

export interface ExtremeOptions {
  /** paso de búsqueda en minutos (default 10) */
  stepMinutes?: number;
  /** descarta pares de extremos cuya diferencia de altura sea menor (default 0,02 m) */
  minRangeM?: number;
}

function refine(curve: TideCurve, a: number, b: number): number {
  // bisección sobre la derivada hasta ~1 segundo
  let ra = curve.rateAt(a);
  let lo = a;
  let hi = b;
  for (let i = 0; i < 40 && hi - lo > 1000; i++) {
    const mid = (lo + hi) / 2;
    const rm = curve.rateAt(mid);
    if (Math.sign(rm) === Math.sign(ra)) {
      lo = mid;
      ra = rm;
    } else hi = mid;
  }
  return (lo + hi) / 2;
}

/** Pleamares y bajamares en [from, to], ordenadas en el tiempo. */
export function findExtremes(curve: TideCurve, from: Date | number, to: Date | number, opts: ExtremeOptions = {}): TideExtreme[] {
  const step = (opts.stepMinutes ?? 10) * MS_PER_MINUTE;
  const minRange = opts.minRangeM ?? 0.02;
  const a = toMs(from);
  const b = toMs(to);
  const raw: TideExtreme[] = [];
  let tPrev = a;
  let rPrev = curve.rateAt(a);
  for (let t = a + step; t <= b + step; t += step) {
    const tt = Math.min(t, b);
    const r = curve.rateAt(tt);
    if (r === 0) {
      // derivada exactamente nula en la muestra: es el extremo
      if (rPrev !== 0) {
        const type: ExtremeType = rPrev > 0 ? 'high' : 'low';
        raw.push({ time: new Date(Math.round(tt)), height: curve.heightAt(tt), type });
      }
    } else if (rPrev !== 0 && Math.sign(r) !== Math.sign(rPrev)) {
      const te = refine(curve, tPrev, tt);
      const type: ExtremeType = rPrev > 0 ? 'high' : 'low';
      raw.push({ time: new Date(Math.round(te)), height: curve.heightAt(te), type });
    }
    tPrev = tt;
    if (r !== 0) rPrev = r;
    else rPrev = -rPrev; // tras un cero, el signo esperado es el opuesto
    if (tt === b) break;
  }
  // filtra oscilaciones pequeñas (aguas someras) que no son un cambio de marea útil
  const out: TideExtreme[] = [];
  for (const e of raw) {
    const last = out[out.length - 1];
    if (last && Math.abs(last.height - e.height) < minRange) {
      out.pop();
      continue;
    }
    if (last && last.type === e.type) {
      // tras filtrar quedaron dos del mismo tipo: conserva el más extremo
      if ((e.type === 'high' && e.height > last.height) || (e.type === 'low' && e.height < last.height)) out[out.length - 1] = e;
      continue;
    }
    out.push(e);
  }
  return out;
}

export type TideTrend = 'subiendo' | 'bajando';

export interface TideState {
  time: Date;
  heightM: number;
  trend: TideTrend;
  /** velocidad de cambio actual en cm/h (con signo) */
  rateCmPerHour: number;
  previous: TideExtreme;
  next: TideExtreme;
  minutesToNext: number;
  /**
   * "Fuerza" (decisión del dueño): rango del ciclo en curso, metros entre el extremo anterior y el siguiente,
   * más la velocidad de cambio. No hay datos de corrientes.
   */
  cycleRangeM: number;
  /** velocidad media del ciclo en curso en cm/h */
  meanCycleRateCmPerHour: number;
}

/** Estado de la marea en un instante. */
export function tideState(curve: TideCurve, at: Date | number, opts: ExtremeOptions = {}): TideState {
  const t = toMs(at);
  const ext = findExtremes(curve, t - 14 * MS_PER_HOUR, t + 14 * MS_PER_HOUR, opts);
  const prev = [...ext].reverse().find((e) => e.time.getTime() <= t);
  const next = ext.find((e) => e.time.getTime() > t);
  if (!prev || !next) throw new Error('No se encontraron extremos alrededor del instante (curva sin marea)');
  const rate = curve.rateAt(t);
  const durH = (next.time.getTime() - prev.time.getTime()) / MS_PER_HOUR;
  const range = Math.abs(next.height - prev.height);
  return {
    time: new Date(t),
    heightM: curve.heightAt(t),
    trend: next.type === 'high' ? 'subiendo' : 'bajando',
    rateCmPerHour: rate * 100,
    previous: prev,
    next,
    minutesToNext: Math.round((next.time.getTime() - t) / MS_PER_MINUTE),
    cycleRangeM: range,
    meanCycleRateCmPerHour: durH > 0 ? (range / durH) * 100 : 0,
  };
}

export interface SeriesPoint {
  time: Date;
  heightM: number;
}

export function series(curve: TideCurve, from: Date | number, to: Date | number, stepMinutes = 15): SeriesPoint[] {
  const out: SeriesPoint[] = [];
  const step = stepMinutes * MS_PER_MINUTE;
  for (let t = toMs(from); t <= toMs(to); t += step) out.push({ time: new Date(t), heightM: curve.heightAt(t) });
  return out;
}

/** Próximos n extremos desde un instante. */
export function nextExtremes(curve: TideCurve, from: Date | number, n = 4, opts: ExtremeOptions = {}): TideExtreme[] {
  const t = toMs(from);
  let span = 30 * MS_PER_HOUR;
  for (let i = 0; i < 6; i++) {
    const ext = findExtremes(curve, t, t + span, opts).filter((e) => e.time.getTime() > t);
    if (ext.length >= n) return ext.slice(0, n);
    span *= 2;
  }
  return findExtremes(curve, t, t + span, opts).slice(0, n);
}
