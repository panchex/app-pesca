/** Marea en la app: carga estaciones empaquetadas y resuelve la marea de un spot (H5, RF-2). */
import {
  displayHeight,
  nextExtremes,
  parseStation,
  resolveSpotTide,
  series,
  tideState,
  type SecondaryPoint,
  type SpotTideResult,
  type TideExtreme,
  type TideState,
  type TideStation,
} from '@app-pesca/tide-engine';
import secondaryFile from '@data/tides/secondary/puntos.json';
import { CONFIG } from '../config/appConfig';
import type { Spot } from '../db/types';

const files = import.meta.glob('@data/tides/stations/*.json', { eager: true, import: 'default' });

export function loadStations(raw: unknown[] = Object.values(files)): TideStation[] {
  const out: TideStation[] = [];
  for (const j of raw) {
    try {
      out.push(parseStation(j));
    } catch (e) {
      console.warn('Estación de marea inválida, se omite:', e);
    }
  }
  // Si hay al menos una estación real, las sintéticas y de ejemplo no se usan.
  return out.some((s) => s.status === 'real') ? out.filter((s) => s.status === 'real') : out;
}

export const STATIONS = loadStations();
const SECONDARY = (secondaryFile as { items: SecondaryPoint[] }).items;

const th = { highKm: CONFIG.tides.precisionKm.high, mediumKm: CONFIG.tides.precisionKm.medium, lowKm: CONFIG.tides.precisionKm.low };

export function spotTide(spot: Pick<Spot, 'lat' | 'lon' | 'waterType' | 'tideManualOffset'>, stations = STATIONS): SpotTideResult {
  return resolveSpotTide({ lat: spot.lat, lon: spot.lon, waterType: spot.waterType, manualOffset: spot.tideManualOffset }, stations, SECONDARY, th);
}

export interface TideView {
  state: TideState;
  /** alturas para mostrar (sobre nivel medio o NRS) */
  heightShownM: number;
  nextExtremes: (TideExtreme & { heightShownM: number })[];
  nextHours: { time: Date; heightShownM: number }[];
  station: TideStation;
  precision: string;
  distanceKm: number;
  isRealData: boolean;
}

export function tideView(spot: Pick<Spot, 'lat' | 'lon' | 'waterType' | 'tideManualOffset'>, at: Date, stations = STATIONS): TideView | SpotTideResult {
  const r = spotTide(spot, stations);
  if (r.kind !== 'ok') return r;
  const state = tideState(r.curve, at);
  const show = (h: number) => displayHeight(h, r.station);
  const hours = CONFIG.tides.nextHoursWindow;
  return {
    state,
    heightShownM: show(state.heightM),
    nextExtremes: nextExtremes(r.curve, at, 4).map((e) => ({ ...e, heightShownM: show(e.height) })),
    nextHours: series(r.curve, at, at.getTime() + hours * 3_600_000, 15).map((p) => ({ time: p.time, heightShownM: show(p.heightM) })),
    station: r.station,
    precision: r.precision.level,
    distanceKm: r.precision.distanceKm,
    isRealData: r.station.status === 'real',
  };
}

export function isTideView(x: TideView | SpotTideResult): x is TideView {
  return 'state' in x;
}
