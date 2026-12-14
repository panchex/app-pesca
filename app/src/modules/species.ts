/** Catálogo de especies (RF-6). Empaquetado en la app. Lista inicial POR VALIDAR por el dueño. */
import catalog from '@data/species/catalog.json';

export interface Species {
  id: string;
  scientificName: string;
  commonName: string;
  aliases: string[];
  englishName?: string;
  waters: ('mar' | 'lago' | 'rio')[];
  latMin: number | null;
  latMax: number | null;
  photo: { url: string; license: string; author: string; sourceUrl: string } | null;
  status: 'por-validar' | 'validada';
}

export const OTHER_SPECIES_ID = 'otro';

interface CatalogFile {
  status: string;
  label: string;
  species: Species[];
}

export const CATALOG = catalog as CatalogFile;
export const SPECIES: Species[] = CATALOG.species;

export function getSpecies(id: string | undefined): Species | undefined {
  return SPECIES.find((s) => s.id === id);
}

/** Especies probables primero según la latitud del GPS (RF-6.2); el resto después. Sin rango = no se puede filtrar. */
export function speciesForLatitude(lat: number | null, waterType?: 'mar' | 'lago' | 'rio', list: Species[] = SPECIES): { probable: Species[]; others: Species[] } {
  const byWater = (s: Species) => !waterType || s.waters.includes(waterType);
  const inRange = (s: Species) => lat !== null && s.latMin !== null && s.latMax !== null && lat >= Math.min(s.latMin, s.latMax) && lat <= Math.max(s.latMin, s.latMax);
  const sort = (a: Species, b: Species) => a.commonName.localeCompare(b.commonName, 'es');
  const probable = list.filter((s) => byWater(s) && inRange(s)).sort(sort);
  const others = list.filter((s) => !probable.includes(s)).sort(sort);
  return { probable, others };
}

const norm = (s: string) => s.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase();
export function searchSpecies(q: string, list: Species[] = SPECIES): Species[] {
  const n = norm(q.trim());
  if (!n) return list;
  return list.filter((s) => [s.commonName, s.scientificName, s.englishName ?? '', ...s.aliases].some((x) => norm(x).includes(n)));
}
