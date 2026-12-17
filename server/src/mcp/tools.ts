// Herramientas del MCP: SOLO LECTURA, fijas, sin shell ni texto libre.
// Los únicos procesos que se lanzan son `systemctl show` y `journalctl -u`, con binarios por ruta absoluta,
// argumentos armados por nosotros y el nombre de la unidad tomado de una lista cerrada.
import { execFile } from 'node:child_process';
import { createHash } from 'node:crypto';
import { readdirSync, readFileSync, realpathSync, statSync, statfsSync } from 'node:fs';
import { hostname, loadavg, totalmem, freemem, uptime } from 'node:os';
import { extname, join, sep } from 'node:path';
import { promisify } from 'node:util';
import { z } from 'zod';
import type { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import type { McpConfig } from './config.js';

const run = promisify(execFile);

export const UNIDADES_LOG: Record<string, string> = {
  api: 'app-pesca-api.service',
  files: 'app-pesca-files.service',
  sync: 'app-pesca-sync.service',
  updates: 'app-pesca-updates.service',
  backup: 'app-pesca-backup.service',
  'job-normativa': 'app-pesca-job@normativa.service',
  'job-mareas-validacion': 'app-pesca-job@mareas-validacion.service',
  'job-datos-verificar': 'app-pesca-job@datos-verificar.service',
  'job-avisos': 'app-pesca-job@avisos.service',
  mcp: 'app-pesca-mcp.service',
  postgresql: 'postgresql@17-main.service',
};
const SERVICIOS = ['app-pesca-api.service', 'app-pesca-files.service', 'app-pesca-mcp.service', 'postgresql@17-main.service'];
const TIMERS = [
  'app-pesca-sync.timer',
  'app-pesca-updates.timer',
  'app-pesca-backup.timer',
  'app-pesca-job-normativa.timer',
  'app-pesca-job-mareas-validacion.timer',
  'app-pesca-job-datos-verificar.timer',
  'app-pesca-job-avisos.timer',
];

/** Quita de la salida cualquier cosa con pinta de secreto o de dirección de administración. */
export function redactar(t: string): string {
  return t
    .replace(/(authorization\s*[:=]\s*)(bearer\s+)?\S+/gi, '$1[redactado]')
    .replace(/\bbearer\s+[A-Za-z0-9._~+/=-]{8,}/gi, 'Bearer [redactado]')
    .replace(/\b(access_token|refresh_token|id_token|client_secret|token|secret|password|passwd|pwd|api[_-]?key|code)(["']?\s*[:=]\s*["']?)[^\s"'&,;}]+/gi, '$1$2[redactado]')
    .replace(/\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*/g, '[jwt-redactado]')
    .replace(/\b(postgres(?:ql)?:\/\/[^:\s/]+:)[^@\s]+@/gi, '$1[redactado]@')
    .replace(/\b192\.168\.88\.\d{1,3}\b/g, '[ip-admin]');
}

async function show(unidad: string) {
  try {
    const { stdout } = await run('/usr/bin/systemctl', ['show', unidad, '--no-pager', '-p', 'LoadState,ActiveState,SubState,Result,NRestarts,ActiveEnterTimestamp,NextElapseUSecRealtime,LastTriggerUSec'], { timeout: 8000, env: { LANG: 'C' } });
    const o: Record<string, string> = {};
    for (const l of stdout.split('\n')) {
      const i = l.indexOf('=');
      if (i > 0 && l.slice(i + 1)) o[l.slice(0, i)] = l.slice(i + 1);
    }
    return o;
  } catch {
    return { error: 'no disponible' };
  }
}

function disco(ruta: string) {
  try {
    const s = statfsSync(ruta);
    const total = s.blocks * s.bsize;
    const libre = s.bavail * s.bsize;
    return { ruta, totalGB: +(total / 1e9).toFixed(2), libreGB: +(libre / 1e9).toFixed(2), usoPct: +(100 * (1 - libre / total)).toFixed(1) };
  } catch {
    return { ruta, error: 'no disponible' };
  }
}

function leerJobs(cfg: McpConfig) {
  const dir = join(cfg.stateRoot, 'jobs');
  const out: unknown[] = [];
  let nombres: string[] = [];
  try {
    nombres = readdirSync(dir).filter((f) => /^[a-z0-9-]{1,60}\.json$/.test(f)).slice(0, 64);
  } catch {
    return out;
  }
  for (const f of nombres) {
    try {
      const ruta = join(dir, f);
      if (statSync(ruta).size > 65536) continue;
      out.push({ job: f.slice(0, -5), ...JSON.parse(readFileSync(ruta, 'utf8')) });
    } catch {
      out.push({ job: f.slice(0, -5), error: 'estado ilegible' });
    }
  }
  return out;
}

function avisosPendientes(cfg: McpConfig): number {
  try {
    return readdirSync(join(cfg.stateRoot, 'avisos')).filter((f) => f.endsWith('.json')).length;
  } catch {
    return 0;
  }
}

// ---- /datos
const SEGMENTO = /^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$/;
function resolverDatos(cfg: McpConfig, ruta: string): { abs: string; raiz: string } {
  const raiz = realpathSync(join(cfg.filesRoot, 'datos'));
  const partes = ruta.split('/').filter((p) => p !== '');
  if (partes.length > 6 || !partes.every((p) => SEGMENTO.test(p) && !p.includes('..'))) throw new Error('ruta no válida');
  const abs = realpathSync(join(raiz, ...partes)); // resuelve enlaces simbólicos
  if (abs !== raiz && !abs.startsWith(raiz + sep)) throw new Error('ruta fuera de /datos');
  return { abs, raiz };
}
const TEXTO = new Set(['.json', '.md', '.txt']);

const ok = (texto: string) => ({ content: [{ type: 'text' as const, text: texto }] });
const err = (texto: string) => ({ content: [{ type: 'text' as const, text: texto }], isError: true });
const RO = { readOnlyHint: true, destructiveHint: false, idempotentHint: true, openWorldHint: false };

export function registrarHerramientas(server: McpServer, cfg: McpConfig, auditar: (tool: string, datos: Record<string, unknown>, ms: number, ok: boolean) => void) {
  const envolver = <A>(nombre: string, f: (a: A) => Promise<ReturnType<typeof ok>> | ReturnType<typeof ok>) => async (a: A) => {
    const t0 = Date.now();
    try {
      const r = await f(a);
      auditar(nombre, (a ?? {}) as Record<string, unknown>, Date.now() - t0, !(r as any).isError);
      return r;
    } catch (e) {
      auditar(nombre, (a ?? {}) as Record<string, unknown>, Date.now() - t0, false);
      // Los errores de sistema de archivos no deben revelar rutas del servidor.
      return err(`Error: ${(e as any).code ? 'no existe o no es accesible' : (e as Error).message}`);
    }
  };

  server.registerTool(
    'estado',
    { title: 'Estado del servidor', description: 'Resumen de solo lectura: hostname, uptime, carga, memoria, disco, servicios y temporizadores systemd, y el último resultado de cada job.', inputSchema: {}, annotations: RO },
    envolver('estado', async () => {
      const [servicios, timers] = await Promise.all([Promise.all(SERVICIOS.map(async (u) => ({ unidad: u, ...(await show(u)) }))), Promise.all(TIMERS.map(async (u) => ({ unidad: u, ...(await show(u)) })))]);
      const r = {
        hostname: hostname(),
        uptimeHoras: +(uptime() / 3600).toFixed(2),
        carga: loadavg().map((x) => +x.toFixed(2)),
        memoriaMB: { total: Math.round(totalmem() / 1048576), libre: Math.round(freemem() / 1048576) },
        disco: [disco('/'), disco(cfg.filesRoot)],
        servicios,
        timers,
        jobs: leerJobs(cfg),
        avisosPendientes: avisosPendientes(cfg),
      };
      return ok(redactar(JSON.stringify(r, null, 1)));
    }),
  );

  server.registerTool(
    'logs',
    {
      title: 'Logs de un servicio',
      description: 'Últimas líneas del journal de un servicio de la lista cerrada. Máximo 500 líneas. Se redactan tokens, contraseñas y direcciones de administración.',
      inputSchema: { servicio: z.enum(Object.keys(UNIDADES_LOG) as [string, ...string[]]).describe('Servicio'), lineas: z.number().int().min(1).max(500).default(100).describe('Número de líneas (1-500)') },
      annotations: RO,
    },
    envolver<{ servicio: string; lineas: number }>('logs', async ({ servicio, lineas }) => {
      const unidad = UNIDADES_LOG[servicio];
      if (!unidad) return err('servicio no permitido');
      const n = Math.min(Math.max(Math.trunc(lineas ?? 100), 1), 500);
      const { stdout } = await run('/usr/bin/journalctl', ['-u', unidad, '-n', String(n), '--no-pager', '-o', 'short-iso', '-q'], { timeout: 10000, maxBuffer: 4 * 1024 * 1024, env: { LANG: 'C' } });
      const t = redactar(stdout);
      return ok(t.length > 150_000 ? `[recortado]\n${t.slice(-150_000)}` : t || '(sin líneas)');
    }),
  );

  server.registerTool(
    'jobs_listar',
    { title: 'Jobs', description: 'Estado guardado de cada job (último resultado, fallos seguidos) y próximo/último disparo de sus temporizadores.', inputSchema: {}, annotations: RO },
    envolver('jobs_listar', async () => {
      const timers = await Promise.all(TIMERS.map(async (u) => ({ unidad: u, ...(await show(u)) })));
      return ok(redactar(JSON.stringify({ jobs: leerJobs(cfg), timers, avisosPendientes: avisosPendientes(cfg) }, null, 1)));
    }),
  );

  server.registerTool(
    'datos_listar',
    {
      title: 'Listar /datos',
      description: 'Lista archivos y carpetas bajo /datos (tamaño y fecha). Sin ruta lista la raíz.',
      inputSchema: { ruta: z.string().max(200).default('').describe('Ruta relativa bajo /datos, p. ej. "especies" o "especies/fotos"') },
      annotations: RO,
    },
    envolver<{ ruta: string }>('datos_listar', async ({ ruta }) => {
      const { abs } = resolverDatos(cfg, ruta ?? '');
      if (!statSync(abs).isDirectory()) return err('no es una carpeta');
      const items = readdirSync(abs)
        .filter((n) => !n.startsWith('.'))
        .slice(0, 300)
        .map((n) => {
          const s = statSync(join(abs, n));
          return { nombre: n, tipo: s.isDirectory() ? 'carpeta' : 'archivo', bytes: s.isDirectory() ? undefined : s.size, modificado: s.mtime.toISOString() };
        });
      return ok(JSON.stringify({ ruta: ruta || '/', items }, null, 1));
    }),
  );

  server.registerTool(
    'datos_leer',
    {
      title: 'Leer un archivo de /datos',
      description: 'Lee un archivo de texto (.json, .md, .txt) bajo /datos. Devuelve hasta 100 000 bytes desde `desde`, con el tamaño total y el sha256 del archivo.',
      inputSchema: {
        ruta: z.string().min(1).max(200).describe('Ruta relativa bajo /datos, p. ej. "especies/index.json"'),
        desde: z.number().int().min(0).default(0).describe('Byte inicial'),
        bytes: z.number().int().min(1).max(100_000).default(100_000).describe('Bytes a leer (máx. 100000)'),
      },
      annotations: RO,
    },
    envolver<{ ruta: string; desde: number; bytes: number }>('datos_leer', async ({ ruta, desde, bytes }) => {
      const { abs } = resolverDatos(cfg, ruta);
      const s = statSync(abs);
      if (!s.isFile()) return err('no es un archivo');
      if (!TEXTO.has(extname(abs).toLowerCase())) return err('solo se leen archivos .json, .md y .txt');
      if (s.size > 5 * 1024 * 1024) return err('archivo de más de 5 MB');
      const todo = readFileSync(abs);
      const sha256 = createHash('sha256').update(todo).digest('hex');
      const ini = Math.min(Math.max(desde ?? 0, 0), s.size);
      const largo = Math.min(Math.max(bytes ?? 100_000, 1), 100_000);
      const trozo = todo.subarray(ini, ini + largo).toString('utf8');
      return ok(JSON.stringify({ ruta, tamanoBytes: s.size, sha256, desde: ini, devueltos: Math.min(largo, s.size - ini), hayMas: ini + largo < s.size, contenido: redactar(trozo) }, null, 1));
    }),
  );
}
