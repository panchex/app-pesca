// GET /api/mareas: extremos y alturas con las mismas constantes y fórmulas que la app (src/tides.ts).
// Estaciones: tipo "mareas-estaciones" vigente; si aún no hay ninguna aprobada, las del repo desplegado
// (data/tides/stations/*.json), siempre con su status (una sintética se marca como NO REAL).
import { readFile, readdir } from 'node:fs/promises';
import { join } from 'node:path';
import type { FastifyInstance } from 'fastify';
import { leerVigente } from './datos.js';
import { HarmonicModel, alturaMostrada, conDesfase, extremos, type Estacion } from './tides.js';

const MAX_DIAS = 8;
const REPO_DATA = () => process.env.REPO_DATA || '/srv/app-pesca/deploy/data';

interface Punto { id: string; name: string; lat: number; lon: number; referenceStationId: string; offset: { timeMinutes?: number; heightFactor?: number; heightOffsetM?: number }; status?: string }

let memo: { at: number; est: Map<string, Estacion>; puntos: Map<string, Punto>; origen: string; modelos: Map<string, HarmonicModel> } | null = null;

export async function cargar() {
  if (memo && Date.now() - memo.at < 60_000) return memo;
  let lista: Estacion[] = [];
  let origen = 'vigente';
  const b = await leerVigente<{ stations: Estacion[] }>('mareas-estaciones').catch(() => null);
  if (b?.stations?.length) lista = b.stations;
  else {
    origen = 'repo';
    const dir = join(REPO_DATA(), 'tides', 'stations');
    for (const f of (await readdir(dir).catch(() => [])).filter((x) => x.endsWith('.json'))) lista.push(JSON.parse(await readFile(join(dir, f), 'utf8')));
  }
  let puntos: Punto[] = (await leerVigente<{ items: Punto[] }>('mareas-puntos').catch(() => null))?.items ?? [];
  if (!puntos.length) puntos = JSON.parse(await readFile(join(REPO_DATA(), 'tides', 'secondary', 'puntos.json'), 'utf8').catch(() => '{"items":[]}')).items ?? [];
  memo = { at: Date.now(), est: new Map(lista.map((e) => [e.id, e])), puntos: new Map(puntos.map((p) => [p.id, p])), origen, modelos: new Map() };
  return memo;
}
export function modelo(m: NonNullable<typeof memo>, id: string): HarmonicModel {
  let h = m.modelos.get(id);
  if (!h) { h = new HarmonicModel(m.est.get(id)!); m.modelos.set(id, h); }
  return h;
}

function fecha(s: string | undefined, def: number): number {
  if (!s) return def;
  const t = /^\d{4}-\d{2}-\d{2}$/.test(s) ? Date.parse(s + 'T00:00:00Z') : Date.parse(s);
  return t;
}

export function registrarMareas(api: FastifyInstance) {
  api.get('/mareas/estaciones', async () => {
    const m = await cargar();
    return { origen: m.origen, estaciones: [...m.est.values()].map((e) => ({ id: e.id, name: e.name, lat: e.lat, lon: e.lon, status: e.status, label: e.label ?? null })), puntos: [...m.puntos.values()].map((p) => ({ id: p.id, name: p.name, lat: p.lat, lon: p.lon, referenceStationId: p.referenceStationId, status: p.status ?? null })) };
  });

  api.get<{ Querystring: { estacion?: string; punto?: string; desde?: string; hasta?: string; paso?: string; alturas?: string } }>('/mareas', { config: { rateLimit: { max: 120, timeWindow: '1 minute' } } }, async (req, reply) => {
    const m = await cargar();
    const { estacion, punto } = req.query;
    let desfase: Punto['offset'] | undefined; let idEst = estacion;
    if (punto) {
      const p = m.puntos.get(punto);
      if (!p) return reply.code(404).send({ error: 'punto_desconocido', detalle: punto });
      idEst = p.referenceStationId; desfase = p.offset;
    }
    if (!idEst) return reply.code(400).send({ error: 'parametros_invalidos', detalle: 'estacion (o punto) es obligatorio' });
    const est = m.est.get(idEst);
    if (!est) return reply.code(404).send({ error: 'estacion_desconocida', detalle: idEst });

    const ahora = Date.now();
    const desde = fecha(req.query.desde, ahora), hasta = fecha(req.query.hasta, desde + 48 * 3_600_000);
    if (!Number.isFinite(desde) || !Number.isFinite(hasta) || hasta <= desde) return reply.code(400).send({ error: 'parametros_invalidos', detalle: 'desde/hasta: fecha ISO y desde<hasta' });
    if ((hasta - desde) / 86_400_000 > MAX_DIAS) return reply.code(400).send({ error: 'rango_muy_largo', detalle: `maximo ${MAX_DIAS} dias` });
    const paso = req.query.paso === undefined ? 15 : Number(req.query.paso);
    if (!Number.isInteger(paso) || paso < 5 || paso > 60) return reply.code(400).send({ error: 'parametros_invalidos', detalle: 'paso: entero entre 5 y 60 minutos' });

    const curva = conDesfase(modelo(m, idEst), desfase ?? {});
    const disp = (h: number) => Math.round((alturaMostrada(est, h) - (curva.meanM - est.datum.meanM)) * 1000) / 1000;
    const iso = (ms: number) => new Date(ms).toISOString();
    const ext = extremos(curva, desde, hasta).map((e) => ({ t: iso(e.timeMs), alturaM: disp(e.heightM), tipo: e.type === 'HIGH' ? 'pleamar' : 'bajamar' }));
    const alturas: { t: string; alturaM: number }[] = [];
    if (req.query.alturas !== '0') for (let t = desde; t <= hasta; t += paso * 60_000) alturas.push({ t: iso(t), alturaM: disp(curva.heightAt(t)) });
    reply.header('Cache-Control', 'public, max-age=300');
    return {
      estacion: { id: est.id, name: est.name, lat: est.lat, lon: est.lon, status: est.status, label: est.label ?? null },
      punto: punto ?? null,
      desde: iso(desde), hasta: iso(hasta), pasoMinutos: paso,
      cero: est.datum.chartDatumOffsetM == null ? 'nivel_medio_sin_calibrar' : est.datum.chartDatumSource === 'lat-calculada' ? 'LAT_calculada_aprox_NRS' : 'NRS_calibrado',
      fuente: 'armonico',
      oficial: null,
      avisoOficial: 'Sin tabla oficial del SHOA integrada: el servidor no copia ni redistribuye esas tablas.',
      extremos: ext,
      alturas,
    };
  });
}
