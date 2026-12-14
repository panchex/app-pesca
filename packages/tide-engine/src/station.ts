/** Formato versionado de constantes armónicas por estación (lo genera tools/tides/fit_harmonics.py). */
import { hasConstituent } from './constituents';

export const STATION_SCHEMA = 'app-pesca/tide-station';
export const STATION_SCHEMA_VERSION = 1;

export type DataStatus = 'real' | 'sintetico' | 'ejemplo';

export interface StationConstituent {
  name: string;
  /** amplitud en metros */
  A: number;
  /** fase de Greenwich en grados */
  g: number;
  A_ci?: number;
  g_ci?: number;
  snr?: number;
}

export interface TideStation {
  schema: typeof STATION_SCHEMA;
  schemaVersion: number;
  id: string;
  name: string;
  lat: number;
  lon: number;
  /** real: ajustada con datos reales; sintetico: serie generada para pruebas; ejemplo: marcador */
  status: DataStatus;
  /** Obligatorio cuando status no es "real": debe decir "EJEMPLO, NO REAL" o "SINTÉTICO, NO REAL". */
  label?: string;
  source: {
    name: string;
    citation?: string;
    url?: string;
    seriesStart?: string;
    seriesEnd?: string;
    nObs?: number;
  };
  fit: {
    tool: string;
    method?: string;
    nodal: boolean;
    trend: boolean;
    fittedAt: string;
    constitSelection?: string;
  };
  datum: {
    /** nivel medio del periodo ajustado, en metros sobre el cero de la serie */
    meanM: number;
    /** desplazamiento para mostrar alturas sobre el nivel de reducción de sondas (NRS). null hasta calibrar contra SHOA. */
    chartDatumOffsetM: number | null;
    description?: string;
  };
  validation?: {
    method: string;
    holdoutStart?: string;
    holdoutEnd?: string;
    rmseM?: number;
    nObs?: number;
    varianceExplainedPct?: number;
  };
  constituents: StationConstituent[];
}

export class StationFormatError extends Error {}

/** Valida estructura mínima y devuelve la estación tipada. Lanza StationFormatError si algo falta. */
export function parseStation(json: unknown): TideStation {
  const s = json as Partial<TideStation>;
  const fail = (m: string): never => {
    throw new StationFormatError(m);
  };
  if (!s || typeof s !== 'object') fail('JSON vacío');
  if (s.schema !== STATION_SCHEMA) fail(`schema inválido: ${String(s.schema)}`);
  if (s.schemaVersion !== STATION_SCHEMA_VERSION) fail(`versión no soportada: ${String(s.schemaVersion)}`);
  if (typeof s.lat !== 'number' || typeof s.lon !== 'number') fail('lat/lon faltan');
  if (!s.datum || typeof s.datum.meanM !== 'number') fail('datum.meanM falta');
  if (!Array.isArray(s.constituents) || s.constituents.length === 0) fail('sin constituyentes');
  for (const c of s.constituents!) {
    if (!hasConstituent(c.name)) fail(`constituyente desconocido: ${c.name}`);
    if (!Number.isFinite(c.A) || !Number.isFinite(c.g)) fail(`A/g inválidos en ${c.name}`);
  }
  if (s.status !== 'real' && !(s.label && /NO REAL/i.test(s.label))) {
    fail('una estación no real debe llevar label "EJEMPLO, NO REAL" o "SINTÉTICO, NO REAL"');
  }
  return s as TideStation;
}
