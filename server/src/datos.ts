// Datos versionados: /datos/<tipo>/index.json + archivos inmutables <version>.json.
// Reglas: nunca se borra ni se sobrescribe un archivo; index.json se escribe de forma atómica;
// publicar deja la versión en "borrador"; solo "aprobar" (orden del dueño) la hace vigente.
import { createHash } from 'node:crypto';
import { chmod, mkdir, readFile, readdir, rename, stat, writeFile } from 'node:fs/promises';
import { join } from 'node:path';

export const TIPOS = [
  'normativa',
  'especies',
  'guias',
  'spots-base',
  'mareas-estaciones',
  'mareas-puntos',
  'config',
] as const;

/** Tipo de pesca de un spot base (la app lo usa para prellenar el equipo de la captura). null = sin clasificar. */
export const TIPOS_PESCA = ['mar_playa', 'mar_roca', 'mar_bote', 'rio', 'lago_playa', 'lago_roca'];
export const LADO_MAX_IMAGEN = 1600;

/** Lee el ancho y alto de un JPEG, PNG o WebP sin librerías. null si no se puede. */
export function dimensionesImagen(b: Buffer): { w: number; h: number } | null {
  try {
    if (b[0] === 0xff && b[1] === 0xd8) {
      let i = 2;
      while (i + 9 < b.length) {
        if (b[i] !== 0xff) { i++; continue; }
        const m = b[i + 1];
        if (m === 0xff) { i++; continue; }
        if (m >= 0xc0 && m <= 0xcf && m !== 0xc4 && m !== 0xc8 && m !== 0xcc) return { h: b.readUInt16BE(i + 5), w: b.readUInt16BE(i + 7) };
        if (m === 0xd8 || (m >= 0xd0 && m <= 0xd7) || m === 0x01) { i += 2; continue; }
        i += 2 + b.readUInt16BE(i + 2);
      }
      return null;
    }
    if (b[0] === 0x89 && b[1] === 0x50) return { w: b.readUInt32BE(16), h: b.readUInt32BE(20) };
    if (b.subarray(8, 12).toString() === 'WEBP') {
      const t = b.subarray(12, 16).toString();
      if (t === 'VP8 ') return { w: b.readUInt16LE(26) & 0x3fff, h: b.readUInt16LE(28) & 0x3fff };
      if (t === 'VP8L') return { w: 1 + (((b[22] & 0x3f) << 8) | b[21]), h: 1 + (((b[24] & 0xf) << 10) | (b[23] << 2) | ((b[22] & 0xc0) >> 6)) };
      if (t === 'VP8X') return { w: 1 + b.readUIntLE(24, 3), h: 1 + b.readUIntLE(27, 3) };
    }
  } catch { /* cabecera truncada */ }
  return null;
}
export type Tipo = (typeof TIPOS)[number];

export interface Version {
  version: string;
  file: string;
  sha256: string;
  sizeBytes: number;
  publishedAt: string;
  sourceDate: string;
  status: 'real' | 'borrador';
  notes: string;
}
export interface Index {
  schema: 'app-pesca/data-index';
  tipo: Tipo;
  vigente: string | null;
  versiones: Version[];
}

export function filesRoot(): string {
  const r = process.env.FILES_ROOT;
  if (!r) throw new Error('Falta FILES_ROOT');
  return r;
}
export const datosRoot = () => join(filesRoot(), 'datos');
export function stateRoot(): string {
  return process.env.STATE_DIR || join(filesRoot(), '..', 'state');
}

export function esTipo(t: string): t is Tipo {
  return (TIPOS as readonly string[]).includes(t);
}

export async function leerIndice(tipo: Tipo): Promise<Index> {
  try {
    return JSON.parse(await readFile(join(datosRoot(), tipo, 'index.json'), 'utf8')) as Index;
  } catch (e) {
    if ((e as NodeJS.ErrnoException).code === 'ENOENT') {
      return { schema: 'app-pesca/data-index', tipo, vigente: null, versiones: [] };
    }
    throw e;
  }
}

async function escribirIndice(idx: Index): Promise<void> {
  const dir = join(datosRoot(), idx.tipo);
  await mkdir(dir, { recursive: true });
  const tmp = join(dir, '.index.json.tmp');
  await writeFile(tmp, JSON.stringify(idx, null, 2) + '\n');
  await rename(tmp, join(dir, 'index.json')); // rename es atómico dentro del mismo directorio
}

/** Crea el index.json vacío de un tipo si no existe (así la app siempre recibe 200). */
export async function escribirIndiceSiFalta(tipo: Tipo): Promise<boolean> {
  try { await stat(join(datosRoot(), tipo, 'index.json')); return false; } catch { /* no existe */ }
  await escribirIndice({ schema: 'app-pesca/data-index', tipo, vigente: null, versiones: [] });
  return true;
}

/** Contenido de la versión vigente (o null si no hay). */
export async function leerVigente<T = unknown>(tipo: Tipo): Promise<T | null> {
  const idx = await leerIndice(tipo);
  const v = idx.versiones.find((x) => x.version === idx.vigente);
  if (!v) return null;
  return JSON.parse(await readFile(join(datosRoot(), tipo, v.file), 'utf8')) as T;
}

const LICENCIAS_LIBRES = ['CC0', 'CC BY', 'CC BY-SA'];
type J = Record<string, any>;
const esObj = (x: unknown): x is J => typeof x === 'object' && x !== null && !Array.isArray(x);

/** Validación mínima de forma por tipo. Devuelve la lista de problemas (vacía = válido). */
export function validar(tipo: Tipo, doc: unknown): string[] {
  const p: string[] = [];
  if (!esObj(doc)) return ['el archivo debe ser un objeto JSON'];
  switch (tipo) {
    case 'normativa': {
      if (doc.schema !== 'app-pesca/regulations') p.push('schema debe ser app-pesca/regulations');
      if (doc.schemaVersion !== 1) p.push('schemaVersion debe ser 1');
      if (doc.status === 'ejemplo' || /NO REAL/i.test(String(doc.label ?? ''))) p.push('es un EJEMPLO (no real): no se publica');
      if (!Array.isArray(doc.rules)) p.push('falta rules[]');
      else {
        const ids = new Set<string>();
        for (const r of doc.rules) {
          if (!esObj(r) || typeof r.id !== 'string') { p.push('regla sin id'); continue; }
          if (ids.has(r.id)) p.push(`id repetido: ${r.id}`);
          ids.add(r.id);
          if (!r.citation) p.push(`regla ${r.id} sin citation`);
        }
      }
      if (!esObj(doc.source) || !doc.source.url || !doc.source.sourceDate) p.push('falta source.url y source.sourceDate');
      break;
    }
    case 'especies': {
      if (!Array.isArray(doc.species)) { p.push('falta species[]'); break; }
      const ids = new Set<string>();
      for (const s of doc.species) {
        if (!esObj(s) || typeof s.id !== 'string') { p.push('especie sin id'); continue; }
        if (ids.has(s.id)) p.push(`id repetido: ${s.id}`);
        ids.add(s.id);
        if (s.photo) {
          if (!LICENCIAS_LIBRES.includes(s.photo.license)) p.push(`foto de ${s.id}: licencia no permitida (${s.photo.license})`);
          if (!s.photo.author || !s.photo.sourceUrl) p.push(`foto de ${s.id}: faltan author o sourceUrl`);
        }
      }
      break;
    }
    case 'guias': {
      if (doc.schema !== 'app-pesca/guides') p.push('schema debe ser app-pesca/guides');
      if (!Array.isArray(doc.guides)) { p.push('falta guides[]'); break; }
      const cats = ['nudos', 'montajes', 'tecnicas', 'seguridad'];
      const ids = new Set<string>();
      for (const g of doc.guides) {
        if (!esObj(g) || typeof g.id !== 'string') { p.push('guía sin id'); continue; }
        if (ids.has(g.id)) p.push(`id repetido: ${g.id}`);
        ids.add(g.id);
        if (!cats.includes(g.category)) p.push(`guía ${g.id}: category inválida`);
        if (typeof g.bodyMarkdown !== 'string' || !g.title) p.push(`guía ${g.id}: faltan title o bodyMarkdown`);
        for (const im of g.images ?? []) {
          if (!LICENCIAS_LIBRES.includes(im.license) || !im.author || !im.sourceUrl) p.push(`guía ${g.id}: imagen ${im.file} sin licencia libre, autor o fuente`);
        }
      }
      break;
    }
    case 'spots-base':
      if (doc.schema !== 'app-pesca/spots-base') p.push('schema debe ser app-pesca/spots-base');
      if (!Array.isArray(doc.items)) p.push('falta items[]');
      else {
        const ids = new Set<string>();
        for (const it of doc.items as any[]) {
          if (!it?.id || typeof it.id !== 'string') { p.push('spot sin id'); continue; }
          if (ids.has(it.id)) p.push(`spot ${it.id}: id duplicado`);
          ids.add(it.id);
          if (!('fishingType' in it)) p.push(`spot ${it.id}: falta fishingType (usa null si no se puede clasificar)`);
          else if (it.fishingType !== null) {
            if (!TIPOS_PESCA.includes(it.fishingType)) p.push(`spot ${it.id}: fishingType '${it.fishingType}' inválido (${TIPOS_PESCA.join(', ')} o null)`);
            else if (it.waterType && !String(it.fishingType).startsWith(it.waterType === 'rio' ? 'rio' : it.waterType === 'mar' ? 'mar_' : 'lago_')) p.push(`spot ${it.id}: fishingType ${it.fishingType} no corresponde a waterType ${it.waterType}`);
          }
        }
      }
      break;
    case 'mareas-estaciones':
      if (doc.schema !== 'app-pesca/tide-stations') p.push('schema debe ser app-pesca/tide-stations');
      if (!Array.isArray(doc.stations)) p.push('falta stations[]');
      else for (const s of doc.stations) {
        if (!s?.id || !Array.isArray(s.constituents)) p.push(`estación inválida: ${s?.id}`);
        else if (s.status !== 'real') p.push(`estación ${s.id}: status ${s.status}; solo se publican estaciones reales`);
      }
      break;
    case 'mareas-puntos':
      if (!Array.isArray(doc.items)) p.push('falta items[]');
      break;
    case 'config':
      if (doc.weather !== undefined && !esObj(doc.weather)) p.push('weather debe ser objeto');
      if (doc.notices !== undefined && !Array.isArray(doc.notices)) p.push('notices debe ser lista');
      break;
  }
  return p;
}

function hoyChile(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Santiago' }).format(new Date());
}

export async function publicar(
  tipo: Tipo,
  archivo: string,
  op: { sourceDate: string; notes?: string },
): Promise<Version> {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(op.sourceDate)) throw new Error('sourceDate debe ser YYYY-MM-DD');
  const buf = await readFile(archivo);
  let doc: unknown;
  try { doc = JSON.parse(buf.toString('utf8')); } catch { throw new Error('el archivo no es JSON válido'); }
  const problemas = validar(tipo, doc);
  if (problemas.length) throw new Error('no cumple el formato:\n - ' + problemas.join('\n - '));

  const idx = await leerIndice(tipo);
  const hoy = hoyChile();
  const n = idx.versiones.filter((v) => v.version.startsWith(hoy + '.')).length + 1;
  const version = `${hoy}.${n}`;
  const dir = join(datosRoot(), tipo);
  await mkdir(dir, { recursive: true });
  const file = `${version}.json`;
  const destino = join(dir, file);
  // flag wx: falla si existe; jamás se sobrescribe un archivo publicado.
  await writeFile(destino, buf, { flag: 'wx', mode: 0o644 });
  await chmod(destino, 0o444);
  const v: Version = {
    version,
    file,
    sha256: createHash('sha256').update(buf).digest('hex'),
    sizeBytes: buf.length,
    publishedAt: new Date().toISOString(),
    sourceDate: op.sourceDate,
    status: 'borrador',
    notes: op.notes ?? '',
  };
  idx.versiones.push(v);
  await escribirIndice(idx);
  return v;
}

/** Copia una imagen a /datos/especies/fotos o /datos/guias/img. Se escribe una sola vez: nunca se sobrescribe. */
export async function publicarImagen(donde: 'especies' | 'guias', nombre: string, archivo: string): Promise<{ ruta: string; sha256: string; sizeBytes: number }> {
  if (!/^[a-z0-9][a-z0-9._-]{0,80}\.(jpg|jpeg|png|webp)$/.test(nombre)) throw new Error('nombre de imagen inválido (minúsculas, sin espacios, .jpg/.png/.webp)');
  const buf = await readFile(archivo);
  const okMagic = (buf[0] === 0xff && buf[1] === 0xd8) || (buf[0] === 0x89 && buf[1] === 0x50) || buf.subarray(8, 12).toString() === 'WEBP';
  if (!okMagic) throw new Error('el archivo no parece una imagen jpg/png/webp');
  if (buf.length > 5_000_000) throw new Error('imagen de más de 5 MB');
  const dim = dimensionesImagen(buf);
  if (!dim) throw new Error('no se pudo leer el tamaño de la imagen');
  if (Math.max(dim.w, dim.h) > LADO_MAX_IMAGEN) throw new Error(`imagen de ${dim.w}x${dim.h}: el lado mayor no puede pasar de ${LADO_MAX_IMAGEN} px`);
  const dir = join(datosRoot(), donde, donde === 'especies' ? 'fotos' : 'img');
  await mkdir(dir, { recursive: true });
  const destino = join(dir, nombre);
  await writeFile(destino, buf, { flag: 'wx', mode: 0o644 });
  await chmod(destino, 0o444);
  return { ruta: `/datos/${donde}/${donde === 'especies' ? 'fotos' : 'img'}/${nombre}`, sha256: createHash('sha256').update(buf).digest('hex'), sizeBytes: buf.length };
}

/** Hace vigente una versión (solo por orden del dueño). Sirve también para volver a una anterior. */
export async function aprobar(tipo: Tipo, version: string): Promise<Version> {
  const idx = await leerIndice(tipo);
  const v = idx.versiones.find((x) => x.version === version);
  if (!v) throw new Error(`no existe la versión ${version} de ${tipo}`);
  v.status = 'real';
  idx.vigente = version;
  await escribirIndice(idx);
  return v;
}

/** Comprueba que cada archivo del índice existe y coincide con su sha256. */
export async function verificar(tipo: Tipo): Promise<string[]> {
  const idx = await leerIndice(tipo);
  const bad: string[] = [];
  for (const v of idx.versiones) {
    try {
      const buf = await readFile(join(datosRoot(), tipo, v.file));
      if (createHash('sha256').update(buf).digest('hex') !== v.sha256) bad.push(`${tipo}/${v.file}: sha256 distinto`);
    } catch { bad.push(`${tipo}/${v.file}: falta`); }
  }
  if (idx.vigente && !idx.versiones.some((v) => v.version === idx.vigente)) bad.push(`${tipo}: vigente apunta a una versión inexistente`);
  return bad;
}

export async function resumen(): Promise<Record<string, { vigente: string | null; versiones: number; ultimaPublicacion: string | null }>> {
  const out: Record<string, { vigente: string | null; versiones: number; ultimaPublicacion: string | null }> = {};
  for (const t of TIPOS) {
    const i = await leerIndice(t);
    out[t] = { vigente: i.vigente, versiones: i.versiones.length, ultimaPublicacion: i.versiones.at(-1)?.publishedAt ?? null };
  }
  return out;
}

export async function existeDir(p: string): Promise<boolean> {
  try { return (await stat(p)).isDirectory(); } catch { return false; }
}
export { readdir };
