/** Spots (RF-1): alta, edición y borrado. Todos privados. El punto real nunca sale del dispositivo. */
import { db, newId, nowIso } from '../db/db';
import type { Spot, WaterType } from '../db/types';

export interface SpotInput {
  name: string;
  lat: number;
  lon: number;
  waterType: WaterType;
  waterBodyId?: string;
  waterBodyName?: string;
  region?: string;
  commune?: string;
  notes?: string;
}

export class ValidationError extends Error {
  constructor(public readonly field: string, message: string) {
    super(message);
  }
}

export function validateSpot(s: SpotInput): SpotInput {
  const name = s.name?.trim();
  if (!name) throw new ValidationError('name', 'spots.error.nombre');
  if (!Number.isFinite(s.lat) || s.lat < -90 || s.lat > 90) throw new ValidationError('lat', 'spots.error.coordenada');
  if (!Number.isFinite(s.lon) || s.lon < -180 || s.lon > 180) throw new ValidationError('lon', 'spots.error.coordenada');
  if (!['mar', 'lago', 'rio'].includes(s.waterType)) throw new ValidationError('waterType', 'spots.error.tipo');
  // en mar no hay nombre de cuerpo de agua: solo la región (RF-1.2)
  const isSea = s.waterType === 'mar';
  return {
    ...s,
    name,
    waterBodyId: isSea ? undefined : s.waterBodyId,
    waterBodyName: isSea ? undefined : s.waterBodyName?.trim() || undefined,
    notes: s.notes?.trim() || undefined,
  };
}

export async function createSpot(input: SpotInput): Promise<Spot> {
  const v = validateSpot(input);
  const now = nowIso();
  const spot: Spot = { ...v, id: newId(), origin: 'propio', createdAt: now, updatedAt: now };
  await db().spots.add(spot);
  return spot;
}

export async function updateSpot(id: string, patch: Partial<SpotInput> & Pick<Spot, never>, extra: Partial<Pick<Spot, 'tideManualOffset'>> = {}): Promise<Spot> {
  const cur = await db().spots.get(id);
  if (!cur) throw new Error('spot no existe');
  const v = validateSpot({ ...cur, ...patch });
  const next: Spot = { ...cur, ...v, ...extra, updatedAt: nowIso() };
  await db().spots.put(next);
  return next;
}

/** Borra el spot y sus fotos. Las capturas quedan, sin spot asociado. */
export async function deleteSpot(id: string): Promise<void> {
  const d = db();
  await d.transaction('rw', d.spots, d.photos, d.catches, async () => {
    await d.photos.where({ ownerType: 'spot', ownerId: id }).delete();
    await d.catches.where('spotId').equals(id).modify((c) => {
      delete c.spotId;
    });
    await d.spots.delete(id);
  });
}

export async function listSpots(): Promise<Spot[]> {
  return db().spots.orderBy('name').toArray();
}

export async function getSpot(id: string): Promise<Spot | undefined> {
  return db().spots.get(id);
}
