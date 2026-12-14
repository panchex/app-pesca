/**
 * Marea por coordenada: desfase de hora y de altura respecto a una estación calibrada.
 * h_spot(t) = media + factor·(h_ref(t − Δt) − media) + desplazamiento
 */
import type { TideCurve } from './model';
import { MS_PER_MINUTE } from './time';

export interface TideOffset {
  /** minutos: positivo = la marea del spot ocurre después que en la estación */
  timeMinutes: number;
  /** factor sobre la amplitud (1 = igual) */
  heightFactor: number;
  /** metros sumados a la altura */
  heightOffsetM: number;
}

export const NO_OFFSET: TideOffset = { timeMinutes: 0, heightFactor: 1, heightOffsetM: 0 };

/** Suma dos desfases (por ejemplo, el de la estación secundaria y el ajuste manual del usuario). */
export function combineOffsets(a: TideOffset, b: TideOffset): TideOffset {
  return {
    timeMinutes: a.timeMinutes + b.timeMinutes,
    heightFactor: a.heightFactor * b.heightFactor,
    heightOffsetM: a.heightOffsetM * b.heightFactor + b.heightOffsetM,
  };
}

export function isIdentity(o: TideOffset): boolean {
  return o.timeMinutes === 0 && o.heightFactor === 1 && o.heightOffsetM === 0;
}

export function withOffset(curve: TideCurve, o: TideOffset): TideCurve {
  if (isIdentity(o)) return curve;
  if (!(o.heightFactor > 0)) throw new Error('heightFactor debe ser positivo');
  const dt = o.timeMinutes * MS_PER_MINUTE;
  const m = curve.meanM;
  return {
    meanM: m + o.heightOffsetM,
    heightAt: (ms: number) => m + o.heightFactor * (curve.heightAt(ms - dt) - m) + o.heightOffsetM,
    rateAt: (ms: number) => o.heightFactor * curve.rateAt(ms - dt),
  };
}
