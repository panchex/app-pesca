/**
 * Mapas sin conexión por provincia (RF-10). Cada provincia es un archivo PMTiles (vectorial OSM)
 * que se descarga una vez y se guarda en la Cache Storage del teléfono.
 * Las URLs de descarga salen de data/maps/packs.json + la variable VITE_MAPS_BASE_URL (sin claves).
 */
import packsFile from '@data/maps/packs.json';

export interface MapPack {
  id: string;
  region: string;
  name: string;
  file: string;
  sizeMB: number | null;
  builtAt: string | null;
}

export const PACKS_FILE = packsFile as { baseUrl: string; attribution: string; label?: string; packs: MapPack[] };
export const MAP_ATTRIBUTION = PACKS_FILE.attribution;
const CACHE_NAME = 'app-pesca-mapas-v1';

export function mapsBaseUrl(env: Record<string, string | undefined> = import.meta.env as Record<string, string | undefined>): string | null {
  const u = env.VITE_MAPS_BASE_URL;
  return u && /^https?:\/\//.test(u) ? u.replace(/\/$/, '') : null;
}

export function packUrl(pack: MapPack, base: string | null): string | null {
  return base ? `${base}/${pack.file}` : null;
}

/** Estilo mínimo de MapLibre para un PMTiles con el esquema de Protomaps (agua, tierra, caminos, nombres). */
export function packStyle(pmtilesUrl: string, dark: boolean): Record<string, unknown> {
  const c = dark
    ? { bg: '#0e1a22', water: '#12384a', land: '#16242d', road: '#3d5562', text: '#cfe3ec' }
    : { bg: '#f2efe9', water: '#a9d3e8', land: '#e8e4d8', road: '#ffffff', text: '#2b3a42' };
  return {
    version: 8,
    glyphs: undefined,
    sources: { osm: { type: 'vector', url: `pmtiles://${pmtilesUrl}`, attribution: MAP_ATTRIBUTION } },
    layers: [
      { id: 'fondo', type: 'background', paint: { 'background-color': c.bg } },
      { id: 'tierra', type: 'fill', source: 'osm', 'source-layer': 'landuse', paint: { 'fill-color': c.land } },
      { id: 'agua', type: 'fill', source: 'osm', 'source-layer': 'water', paint: { 'fill-color': c.water } },
      { id: 'caminos', type: 'line', source: 'osm', 'source-layer': 'roads', paint: { 'line-color': c.road, 'line-width': 1.2 } },
    ],
  };
}

/** Estilo sin mapa base: solo fondo. Se usa cuando no hay paquete descargado ni red. */
export function blankStyle(dark: boolean): Record<string, unknown> {
  return { version: 8, sources: {}, layers: [{ id: 'fondo', type: 'background', paint: { 'background-color': dark ? '#0e1a22' : '#f2efe9' } }] };
}

export async function isPackStored(pack: MapPack, base: string | null): Promise<boolean> {
  const url = packUrl(pack, base);
  if (!url || typeof caches === 'undefined') return false;
  const c = await caches.open(CACHE_NAME);
  return (await c.match(url)) !== undefined;
}

/** Descarga un paquete completo con progreso. Lo guarda en la caché para uso sin red. */
export async function downloadPack(pack: MapPack, base: string | null, onProgress?: (fraction: number) => void): Promise<void> {
  const url = packUrl(pack, base);
  if (!url) throw new Error('No hay servidor de mapas configurado (VITE_MAPS_BASE_URL).');
  const res = await fetch(url);
  if (!res.ok || !res.body) throw new Error(`Descarga fallida (${res.status})`);
  const total = Number(res.headers.get('content-length')) || 0;
  const reader = res.body.getReader();
  const chunks: Uint8Array[] = [];
  let got = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    chunks.push(value);
    got += value.length;
    if (total) onProgress?.(got / total);
  }
  const blob = new Blob(chunks as BlobPart[], { type: 'application/octet-stream' });
  const c = await caches.open(CACHE_NAME);
  await c.put(url, new Response(blob, { headers: { 'content-length': String(blob.size) } }));
  onProgress?.(1);
}

export async function deletePack(pack: MapPack, base: string | null): Promise<void> {
  const url = packUrl(pack, base);
  if (!url || typeof caches === 'undefined') return;
  await (await caches.open(CACHE_NAME)).delete(url);
}

/** Lee un paquete guardado como archivo (para abrirlo con FileSource de pmtiles, sin red). */
export async function storedPackFile(pack: MapPack, base: string | null): Promise<File | null> {
  const url = packUrl(pack, base);
  if (!url || typeof caches === 'undefined') return null;
  const r = await (await caches.open(CACHE_NAME)).match(url);
  return r ? new File([await r.blob()], pack.file) : null;
}
