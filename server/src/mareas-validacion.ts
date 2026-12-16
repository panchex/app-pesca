// Validación diaria de mareas: predicho (mismo modelo que la app) vs observado del mareógrafo (IOC).
// Compara alturas SIN el nivel medio de cada ventana (el cero del sensor no es el de las constantes).
// Escribe /mareas/validacion.json (RMS y error máximo por estación, últimos 7 y 30 días).
import { mkdir, rename, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { filesRoot } from './datos.js';
import { cargar, modelo } from './mareas.js';
import type { Estacion } from './tides.js';
import { HarmonicModel } from './tides.js';

interface Obs { t: number; v: number }

export async function observacionesIoc(code: string, desde: number, hasta: number): Promise<Obs[]> {
  const f = (ms: number) => new Date(ms).toISOString().slice(0, 19).replace('T', ' ');
  const url = `https://www.ioc-sealevelmonitoring.org/service.php?query=data&code=${encodeURIComponent(code)}&timestart=${encodeURIComponent(f(desde))}&timestop=${encodeURIComponent(f(hasta))}&format=json`;
  const r = await fetch(url, { signal: AbortSignal.timeout(60_000), headers: { 'user-agent': 'app-pesca-server' } });
  if (!r.ok) throw new Error(`IOC ${code}: HTTP ${r.status}`);
  const filas = (await r.json()) as { slevel: number; stime: string; sensor: string }[];
  const porSensor = new Map<string, { slevel: number; stime: string }[]>();
  for (const x of filas) { if (!porSensor.has(x.sensor)) porSensor.set(x.sensor, []); porSensor.get(x.sensor)!.push(x); }
  const mejor = [...porSensor.values()].sort((a, b) => b.length - a.length)[0] ?? [];
  // promedios de 10 min (reducen el ruido de olas) y descarte de valores no finitos
  const cubos = new Map<number, { s: number; n: number }>();
  for (const x of mejor) {
    const t = Date.parse(x.stime.replace(' ', 'T') + 'Z'); if (!Number.isFinite(t) || !Number.isFinite(x.slevel)) continue;
    const k = Math.floor(t / 600_000) * 600_000; const c = cubos.get(k) ?? { s: 0, n: 0 }; c.s += x.slevel; c.n++; cubos.set(k, c);
  }
  return [...cubos.entries()].sort((a, b) => a[0] - b[0]).map(([t, c]) => ({ t: t + 300_000, v: c.s / c.n }));
}

export function comparar(modelo: { heightAt(ms: number): number }, obs: Obs[]) {
  if (obs.length < 12) return null;
  const pred = obs.map((o) => modelo.heightAt(o.t));
  const mo = obs.reduce((s, o) => s + o.v, 0) / obs.length, mp = pred.reduce((s, x) => s + x, 0) / pred.length;
  let ss = 0, mx = 0;
  obs.forEach((o, i) => { const e = (pred[i] - mp) - (o.v - mo); ss += e * e; mx = Math.max(mx, Math.abs(e)); });
  return { rmsM: +Math.sqrt(ss / obs.length).toFixed(3), maxM: +mx.toFixed(3), n: obs.length };
}

export async function validarEstacion(est: Estacion, h: HarmonicModel, ahora: number) {
  const code = est.observation!.code;
  const obs30 = await observacionesIoc(code, ahora - 30 * 86_400_000, ahora);
  const obs7 = obs30.filter((o) => o.t >= ahora - 7 * 86_400_000);
  return { id: est.id, name: est.name, observacion: est.observation, ventanas: { '7d': comparar(h, obs7), '30d': comparar(h, obs30) } };
}

export async function validacionDiaria(): Promise<string> {
  const m = await cargar();
  const ahora = Date.now();
  const estaciones: unknown[] = []; const omitidas: { id: string; motivo: string }[] = []; const fallas: string[] = [];
  for (const est of m.est.values()) {
    if (est.status !== 'real') { omitidas.push({ id: est.id, motivo: `status ${est.status}: no se valida contra un mareógrafo real` }); continue; }
    if (est.observation?.provider !== 'ioc') { omitidas.push({ id: est.id, motivo: 'sin observation {provider:"ioc",code} en la estación' }); continue; }
    try { estaciones.push(await validarEstacion(est, modelo(m, est.id), ahora)); } catch (e) { fallas.push(`${est.id}: ${(e as Error).message}`); }
  }
  const dir = join(filesRoot(), 'mareas'); await mkdir(dir, { recursive: true });
  const doc = { schema: 'app-pesca/tide-validation', generatedAt: new Date(ahora).toISOString(), fuente: 'IOC Sea Level Monitoring (ioc-sealevelmonitoring.org)', metodo: 'predicho (armónico, igual que la app) menos observado, ambos sin su nivel medio de la ventana; promedios de 10 min', estaciones, omitidas };
  const tmp = join(dir, '.validacion.json.tmp'); await writeFile(tmp, JSON.stringify(doc, null, 2) + '\n'); await rename(tmp, join(dir, 'validacion.json'));
  if (fallas.length) throw new Error(fallas.join(' | '));
  return `${estaciones.length} validadas, ${omitidas.length} omitidas`;
}
