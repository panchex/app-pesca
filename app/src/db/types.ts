/** Modelo de datos local (sección 8 del documento). Todo vive en el teléfono. */
import type { TideOffset, WaterType } from '@app-pesca/tide-engine';

export type { WaterType };
export type ID = string;

export interface Spot {
  id: ID;
  name: string;
  /** coordenada REAL: nunca sale del dispositivo */
  lat: number;
  lon: number;
  waterType: WaterType;
  waterBodyId?: string;
  waterBodyName?: string;
  region?: string;
  commune?: string;
  notes?: string;
  origin: 'propio' | 'recibido';
  originId?: string;
  tideManualOffset?: TideOffset;
  createdAt: string;
  updatedAt: string;
}

export interface Photo {
  id: ID;
  ownerType: 'spot' | 'catch';
  ownerId: ID;
  mime: string;
  /** imagen comprimida, sin GPS */
  data: ArrayBuffer;
  takenAt?: string;
  createdAt: string;
  /** privada al nacer */
  shared: false;
}

export interface DataStamp {
  source: string;
  at: string; // fecha del dato o de la consulta
  status?: string; // real | sintetico | ejemplo | pronostico | historico
}

export interface Environment {
  tide?: {
    heightM: number;
    trend: 'subiendo' | 'bajando';
    rateCmPerHour: number;
    cycleRangeM: number;
    precision: string;
    stamp: DataStamp;
  };
  wind?: { speedKmh: number; gustKmh: number; directionDeg: number; stamp: DataStamp };
  wave?: { heightM: number; periodS?: number; directionDeg?: number; stamp: DataStamp };
  moon: { phaseName: string; illuminationPct: number; stamp: DataStamp };
  sun?: { sunrise?: string; sunset?: string };
  /** clima pendiente cuando no había red al guardar */
  pending?: ('weather')[];
}

export interface Catch {
  id: ID;
  spotId?: ID;
  time: string; // UTC ISO
  /** GPS de la captura (local) */
  lat?: number;
  lon?: number;
  timeSource: 'ahora' | 'exif' | 'manual';
  environment?: Environment;
  speciesId?: string; // 'otro' permitido
  speciesOtherText?: string;
  lengthCm?: number;
  weightKg?: number;
  lureId?: ID;
  rod?: string;
  reel?: string;
  notes?: string;
  photoId?: ID;
  createdAt: string;
}

export interface Lure {
  id: ID;
  name: string;
  type?: string;
  color?: string;
  weightG?: number;
  quantity?: number;
  createdAt: string;
}

export interface Companion {
  id: ID; // identificador interno distinto por acompañante
  nickname: string;
  relation: 'adulto' | 'menor';
}

export interface Expense {
  id: ID;
  amountCLP: number;
  note: string;
}

export interface Trip {
  id: ID;
  spotId: ID;
  departure: string; // UTC ISO
  shift?: 'dia' | 'tarde' | 'noche';
  companions: Companion[];
  expenses: Expense[];
  notificationIds: number[];
  forecastFetchedAt?: string;
  createdAt: string;
}

export type TidePhaseFilter = 'subiendo' | 'bajando' | 'cerca-pleamar' | 'cerca-bajamar';

export interface Alert {
  id: ID;
  spotId: ID;
  enabled: boolean;
  maxWindKmh?: number;
  tidePhases: TidePhaseFilter[];
  hourFrom: number; // hora local 0-23
  hourTo: number; // hora local 1-24
  notificationIds: number[];
  createdAt: string;
}

export interface Profile {
  key: 'profile';
  licenseType?: 'continental' | 'maritima' | 'ambas';
  licenseDuration?: 'anual' | 'mensual' | 'semanal';
  purchaseDate?: string; // YYYY-MM-DD
  expiresOn?: string; // YYYY-MM-DD
  remindDaysBefore: number;
  exempt: boolean;
  lastUsed?: { lureId?: ID; rod?: string; reel?: string; speciesId?: string };
}

export interface Setting {
  key: string;
  value: unknown;
}

export interface CacheEntry {
  key: string;
  fetchedAt: string;
  value: unknown;
}
