// Migraciones SQL numeradas (server/migrations/NNN_*.sql) con tabla de versiones.
import { readdir, readFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { pool } from './db.js';

const dir = join(dirname(fileURLToPath(import.meta.url)), '..', 'migrations');

const client = await pool.connect();
try {
  await client.query(
    'create table if not exists schema_migrations (nombre text primary key, aplicada_en timestamptz not null default now())',
  );
  const hechas = new Set((await client.query('select nombre from schema_migrations')).rows.map((r) => r.nombre));
  const archivos = (await readdir(dir)).filter((f) => /^\d+_.*\.sql$/.test(f)).sort();
  for (const f of archivos) {
    if (hechas.has(f)) continue;
    await client.query('begin');
    try {
      await client.query(await readFile(join(dir, f), 'utf8'));
      await client.query('insert into schema_migrations (nombre) values ($1)', [f]);
      await client.query('commit');
      console.log(`migración aplicada: ${f}`);
    } catch (e) {
      await client.query('rollback');
      throw e;
    }
  }
  console.log('migraciones al día');
} finally {
  client.release();
  await pool.end();
}
