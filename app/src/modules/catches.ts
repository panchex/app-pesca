/** Capturas (RF-4) y equipo (RF-5). */
import { db, newId, nowIso } from '../db/db';
import type { Catch, Environment, Lure, Photo, Profile } from '../db/types';
import { OTHER_SPECIES_ID } from './species';

export interface CatchInput {
  spotId?: string;
  time: Date;
  timeSource: Catch['timeSource'];
  lat?: number;
  lon?: number;
  environment?: Environment;
  speciesId?: string;
  speciesOtherText?: string;
  lengthCm?: number;
  weightKg?: number;
  lureId?: string;
  rod?: string;
  reel?: string;
  notes?: string;
  photo?: { data: ArrayBuffer; mime: string; takenAt?: string };
}

const posOrUndef = (n: number | undefined) => (n !== undefined && Number.isFinite(n) && n > 0 ? n : undefined);

export async function saveCatch(input: CatchInput): Promise<Catch> {
  const d = db();
  const id = newId();
  let photoId: string | undefined;
  const c: Catch = {
    id,
    spotId: input.spotId,
    time: input.time.toISOString(),
    timeSource: input.timeSource,
    lat: input.lat,
    lon: input.lon,
    environment: input.environment,
    speciesId: input.speciesId,
    speciesOtherText: input.speciesId === OTHER_SPECIES_ID ? input.speciesOtherText?.trim() || undefined : undefined,
    lengthCm: posOrUndef(input.lengthCm),
    weightKg: posOrUndef(input.weightKg),
    lureId: input.lureId,
    rod: input.rod?.trim() || undefined,
    reel: input.reel?.trim() || undefined,
    notes: input.notes?.trim() || undefined,
    createdAt: nowIso(),
  };
  await d.transaction('rw', d.catches, d.photos, d.profile, async () => {
    if (input.photo) {
      photoId = newId();
      const p: Photo = { id: photoId, ownerType: 'catch', ownerId: id, mime: input.photo.mime, data: input.photo.data, takenAt: input.photo.takenAt, createdAt: nowIso(), shared: false };
      await d.photos.add(p);
      c.photoId = photoId;
    }
    await d.catches.add(c);
    // la app propone lo último usado (RF-4.3)
    const prof = (await d.profile.get('profile')) ?? defaultProfile();
    prof.lastUsed = { lureId: c.lureId ?? prof.lastUsed?.lureId, rod: c.rod ?? prof.lastUsed?.rod, reel: c.reel ?? prof.lastUsed?.reel, speciesId: c.speciesId ?? prof.lastUsed?.speciesId };
    await d.profile.put(prof);
  });
  return c;
}

export function defaultProfile(): Profile {
  return { key: 'profile', remindDaysBefore: 7, exempt: false };
}

export async function getProfile(): Promise<Profile> {
  return (await db().profile.get('profile')) ?? defaultProfile();
}

export async function deleteCatch(id: string): Promise<void> {
  const d = db();
  await d.transaction('rw', d.catches, d.photos, async () => {
    await d.photos.where({ ownerType: 'catch', ownerId: id }).delete();
    await d.catches.delete(id);
  });
}

export async function updateCatchEnvironment(id: string, env: Environment): Promise<void> {
  await db().catches.update(id, { environment: env });
}

/** Capturas con el clima pendiente (se guardaron sin red): se completan al volver la señal. */
export async function catchesPendingWeather(): Promise<Catch[]> {
  return db().catches.filter((c) => !!c.environment?.pending?.includes('weather')).toArray();
}

export async function listCatches(): Promise<Catch[]> {
  return db().catches.orderBy('time').reverse().toArray();
}

// ---------- Equipo ----------
export interface LureInput {
  name: string;
  type?: string;
  color?: string;
  weightG?: number;
  quantity?: number;
}

export async function saveLure(input: LureInput, id?: string): Promise<Lure> {
  const name = input.name.trim();
  if (!name) throw new Error('gear.error.nombre');
  const existing = id ? await db().lures.get(id) : undefined;
  const lure: Lure = {
    id: id ?? newId(),
    name,
    type: input.type?.trim() || undefined,
    color: input.color?.trim() || undefined,
    weightG: posOrUndef(input.weightG),
    quantity: input.quantity !== undefined && Number.isFinite(input.quantity) && input.quantity >= 0 ? Math.floor(input.quantity) : undefined,
    createdAt: existing?.createdAt ?? nowIso(),
  };
  await db().lures.put(lure);
  return lure;
}

export async function deleteLure(id: string): Promise<void> {
  await db().lures.delete(id);
}

export interface LureStats {
  lure: Lure;
  catches: Catch[];
  spotIds: string[];
}

/** Al elegir un señuelo: sus capturas, en qué spots y con qué condiciones (RF-5.2). */
export async function lureStats(lureId: string): Promise<LureStats | undefined> {
  const lure = await db().lures.get(lureId);
  if (!lure) return undefined;
  const catches = await db().catches.where('lureId').equals(lureId).toArray();
  catches.sort((a, b) => b.time.localeCompare(a.time));
  const spotIds = [...new Set(catches.map((c) => c.spotId).filter((x): x is string => !!x))];
  return { lure, catches, spotIds };
}
