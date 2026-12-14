/** Ubicación, regiones y cuerpos de agua (autocompletar RF-1.2). */
import waterbodiesExample from '@data/waterbodies/ejemplo.json';
import regionsList from '@data/geo/regiones-lista.json';

export interface Position {
  lat: number;
  lon: number;
  accuracyM?: number;
}

/** Adaptador de ubicación: en el APK usa Capacitor Geolocation; en web, navigator.geolocation. */
export interface LocationProvider {
  current(): Promise<Position>;
}

export const browserLocation: LocationProvider = {
  current: () =>
    new Promise((resolve, reject) => {
      if (!('geolocation' in navigator)) return reject(new Error('sin GPS'));
      navigator.geolocation.getCurrentPosition(
        (p) => resolve({ lat: p.coords.latitude, lon: p.coords.longitude, accuracyM: p.coords.accuracy }),
        (e) => reject(e),
        { enableHighAccuracy: true, timeout: 20000 },
      );
    }),
};

export async function capacitorLocation(): Promise<LocationProvider> {
  const { Geolocation } = await import('@capacitor/geolocation');
  return {
    current: async () => {
      const p = await Geolocation.getCurrentPosition({ enableHighAccuracy: true, timeout: 20000 });
      return { lat: p.coords.latitude, lon: p.coords.longitude, accuracyM: p.coords.accuracy };
    },
  };
}

export async function getLocationProvider(): Promise<LocationProvider> {
  const { Capacitor } = await import('@capacitor/core');
  return Capacitor.isNativePlatform() ? capacitorLocation() : browserLocation;
}

// ---------- Regiones ----------
export interface RegionInfo {
  code: string;
  name: string;
}
export const REGIONS: RegionInfo[] = (regionsList as { regions: RegionInfo[] }).regions;

type Ring = [number, number][];
interface RegionFeature {
  properties: { code: string; name: string };
  geometry: { type: 'Polygon' | 'MultiPolygon'; coordinates: Ring[] | Ring[][] };
}

function inRing(lon: number, lat: number, ring: Ring): boolean {
  let inside = false;
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const [xi, yi] = ring[i];
    const [xj, yj] = ring[j];
    if (yi > lat !== yj > lat && lon < ((xj - xi) * (lat - yi)) / (yj - yi) + xi) inside = !inside;
  }
  return inside;
}

export function pointInFeature(lon: number, lat: number, f: RegionFeature): boolean {
  const polys = (f.geometry.type === 'Polygon' ? [f.geometry.coordinates] : f.geometry.coordinates) as Ring[][];
  return polys.some((rings) => inRing(lon, lat, rings[0]) && !rings.slice(1).some((h) => inRing(lon, lat, h)));
}

/**
 * Región desde el GPS. Necesita data/geo/regiones.geojson (lo genera tools/osm/regions.py).
 * Si no está, devuelve null y la interfaz pide elegir la región a mano.
 */
export function regionFromPoint(lat: number, lon: number, features: RegionFeature[] | null): RegionInfo | null {
  if (!features) return null;
  const f = features.find((x) => pointInFeature(lon, lat, x));
  return f ? { code: f.properties.code, name: f.properties.name } : null;
}

// ---------- Cuerpos de agua ----------
export interface WaterBody {
  id: string;
  name: string;
  type: 'lago' | 'rio';
  regionCode: string;
  commune?: string;
}

interface WaterBodyFile {
  status: string;
  label?: string;
  items: WaterBody[];
}

const realFiles = import.meta.glob<WaterBodyFile>('@data/waterbodies/real/*.json', { eager: true, import: 'default' });

export function loadWaterBodies(): { items: WaterBody[]; isExample: boolean } {
  const real = Object.values(realFiles).flatMap((f) => f.items);
  if (real.length > 0) return { items: real, isExample: false };
  return { items: (waterbodiesExample as WaterBodyFile).items, isExample: true };
}

export interface WaterBodySuggestion {
  body: WaterBody;
  /** texto a mostrar: con la comuna al lado si el nombre se repite en la región */
  label: string;
}

const norm = (s: string) => s.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase().trim();

export function suggestWaterBodies(query: string, type: 'lago' | 'rio', regionCode: string | null, items: WaterBody[], limit = 8): WaterBodySuggestion[] {
  const q = norm(query);
  const pool = items.filter((b) => b.type === type && (!regionCode || b.regionCode === regionCode));
  const counts = new Map<string, number>();
  for (const b of pool) counts.set(norm(b.name), (counts.get(norm(b.name)) ?? 0) + 1);
  return pool
    .filter((b) => !q || norm(b.name).includes(q))
    .sort((a, b) => {
      const sa = norm(a.name).startsWith(q) ? 0 : 1;
      const sb = norm(b.name).startsWith(q) ? 0 : 1;
      return sa - sb || a.name.localeCompare(b.name, 'es');
    })
    .slice(0, limit)
    .map((body) => ({ body, label: (counts.get(norm(body.name)) ?? 0) > 1 && body.commune ? `${body.name} (${body.commune})` : body.name }));
}
