// Lectura de datos del servidor (/datos/<tipo>/index.json → versión vigente) con respaldo de muestra.
// Todo lo que venga de ejemplo se marca en pantalla como EJEMPLO, NO REAL.
import catalogoApp from '../../data/species/catalog.json';
import type { Fuente, PublicNotice, PublicSpot, Species, WaterType, FishingType } from './types';

interface Indice {
  vigente: string | null;
  versiones: { version: string; file: string; status: string }[];
}

async function json<T>(url: string, ms = 5000): Promise<T> {
  const ctl = new AbortController();
  const t = setTimeout(() => ctl.abort(), ms);
  try {
    const r = await fetch(url, { signal: ctl.signal, headers: { Accept: 'application/json' } });
    if (!r.ok) throw new Error(`${url}: ${r.status}`);
    return (await r.json()) as T;
  } finally {
    clearTimeout(t);
  }
}

/** Documento vigente de un tipo de /datos, o null si no hay versión vigente o el servidor no responde. */
export async function vigente<T>(tipo: string): Promise<T | null> {
  try {
    const idx = await json<Indice>(`/datos/${tipo}/index.json`);
    const v = idx.versiones.find((x) => x.version === idx.vigente);
    if (!v || v.status !== 'real') return null;
    return await json<T>(`/datos/${tipo}/${v.file}`);
  } catch {
    return null;
  }
}

/** Ítem de /datos/spots-web (propuesto en docs/web-propuesta.md). */
interface SpotBase {
  id: string;
  nombreWeb?: string;
  publico?: boolean;
  lat: number;
  lon: number;
  waterType?: WaterType;
  fishingType: FishingType | null;
  region?: string;
}

// Lo que llega del servidor se valida antes de usarlo: tipos, largos y rangos.
// Todo se pinta como texto (JSX o textContent), nunca como HTML.
const AGUAS: WaterType[] = ['mar', 'lago', 'rio'];
const PESCAS = ['mar_playa', 'mar_roca', 'mar_bote', 'rio', 'lago_playa', 'lago_roca'];
const TIPOS_AVISO = ['premio', 'novedad', 'temporada'];
const texto = (v: unknown, max: number): string | null =>
  typeof v === 'string' && v.trim() && v.length <= max ? v.trim() : null;
const num = (v: unknown, min: number, max: number): number | null =>
  typeof v === 'number' && Number.isFinite(v) && v >= min && v <= max ? v : null;

function spotPublico(s: SpotBase): PublicSpot | null {
  // Solo los marcados públicos y con nombre referencial: nunca se muestra el nombre de la app.
  if (s?.publico !== true) return null;
  const nombre = texto(s.nombreWeb, 80);
  const id = texto(s.id, 64);
  const lat = num(s.lat, -90, 90);
  const lon = num(s.lon, -180, 180);
  if (!nombre || !id || lat === null || lon === null) return null;
  const fishingType = PESCAS.includes(s.fishingType as string) ? s.fishingType : null;
  const waterType = AGUAS.includes(s.waterType as WaterType) ? s.waterType! : aguaDe(fishingType);
  return { id, nombreReferencial: nombre, lat, lon, waterType, fishingType, region: texto(s.region, 60) ?? undefined };
}

function avisoPublico(a: PublicNotice): PublicNotice | null {
  const id = texto(a?.id, 64);
  const titulo = texto(a?.titulo, 140);
  const fecha = typeof a?.fecha === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(a.fecha) ? a.fecha : null;
  if (!id || !titulo || !fecha || !TIPOS_AVISO.includes(a.tipo)) return null;
  return { id, titulo, fecha, tipo: a.tipo, detalle: texto(a.detalle, 280) ?? undefined };
}

const validos = <A, B>(xs: unknown, f: (x: A) => B | null): B[] =>
  Array.isArray(xs) ? xs.map((x) => f(x as A)).filter((x): x is B => x !== null).slice(0, 2000) : [];

/** Spots públicos: el tipo `spots-web` trae SOLO los públicos con su nombre web (docs/web-propuesta.md §3). */
export async function spotsPublicos(): Promise<Fuente<PublicSpot[]>> {
  const doc = await vigente<{ items: SpotBase[] }>('spots-web');
  const datos = validos(doc?.items, spotPublico);
  if (datos.length) return { datos, origen: 'servidor' };
  const ej = await json<{ items: PublicSpot[] }>('ejemplos/spots-publicos.json').catch(() => ({ items: [] }));
  return { datos: ej.items, origen: 'ejemplo' };
}

export async function avisosPublicos(): Promise<Fuente<PublicNotice[]>> {
  const doc = await vigente<{ items: PublicNotice[] }>('avisos-publicos');
  if (doc && Array.isArray(doc.items)) return { datos: ordenar(validos(doc.items, avisoPublico).slice(0, 50)), origen: 'servidor' };
  const ej = await json<{ items: PublicNotice[] }>('ejemplos/avisos.json').catch(() => ({ items: [] }));
  return { datos: ordenar(ej.items), origen: 'ejemplo' };
}

export async function especies(): Promise<Fuente<Species[]>> {
  const doc = await vigente<{ species: Species[] }>('especies');
  const sp = Array.isArray(doc?.species) ? doc.species.filter((x) => texto(x?.id, 80) && texto(x?.commonName, 120)) : [];
  if (sp.length) return { datos: porNombre(sp), origen: 'servidor' };
  return { datos: porNombre((catalogoApp as { species: Species[] }).species), origen: 'catalogo-app' };
}

const ordenar = (a: PublicNotice[]) => [...a].sort((x, y) => y.fecha.localeCompare(x.fecha));
const porNombre = (a: Species[]) => [...a].sort((x, y) => x.commonName.localeCompare(y.commonName, 'es'));
const aguaDe = (f: FishingType | null): WaterType => (f?.startsWith('mar') ? 'mar' : f?.startsWith('lago') ? 'lago' : 'rio');
