/** Tablas de constituyentes (exportadas desde UTide con tools/tides/export_constants.py). */
import table from './ut_constants.json';

export interface ConstRow {
  name: string;
  freq: number; // ciclos por hora
  doodson: (number | null)[];
  semi: number | null;
  ishallow: number | null;
  nshallow: number | null;
}

interface Tables {
  source: string;
  const: ConstRow[];
  sat: { iconst: number[]; deldood: number[][]; phcorr: number[]; amprat: number[]; ilatfac: number[] };
  shallow: { iconst: number[]; iname: number[]; coef: number[] };
}

export const TABLES = table as unknown as Tables;
export const CONST = TABLES.const;
export const NCONST = CONST.length;

const INDEX = new Map<string, number>(CONST.map((c, i) => [c.name.toUpperCase(), i]));

export function constituentIndex(name: string): number {
  const i = INDEX.get(name.toUpperCase());
  if (i === undefined) throw new Error(`Constituyente desconocido: ${name}`);
  return i;
}

export function hasConstituent(name: string): boolean {
  return INDEX.has(name.toUpperCase());
}

/** Índices (base 0) de los constituyentes de aguas someras, en el mismo orden que UTide. */
export const SHALLOW_K: number[] = CONST.map((c, i) => (c.ishallow !== null ? i : -1)).filter((i) => i >= 0);
