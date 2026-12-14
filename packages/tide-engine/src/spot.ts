/** Marea para un spot: elige la estación más cercana, aplica desfases y etiqueta la precisión. */
import { HarmonicModel, type TideCurve } from './model';
import { combineOffsets, NO_OFFSET, withOffset, type TideOffset } from './offset';
import { DEFAULT_PRECISION_THRESHOLDS, distanceKm, precisionFor, type PrecisionLabel, type PrecisionThresholds } from './precision';
import type { TideStation } from './station';

export type WaterType = 'mar' | 'lago' | 'rio';

/** Punto secundario con desfase medido respecto de una estación de referencia (por ejemplo, contra la tabla SHOA). */
export interface SecondaryPoint {
  id: string;
  name: string;
  lat: number;
  lon: number;
  referenceStationId: string;
  offset: TideOffset;
  status: 'real' | 'ejemplo';
}

export interface SpotTideInput {
  lat: number;
  lon: number;
  waterType: WaterType;
  /** ajuste manual del usuario */
  manualOffset?: TideOffset;
}

export type SpotTideResult =
  | { kind: 'sin-marea'; reason: 'lago' | 'rio' }
  | { kind: 'sin-estacion' }
  | {
      kind: 'ok';
      curve: TideCurve;
      station: TideStation;
      secondary?: SecondaryPoint;
      offset: TideOffset;
      precision: PrecisionLabel;
    };

const modelCache = new WeakMap<TideStation, HarmonicModel>();
export function modelFor(station: TideStation): HarmonicModel {
  let m = modelCache.get(station);
  if (!m) {
    m = new HarmonicModel(station);
    modelCache.set(station, m);
  }
  return m;
}

export function resolveSpotTide(
  spot: SpotTideInput,
  stations: TideStation[],
  secondaries: SecondaryPoint[] = [],
  thresholds: PrecisionThresholds = DEFAULT_PRECISION_THRESHOLDS,
): SpotTideResult {
  if (spot.waterType !== 'mar') return { kind: 'sin-marea', reason: spot.waterType };
  if (stations.length === 0) return { kind: 'sin-estacion' };

  type Cand = { d: number; station: TideStation; secondary?: SecondaryPoint };
  const cands: Cand[] = stations.map((s) => ({ d: distanceKm(spot.lat, spot.lon, s.lat, s.lon), station: s }));
  for (const p of secondaries) {
    const ref = stations.find((s) => s.id === p.referenceStationId);
    if (ref) cands.push({ d: distanceKm(spot.lat, spot.lon, p.lat, p.lon), station: ref, secondary: p });
  }
  cands.sort((a, b) => a.d - b.d);
  const best = cands[0];
  let offset = best.secondary ? best.secondary.offset : NO_OFFSET;
  const manual = spot.manualOffset;
  const adjusted = !!manual && (manual.timeMinutes !== 0 || manual.heightFactor !== 1 || manual.heightOffsetM !== 0);
  if (adjusted) offset = combineOffsets(offset, manual!);
  const curve = withOffset(modelFor(best.station), offset);
  return {
    kind: 'ok',
    curve,
    station: best.station,
    secondary: best.secondary,
    offset,
    precision: precisionFor({ distanceKm: best.d, manuallyAdjusted: adjusted }, thresholds),
  };
}
