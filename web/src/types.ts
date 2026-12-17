// Tipos de la web. Los de spots, capturas y equipo copian los nombres de campo del modelo de la app
// (core/.../model/Models.kt, formato de respaldo), para que la sincronización con la API sea directa.

export type WaterType = 'mar' | 'lago' | 'rio';
export type FishingType = 'mar_playa' | 'mar_roca' | 'mar_bote' | 'rio' | 'lago_playa' | 'lago_roca';
export type GearKind = 'senuelo' | 'cana' | 'carrete' | 'linea' | 'conjunto';

export interface Spot {
  id: string;
  name: string;
  lat: number;
  lon: number;
  waterType: WaterType;
  waterBodyName?: string | null;
  regionCode?: string | null;
  notes?: string | null;
  origin?: 'propio' | 'recibido' | 'base';
  createdAt: number;
  updatedAt: number;
  fishingType?: FishingType | null;
}

export interface Catch {
  id: string;
  spotId?: string | null;
  time: number;
  timeSource: 'ahora' | 'exif' | 'manual';
  speciesId?: string | null;
  speciesOtherText?: string | null;
  lengthCm?: number | null;
  weightKg?: number | null;
  setId?: string | null;
  lure?: string | null;
  notes?: string | null;
  createdAt: number;
}

export interface Lure {
  id: string;
  name: string;
  kind: GearKind;
  type?: string | null;
  color?: string | null;
  weightG?: number | null;
  brand?: string | null;
  spec?: string | null;
  favorite?: boolean;
  fishingTypes?: FishingType[];
  createdAt: number;
}

export interface Species {
  id: string;
  commonName: string;
  scientificName?: string;
  waters?: WaterType[];
}

/** Spot público para la portada: nombre referencial, nunca el de la app ni el de un usuario. */
export interface PublicSpot {
  id: string;
  nombreReferencial: string;
  lat: number;
  lon: number;
  waterType: WaterType;
  fishingType: FishingType | null;
  region?: string;
}

/** Aviso público de la campanita: réplica de una notificación de la app marcada como pública. */
export interface PublicNotice {
  id: string;
  fecha: string; // YYYY-MM-DD
  tipo: 'premio' | 'novedad' | 'temporada';
  titulo: string;
  detalle?: string;
}

export interface Fuente<T> {
  datos: T;
  /** 'servidor' si vino del LXC; 'ejemplo' si es de muestra (EJEMPLO, NO REAL) */
  origen: 'servidor' | 'ejemplo' | 'catalogo-app';
}

export const FISHING_LABEL: Record<FishingType, string> = {
  mar_playa: 'Mar, playa',
  mar_roca: 'Mar, roca',
  mar_bote: 'Mar, bote',
  rio: 'Río',
  lago_playa: 'Lago, playa',
  lago_roca: 'Lago, roca',
};

export const WATER_LABEL: Record<WaterType, string> = { mar: 'Mar', lago: 'Lago', rio: 'Río' };

export const GEAR_LABEL: Record<GearKind, string> = {
  senuelo: 'Señuelo',
  cana: 'Caña',
  carrete: 'Carrete',
  linea: 'Línea',
  conjunto: 'Conjunto',
};
