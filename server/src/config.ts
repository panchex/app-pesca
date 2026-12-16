// Configuración efectiva del servidor: primero el tipo "config" vigente en /datos; si no hay,
// config/app-config.json del repo desplegado (REPO_CONFIG). Nada se escribe a mano en el código.
import { readFile } from 'node:fs/promises';
import { leerVigente } from './datos.js';

type Cfg = Record<string, any>;
let cache: { at: number; cfg: Cfg } | null = null;

export async function config(): Promise<Cfg> {
  if (cache && Date.now() - cache.at < 60_000) return cache.cfg;
  let cfg: Cfg | null = null;
  try { cfg = await leerVigente<Cfg>('config'); } catch { /* sigue con el del repo */ }
  if (!cfg) {
    const ruta = process.env.REPO_CONFIG || '/srv/app-pesca/deploy/config/app-config.json';
    cfg = JSON.parse(await readFile(ruta, 'utf8')) as Cfg;
  }
  cache = { at: Date.now(), cfg };
  return cfg;
}

export async function weatherCfg() {
  const w = (await config()).weather ?? {};
  const num = (v: unknown, name: string) => {
    if (typeof v !== 'number' || !(v > 0)) throw new Error(`config.weather.${name} falta o no es válido`);
    return v;
  };
  return {
    ttlMs: num(w.cacheTtlMinutes, 'cacheTtlMinutes') * 60_000,
    grid: num(w.gridRoundingDeg, 'gridRoundingDeg'),
    historicalAfterDays: num(w.historicalAfterDays, 'historicalAfterDays'),
  };
}
