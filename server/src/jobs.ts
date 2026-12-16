// Ejecución de trabajos programados con estado, log y alerta tras 3 fallas seguidas.
import { mkdir, readFile, rename, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { stateRoot } from './datos.js';

export interface EstadoJob {
  ultimaEjecucion: string | null;
  ultimoOk: string | null;
  fallasSeguidas: number;
  ultimoError: string | null;
  ultimoMensaje: string | null;
  alertado: boolean;
}
const vacio = (): EstadoJob => ({ ultimaEjecucion: null, ultimoOk: null, fallasSeguidas: 0, ultimoError: null, ultimoMensaje: null, alertado: false });

const dirJobs = () => join(stateRoot(), 'jobs');

export async function leerEstado(name: string): Promise<EstadoJob> {
  try { return { ...vacio(), ...JSON.parse(await readFile(join(dirJobs(), `${name}.json`), 'utf8')) }; } catch { return vacio(); }
}
export async function leerTodos(): Promise<Record<string, EstadoJob>> {
  const { readdir } = await import('node:fs/promises');
  const out: Record<string, EstadoJob> = {};
  try {
    for (const f of await readdir(dirJobs())) if (f.endsWith('.json')) out[f.slice(0, -5)] = await leerEstado(f.slice(0, -5));
  } catch { /* sin estado todavía */ }
  return out;
}
async function guardar(name: string, e: EstadoJob) {
  await mkdir(dirJobs(), { recursive: true });
  const tmp = join(dirJobs(), `.${name}.tmp`);
  await writeFile(tmp, JSON.stringify(e, null, 2));
  await rename(tmp, join(dirJobs(), `${name}.json`));
}

/** Abre un issue en GitHub (necesita GITHUB_TOKEN con permiso de issues). Devuelve true si se creó. */
async function abrirIssue(titulo: string, cuerpo: string): Promise<boolean> {
  const repo = process.env.UPDATES_REPO;
  const token = process.env.GITHUB_TOKEN;
  if (!repo || !token) return false;
  const r = await fetch(`https://api.github.com/repos/${repo}/issues`, {
    method: 'POST',
    headers: { authorization: `Bearer ${token}`, accept: 'application/vnd.github+json', 'user-agent': 'app-pesca-server', 'content-type': 'application/json' },
    body: JSON.stringify({ title: titulo, body: cuerpo }),
  });
  return r.ok;
}

const dirAvisos = () => join(stateRoot(), 'avisos');
/** Avisa al dueño: issue si hay token; si no, queda pendiente en state/avisos y en /api/health. */
export async function avisar(titulo: string, cuerpo: string): Promise<boolean> {
  try { if (await abrirIssue(titulo, cuerpo)) return true; } catch (e) { console.error(`no se pudo abrir el issue: ${(e as Error).message}`); }
  await mkdir(dirAvisos(), { recursive: true });
  await writeFile(join(dirAvisos(), `${Date.now()}.json`), JSON.stringify({ titulo, cuerpo, creado: new Date().toISOString() }, null, 2));
  return false;
}
export async function avisosPendientes(): Promise<number> {
  const { readdir } = await import('node:fs/promises');
  try { return (await readdir(dirAvisos())).filter((f) => f.endsWith('.json')).length; } catch { return 0; }
}
/** Reintenta los avisos que quedaron guardados (cuando por fin hay token). */
export async function reintentarAvisos(): Promise<void> {
  const { readdir, unlink } = await import('node:fs/promises');
  let fs: string[] = [];
  try { fs = (await readdir(dirAvisos())).filter((f) => f.endsWith('.json')); } catch { return; }
  for (const f of fs) {
    const a = JSON.parse(await readFile(join(dirAvisos(), f), 'utf8'));
    try { if (await abrirIssue(a.titulo, a.cuerpo)) await unlink(join(dirAvisos(), f)); } catch { /* se reintenta en la próxima */ }
  }
}

export async function runJob(name: string, fn: () => Promise<string | void>): Promise<void> {
  const e = await leerEstado(name);
  e.ultimaEjecucion = new Date().toISOString();
  try {
    const msg = await fn();
    e.ultimoOk = new Date().toISOString();
    e.fallasSeguidas = 0;
    e.ultimoError = null;
    e.alertado = false;
    e.ultimoMensaje = msg || 'ok';
    console.log(`[${name}] ok: ${e.ultimoMensaje}`);
    await guardar(name, e);
  } catch (err) {
    e.fallasSeguidas += 1;
    e.ultimoError = (err as Error).stack ?? String(err);
    console.error(`[${name}] FALLÓ (${e.fallasSeguidas} seguidas): ${(err as Error).message}`);
    if (e.fallasSeguidas >= 3 && !e.alertado) {
      e.alertado = true;
      await avisar(`Servidor: el trabajo "${name}" falló ${e.fallasSeguidas} veces seguidas`, `Último error:\n\n\`\`\`\n${e.ultimoError}\n\`\`\`\n\nÚltimo éxito: ${e.ultimoOk ?? 'nunca'}`);
    }
    await guardar(name, e);
    process.exitCode = 1;
  }
}
