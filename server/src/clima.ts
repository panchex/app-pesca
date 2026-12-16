// GET /api/clima: proxy de Open-Meteo con la misma respuesta que consume core/.../OpenMeteo.kt.
//   fuente=viento (defecto): forecast o archive según la antigüedad (como la app), variables de viento.
//   fuente=marino: marine-api, variables de oleaje.
// Caché en Postgres por celda redondeada; si la fuente falla, entrega lo último con su hora.
import type { FastifyInstance } from 'fastify';
import { pool } from './db.js';
import { weatherCfg } from './config.js';

// OPEN_METEO_FORECAST permite apuntar a otra URL (pruebas de caída de la fuente).
const FORECAST = process.env.OPEN_METEO_FORECAST || 'https://api.open-meteo.com/v1/forecast';
const ARCHIVE = 'https://archive-api.open-meteo.com/v1/archive';
const MARINE = 'https://marine-api.open-meteo.com/v1/marine';
const WIND_VARS = 'wind_speed_10m,wind_gusts_10m,wind_direction_10m';
const MARINE_VARS = 'wave_height,wave_period,wave_direction';
const MAX_DIAS = 31;
const FECHA = /^\d{4}-\d{2}-\d{2}$/;

const enVuelo = new Map<string, Promise<any>>();

function ymd(d: Date) { return d.toISOString().slice(0, 10); }
function addDias(d: Date, n: number) { return new Date(d.getTime() + n * 86_400_000); }

async function pedir(url: string): Promise<any> {
  const r = await fetch(url, { signal: AbortSignal.timeout(10_000), headers: { 'user-agent': 'app-pesca-server' } });
  const txt = await r.text();
  let j: any;
  try { j = JSON.parse(txt); } catch { throw new Error(`Open-Meteo ${r.status}: respuesta no JSON`); }
  if (!r.ok || j?.error) throw new Error(`Open-Meteo ${r.status}: ${j?.reason ?? 'error'}`);
  return j;
}

export function registrarClima(api: FastifyInstance) {
  api.get<{ Querystring: { lat?: string; lon?: string; desde?: string; hasta?: string; fuente?: string } }>(
    '/clima',
    { config: { rateLimit: { max: 120, timeWindow: '1 minute' } } },
    async (req, reply) => {
      const { lat: sLat, lon: sLon, desde, hasta, fuente = 'viento' } = req.query;
      const lat = Number(sLat), lon = Number(sLon);
      if (!sLat || !sLon || !Number.isFinite(lat) || !Number.isFinite(lon)) return reply.code(400).send({ error: 'parametros_invalidos', detalle: 'lat y lon son obligatorios' });
      // Chile continental, Antártica chilena e islas (Rapa Nui, Juan Fernández)
      if (lat < -80 || lat > -15 || lon < -112 || lon > -60) return reply.code(400).send({ error: 'fuera_de_rango', detalle: 'solo Chile' });
      if (fuente !== 'viento' && fuente !== 'marino') return reply.code(400).send({ error: 'parametros_invalidos', detalle: 'fuente debe ser viento o marino' });
      const hoy = new Date();
      const d1 = desde ?? ymd(hoy);
      const d2 = hasta ?? ymd(addDias(hoy, 6));
      if (!FECHA.test(d1) || !FECHA.test(d2) || d2 < d1) return reply.code(400).send({ error: 'parametros_invalidos', detalle: 'desde/hasta deben ser YYYY-MM-DD y desde<=hasta' });
      if ((Date.parse(d2) - Date.parse(d1)) / 86_400_000 > MAX_DIAS) return reply.code(400).send({ error: 'rango_muy_largo', detalle: `maximo ${MAX_DIAS} dias` });

      let cfg;
      try { cfg = await weatherCfg(); } catch (e) { req.log.error(e); return reply.code(500).send({ error: 'config_invalida' }); }
      const redondea = (x: number) => (Math.round(x / cfg.grid) * cfg.grid).toFixed(4);
      const rLat = redondea(lat), rLon = redondea(lon);
      const historico = fuente === 'viento' && Date.parse(d2) < Date.now() - cfg.historicalAfterDays * 86_400_000;
      const base = fuente === 'marino' ? MARINE : historico ? ARCHIVE : FORECAST;
      const clave = `${fuente}|${historico ? 'h' : 'p'}|${rLat}|${rLon}|${d1}|${d2}`;

      const fila = (await pool.query('select cuerpo, obtenido_en from clima_cache where clave=$1', [clave])).rows[0];
      const edad = fila ? Date.now() - new Date(fila.obtenido_en).getTime() : Infinity;
      const conCache = (cuerpo: any, at: Date, stale: boolean) => {
        reply.header('X-Cache', stale ? 'STALE' : 'HIT');
        return { ...cuerpo, _cache: { fetchedAt: at.toISOString(), stale } };
      };
      if (fila && edad < cfg.ttlMs) return conCache(fila.cuerpo, new Date(fila.obtenido_en), false);

      const q = new URLSearchParams({ latitude: rLat, longitude: rLon, hourly: fuente === 'marino' ? MARINE_VARS : WIND_VARS, timezone: 'GMT', start_date: d1, end_date: d2 });
      if (fuente === 'viento') q.set('wind_speed_unit', 'kmh');
      let p = enVuelo.get(clave);
      if (!p) {
        p = pedir(`${base}?${q}`).finally(() => enVuelo.delete(clave));
        enVuelo.set(clave, p);
      }
      try {
        const cuerpo = await p;
        await pool.query(
          'insert into clima_cache (clave, cuerpo, obtenido_en) values ($1,$2,now()) on conflict (clave) do update set cuerpo=excluded.cuerpo, obtenido_en=excluded.obtenido_en',
          [clave, cuerpo],
        );
        if (Math.random() < 0.01) await pool.query("delete from clima_cache where obtenido_en < now() - interval '7 days'");
        reply.header('X-Cache', 'MISS');
        return { ...cuerpo, _cache: { fetchedAt: new Date().toISOString(), stale: false } };
      } catch (e) {
        req.log.warn({ err: (e as Error).message }, 'Open-Meteo falló');
        if (fila) return conCache(fila.cuerpo, new Date(fila.obtenido_en), true);
        return reply.code(502).send({ error: 'fuente_no_disponible', detalle: (e as Error).message });
      }
    },
  );
}
