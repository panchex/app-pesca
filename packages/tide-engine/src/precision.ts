/** Etiqueta de precisión estimada según la distancia a la estación calibrada. Umbrales configurables. */

export type PrecisionLevel = 'alta' | 'media' | 'baja' | 'muy-baja' | 'ajustada';

export interface PrecisionThresholds {
  /** km hasta los que se considera precisión alta */
  highKm: number;
  mediumKm: number;
  lowKm: number;
}

/**
 * Valores por defecto (decisión del desarrollador, por validar en terreno):
 * en canales y fiordos el desfase cambia rápido con la geometría, por eso los radios son cortos.
 */
export const DEFAULT_PRECISION_THRESHOLDS: PrecisionThresholds = { highKm: 10, mediumKm: 30, lowKm: 80 };

export interface PrecisionInput {
  distanceKm: number;
  /** el usuario ajustó el desfase a mano observando en terreno */
  manuallyAdjusted?: boolean;
}

export interface PrecisionLabel {
  level: PrecisionLevel;
  distanceKm: number;
}

export function precisionFor(input: PrecisionInput, th: PrecisionThresholds = DEFAULT_PRECISION_THRESHOLDS): PrecisionLabel {
  const d = input.distanceKm;
  if (input.manuallyAdjusted) return { level: 'ajustada', distanceKm: d };
  const level: PrecisionLevel = d <= th.highKm ? 'alta' : d <= th.mediumKm ? 'media' : d <= th.lowKm ? 'baja' : 'muy-baja';
  return { level, distanceKm: d };
}

/** Distancia de gran círculo en km (haversine). */
export function distanceKm(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6371.0088;
  const r = Math.PI / 180;
  const dLat = (lat2 - lat1) * r;
  const dLon = (lon2 - lon1) * r;
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(lat1 * r) * Math.cos(lat2 * r) * Math.sin(dLon / 2) ** 2;
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(a)));
}
