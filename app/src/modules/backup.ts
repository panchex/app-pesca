/** Exportar e importar todo en un archivo (RF-11.1). Siempre gratis. Lo exportable se puede importar. */
import { db, USER_TABLES, type UserTable } from '../db/db';
import type { Photo } from '../db/types';

export const BACKUP_FORMAT = 'app-pesca/backup';
export const BACKUP_VERSION = 1;

export interface BackupFile {
  format: typeof BACKUP_FORMAT;
  version: number;
  exportedAt: string;
  tables: Record<UserTable, unknown[]>;
}

function toBase64(buf: ArrayBuffer): string {
  const bytes = new Uint8Array(buf);
  let s = '';
  for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(s);
}
function fromBase64(b64: string): ArrayBuffer {
  const s = atob(b64);
  const out = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
  return out.buffer;
}

export async function exportAll(): Promise<BackupFile> {
  const d = db();
  const tables = {} as Record<UserTable, unknown[]>;
  for (const name of USER_TABLES) {
    const rows = await d.table(name).toArray();
    tables[name] = name === 'photos' ? (rows as Photo[]).map((p) => ({ ...p, data: toBase64(p.data) })) : rows;
  }
  return { format: BACKUP_FORMAT, version: BACKUP_VERSION, exportedAt: new Date().toISOString(), tables };
}

export function backupToBlob(b: BackupFile): Blob {
  return new Blob([JSON.stringify(b)], { type: 'application/json' });
}

export class BackupFormatError extends Error {}

export function parseBackup(text: string): BackupFile {
  let j: BackupFile;
  try {
    j = JSON.parse(text);
  } catch {
    throw new BackupFormatError('El archivo no es JSON válido');
  }
  if (j.format !== BACKUP_FORMAT) throw new BackupFormatError('El archivo no es un respaldo de la app');
  if (j.version > BACKUP_VERSION) throw new BackupFormatError('El respaldo es de una versión más nueva de la app');
  for (const name of USER_TABLES) if (!Array.isArray(j.tables?.[name])) throw new BackupFormatError(`Falta la tabla ${name}`);
  return j;
}

/**
 * Importa un respaldo. mode "merge" agrega y reemplaza por id; "replace" borra lo local primero.
 */
export async function importAll(b: BackupFile, mode: 'merge' | 'replace' = 'merge'): Promise<Record<UserTable, number>> {
  const d = db();
  const counts = {} as Record<UserTable, number>;
  await d.transaction('rw', USER_TABLES.map((n) => d.table(n)), async () => {
    for (const name of USER_TABLES) {
      const t = d.table(name);
      if (mode === 'replace') await t.clear();
      const rows = name === 'photos' ? (b.tables.photos as (Omit<Photo, 'data'> & { data: string })[]).map((p) => ({ ...p, data: fromBase64(p.data) })) : b.tables[name];
      await t.bulkPut(rows as never[]);
      counts[name] = rows.length;
    }
  });
  return counts;
}
