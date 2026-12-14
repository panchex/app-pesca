/**
 * Fotos: compresión al guardar (RF-1.3), hora desde EXIF (RF-4.2) y metadatos de la captura
 * escritos en el archivo SIN GPS (RF-4.4). Volver a codificar en canvas elimina el EXIF original (incluido el GPS).
 */
import piexif from 'piexifjs';
import { CONFIG } from '../config/appConfig';
import { zonedToUtc } from './time';

/** Comprime en el navegador. Devuelve JPEG sin metadatos. */
export async function compressImage(file: Blob, maxDim = CONFIG.photos.maxDimensionPx, quality = CONFIG.photos.jpegQuality): Promise<ArrayBuffer> {
  const bmp = await createImageBitmap(file);
  const scale = Math.min(1, maxDim / Math.max(bmp.width, bmp.height));
  const w = Math.round(bmp.width * scale);
  const h = Math.round(bmp.height * scale);
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  canvas.getContext('2d')!.drawImage(bmp, 0, 0, w, h);
  const blob: Blob = await new Promise((res, rej) => canvas.toBlob((b) => (b ? res(b) : rej(new Error('no se pudo comprimir'))), 'image/jpeg', quality));
  return blob.arrayBuffer();
}

/**
 * Hora de toma desde EXIF. Si trae OffsetTimeOriginal se usa; si no, se asume hora de Chile.
 * Devuelve null si la foto no trae fecha.
 */
export function exifDateToUtc(dateTimeOriginal: string | undefined, offset?: string, tz = CONFIG.timeZone): Date | null {
  if (!dateTimeOriginal) return null;
  const m = /^(\d{4}):(\d{2}):(\d{2})[ T](\d{2}):(\d{2}):(\d{2})/.exec(dateTimeOriginal);
  if (!m) return null;
  const [y, mo, d, h, mi, s] = m.slice(1).map(Number);
  if (offset && /^[+-]\d{2}:\d{2}$/.test(offset)) {
    const sign = offset[0] === '-' ? -1 : 1;
    const offMin = sign * (Number(offset.slice(1, 3)) * 60 + Number(offset.slice(4, 6)));
    return new Date(Date.UTC(y, mo - 1, d, h, mi, s) - offMin * 60000);
  }
  return zonedToUtc(y, mo, d, h, mi, s, tz);
}

export async function readPhotoTime(file: Blob): Promise<Date | null> {
  try {
    const exifr = (await import('exifr')).default;
    const tags = await exifr.parse(file, { pick: ['DateTimeOriginal', 'OffsetTimeOriginal'], reviveValues: false });
    return exifDateToUtc(tags?.DateTimeOriginal, tags?.OffsetTimeOriginal);
  } catch {
    return null;
  }
}

function bufToBinary(buf: ArrayBuffer): string {
  const b = new Uint8Array(buf);
  let s = '';
  for (let i = 0; i < b.length; i += 0x8000) s += String.fromCharCode(...b.subarray(i, i + 0x8000));
  return s;
}
function binaryToBuf(s: string): ArrayBuffer {
  const out = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i) & 0xff;
  return out.buffer;
}

/** Escribe los datos de la captura en el EXIF (ImageDescription como JSON ASCII), sin GPS. */
export function writeCatchMetadata(jpeg: ArrayBuffer, meta: Record<string, unknown>): ArrayBuffer {
  const bin = bufToBinary(jpeg);
  const ascii = JSON.stringify(meta).replace(/[\u0080-￿]/g, (c) => `\\u${c.charCodeAt(0).toString(16).padStart(4, '0')}`);
  const exif = { '0th': { [piexif.ImageIFD.ImageDescription]: ascii, [piexif.ImageIFD.Software]: 'app-pesca' }, Exif: {}, GPS: {}, '1st': {}, thumbnail: null };
  const stripped = piexif.remove(bin);
  const out = piexif.insert(piexif.dump(exif), stripped);
  return binaryToBuf(out);
}

export function readCatchMetadata(jpeg: ArrayBuffer): { meta: Record<string, unknown> | null; hasGps: boolean } {
  const ex = piexif.load(bufToBinary(jpeg));
  const desc = ex['0th']?.[piexif.ImageIFD.ImageDescription] as string | undefined;
  const hasGps = !!ex.GPS && Object.keys(ex.GPS).length > 0;
  return { meta: desc ? JSON.parse(desc) : null, hasGps };
}

/** Quita todo el EXIF (para compartir). */
export function stripExif(jpeg: ArrayBuffer): ArrayBuffer {
  return binaryToBuf(piexif.remove(bufToBinary(jpeg)));
}
