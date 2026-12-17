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

/** Ítem de /datos/spots-base. `nombreWeb` y `publico` son campos propuestos (docs/web-propuesta.md). */
interface SpotBase {
  id: string;
  name: string;
  nombreWeb?: string;
  publico?: boolean;
  lat: number;
  lon: number;
  waterType?: WaterType;
  fishingType: FishingType | null;
  region?: string;
}

export async function spotsPublicos(): Promise<Fuente<PublicSpot[]>> {
  const doc = await vigente<{ items: SpotBase[] }>('spots-base');
  if (doc?.items?.length) {
    // Solo los marcados públicos y con nombre referencial: nunca se muestra el nombre de la app.
    const datos = doc.items
      .filter((s) => s.publico === true && s.nombreWeb)
      .map((s) => ({
        id: s.id,
        nombreReferencial: s.nombreWeb!,
        lat: s.lat,
        lon: s.lon,
        waterType: s.waterType ?? aguaDe(s.fishingType),
        fishingType: s.fishingType,
        region: s.region,
      }));
    if (datos.length) return { datos, origen: 'servidor' };
  }
  const ej = await json<{ items: PublicSpot[] }>('ejemplos/spots-publicos.json').catch(() => ({ items: [] }));
  return { datos: ej.items, origen: 'ejemplo' };
}

export async function avisosPublicos(): Promise<Fuente<PublicNotice[]>> {
  const doc = await vigente<{ items: PublicNotice[] }>('avisos-publicos');
  if (doc?.items) return { datos: ordenar(doc.items), origen: 'servidor' };
  const ej = await json<{ items: PublicNotice[] }>('ejemplos/avisos.json').catch(() => ({ items: [] }));
  return { datos: ordenar(ej.items), origen: 'ejemplo' };
}

export async function especies(): Promise<Fuente<Species[]>> {
  const doc = await vigente<{ species: Species[] }>('especies');
  if (doc?.species?.length) return { datos: porNombre(doc.species), origen: 'servidor' };
  return { datos: porNombre((catalogoApp as { species: Species[] }).species), origen: 'catalogo-app' };
}

const ordenar = (a: PublicNotice[]) => [...a].sort((x, y) => y.fecha.localeCompare(x.fecha));
const porNombre = (a: Species[]) => [...a].sort((x, y) => x.commonName.localeCompare(y.commonName, 'es'));
const aguaDe = (f: FishingType | null): WaterType => (f?.startsWith('mar') ? 'mar' : f?.startsWith('lago') ? 'lago' : 'rio');
