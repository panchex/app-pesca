/** Base de datos local en IndexedDB mediante Dexie. */
import Dexie, { type Table } from 'dexie';
import type { Alert, CacheEntry, Catch, Lure, Photo, Profile, Setting, Spot, Trip } from './types';

export class PescaDB extends Dexie {
  spots!: Table<Spot, string>;
  photos!: Table<Photo, string>;
  catches!: Table<Catch, string>;
  lures!: Table<Lure, string>;
  trips!: Table<Trip, string>;
  alerts!: Table<Alert, string>;
  profile!: Table<Profile, string>;
  settings!: Table<Setting, string>;
  cache!: Table<CacheEntry, string>;

  constructor(name = 'app-pesca') {
    super(name);
    this.version(1).stores({
      spots: 'id, name, waterType, updatedAt',
      photos: 'id, ownerType, ownerId, createdAt',
      catches: 'id, spotId, time, speciesId, lureId',
      lures: 'id, name',
      trips: 'id, spotId, departure',
      alerts: 'id, spotId',
      profile: 'key',
      settings: 'key',
      cache: 'key, fetchedAt',
    });
  }
}

/** Tablas que el usuario exporta e importa (la caché no se exporta). */
export const USER_TABLES = ['spots', 'photos', 'catches', 'lures', 'trips', 'alerts', 'profile', 'settings'] as const;
export type UserTable = (typeof USER_TABLES)[number];

let instance: PescaDB | null = null;
export function db(): PescaDB {
  if (!instance) instance = new PescaDB();
  return instance;
}
/** Solo para pruebas. */
export function setDb(d: PescaDB): void {
  instance = d;
}

export function newId(): string {
  return crypto.randomUUID();
}

export function nowIso(): string {
  return new Date().toISOString();
}

export async function getSetting<T>(key: string, fallback: T): Promise<T> {
  const s = await db().settings.get(key);
  return s === undefined ? fallback : (s.value as T);
}
export async function setSetting(key: string, value: unknown): Promise<void> {
  await db().settings.put({ key, value });
}
