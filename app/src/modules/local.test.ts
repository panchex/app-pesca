import { beforeEach, describe, expect, it } from 'vitest';
import { freshDb } from '../test/db';
import { astroAt, phaseName } from './astro';
import { addExpense, deleteTrip, makeCompanion, reminderTime, saveTrip, suggestShift, totalExpenses } from './trips';
import { MemoryNotifier, noticeId, setNotifier } from './notifications';
import { evaluateAlert, hourInWindow, similarPastCatches, tidePhasesAt } from './alerts';
import { buildEnvironment } from './environment';
import { spotTide, tideView, isTideView, STATIONS } from './tides';
import { cardLines } from './share';
import { googleMapsUrl, wazeUrl } from './navigation';
import { packStyle, packUrl, mapsBaseUrl, PACKS_FILE } from './maps';
import { zonedParts } from './time';
import type { HourlyWeather } from './weather/types';
import type { Catch, Trip } from '../db/types';

const PM = { lat: -41.48, lon: -72.95 }; // cerca de la estación sintética

describe('luna y sol (RF-6, cálculo local)', () => {
  it('luna llena del 25-ene-2024 y nueva del 11-ene-2024', () => {
    const full = astroAt(PM.lat, PM.lon, new Date('2024-01-25T17:54:00Z'));
    expect(full.moon.phaseName).toBe('llena');
    expect(full.moon.illuminationPct).toBeGreaterThan(99);
    const nw = astroAt(PM.lat, PM.lon, new Date('2024-01-11T11:57:00Z'));
    expect(nw.moon.phaseName).toBe('nueva');
    expect(nw.moon.illuminationPct).toBeLessThan(1);
  });
  it('amanecer de verano en Puerto Montt entre 5 y 7 hora local', () => {
    const a = astroAt(PM.lat, PM.lon, new Date('2026-12-21T15:00:00Z'));
    const h = zonedParts(a.sun.sunrise!, 'America/Santiago').h;
    expect(h).toBeGreaterThanOrEqual(5);
    expect(h).toBeLessThanOrEqual(7);
  });
  it('nombres de fase', () => {
    expect(phaseName(0.25)).toBe('cuarto-creciente');
    expect(phaseName(0.99)).toBe('nueva');
  });
});

describe('marea en la app', () => {
  it('estación sintética cargada y marcada', () => {
    expect(STATIONS.length).toBeGreaterThan(0);
    expect(STATIONS[0].status).toBe('sintetico');
  });
  it('lago y río no tienen marea', () => {
    expect(spotTide({ ...PM, waterType: 'lago' }).kind).toBe('sin-marea');
  });
  it('vista de marea: 4 extremos, serie y aviso de dato no real', () => {
    const v = tideView({ ...PM, waterType: 'mar' }, new Date('2026-12-14T12:00:00Z'));
    expect(isTideView(v)).toBe(true);
    if (!isTideView(v)) return;
    expect(v.nextExtremes).toHaveLength(4);
    expect(v.isRealData).toBe(false);
    expect(v.precision).toBe('alta');
  });
});

describe('viajes (RF-8)', () => {
  beforeEach(() => {
    freshDb();
  });
  it('aviso entre 24 y 36 h antes y fuera de horas de silencio', () => {
    const dep = new Date('2026-12-20T09:00:00Z'); // 06:00 hora de Chile
    const at = reminderTime(dep, new Date('2026-12-14T12:00:00Z'))!;
    const hoursBefore = (dep.getTime() - at.getTime()) / 3_600_000;
    expect(hoursBefore).toBeGreaterThanOrEqual(24);
    expect(hoursBefore).toBeLessThanOrEqual(36);
    const h = zonedParts(at, 'America/Santiago').h;
    expect(h >= 8 && h < 22).toBe(true);
  });
  it('viaje pronto avisa ya; viaje pasado no avisa', () => {
    const now = new Date('2026-12-14T12:00:00Z');
    expect(reminderTime(new Date('2026-12-14T20:00:00Z'), now)?.getTime()).toBe(now.getTime() + 60_000);
    expect(reminderTime(new Date('2026-12-14T10:00:00Z'), now)).toBeNull();
  });
  it('turno, acompañantes y gastos', () => {
    expect(suggestShift(new Date('2026-12-20T09:00:00Z'))).toBe('dia'); // 06:00 local
    const a = makeCompanion(' Tío ', 'adulto');
    const b = makeCompanion('Tío', 'adulto');
    expect(a.id).not.toBe(b.id); // mismo apodo, distinta persona
    expect(() => makeCompanion(' ', 'menor')).toThrow();
    let trip: Trip = { id: 't', spotId: 's', departure: '', companions: [], expenses: [], notificationIds: [], createdAt: '' };
    trip = addExpense(trip, 12000.4, 'bencina');
    trip = addExpense(trip, 3500, 'carnada');
    expect(totalExpenses(trip)).toBe(15500);
    expect(() => addExpense(trip, -1, 'x')).toThrow();
  });
  it('guardar programa la notificación y borrar la cancela', async () => {
    const n = new MemoryNotifier();
    setNotifier(n);
    const dep = new Date(Date.now() + 3 * 86_400_000);
    const t = await saveTrip({ spotId: 's1', departure: dep }, 'Puntilla');
    expect(n.scheduled.size).toBe(1);
    const notice = [...n.scheduled.values()][0];
    expect(notice.title).toContain('Puntilla');
    expect(notice.body).not.toMatch(/-?\d+\.\d{3,}/); // sin coordenadas en el texto
    await deleteTrip(t.id);
    expect(n.scheduled.size).toBe(0);
  });
  it('id de notificación estable y positivo', () => {
    expect(noticeId('trip:1')).toBe(noticeId('trip:1'));
    expect(noticeId('trip:1')).toBeGreaterThan(0);
  });
});

describe('alertas (RF-3)', () => {
  const hours: HourlyWeather[] = Array.from({ length: 24 }, (_, i) => ({ time: new Date(Date.UTC(2026, 11, 14, i)), windKmh: i < 12 ? 8 : 30, gustKmh: null, windDirDeg: 180 }));
  it('ventana horaria que cruza medianoche', () => {
    expect(hourInWindow(23, 22, 6)).toBe(true);
    expect(hourInWindow(12, 22, 6)).toBe(false);
  });
  it('viento máximo y horario local agrupados en ventanas', () => {
    // horario local 5 a 9 = 08Z a 12Z; viento bajo hasta las 11Z
    const w = evaluateAlert({ maxWindKmh: 15, tidePhases: [], hourFrom: 5, hourTo: 9 }, hours, null);
    expect(w).toHaveLength(1);
    expect(w[0].start.toISOString()).toBe('2026-12-14T08:00:00.000Z');
    expect(w[0].end.toISOString()).toBe('2026-12-14T12:00:00.000Z');
  });
  it('filtro de marea exige curva', () => {
    expect(evaluateAlert({ tidePhases: ['subiendo'], hourFrom: 0, hourTo: 24 }, hours, null)).toHaveLength(0);
    const r = spotTide({ ...PM, waterType: 'mar' });
    if (r.kind !== 'ok') throw new Error('sin curva');
    const at = new Date('2026-12-14T12:00:00Z');
    const ph = tidePhasesAt(r.curve, at);
    expect(ph.some((p) => p === 'subiendo' || p === 'bajando')).toBe(true);
    const w = evaluateAlert({ tidePhases: ['subiendo'], hourFrom: 0, hourTo: 24 }, hours, r.curve);
    expect(w.length).toBeGreaterThan(0);
  });
  it('capturas de hace un mes con condiciones parecidas', () => {
    const now = new Date('2026-12-14T12:00:00Z');
    const base = { id: 'a', timeSource: 'manual', createdAt: '' } as const;
    const env = { tide: { heightM: 1, trend: 'subiendo', rateCmPerHour: 30, cycleRangeM: 4, precision: 'alta', stamp: { source: 'x', at: '' } }, wind: { speedKmh: 10, gustKmh: 12, directionDeg: 0, stamp: { source: 'x', at: '' } }, moon: { phaseName: 'llena', illuminationPct: 99, stamp: { source: 'x', at: '' } } } as Catch['environment'];
    const cs = [
      { ...base, time: '2026-11-14T12:00:00Z', environment: env, moonPhase: 0.5 },
      { ...base, id: 'b', time: '2026-10-01T12:00:00Z', environment: env, moonPhase: 0.5 },
      { ...base, id: 'c', time: '2026-11-14T12:00:00Z', environment: env, moonPhase: 0.0 },
    ];
    const r = similarPastCatches({ moonPhase: 0.52, tideTrend: 'subiendo', windKmh: 15 }, cs, now);
    expect(r.map((c) => c.id)).toEqual(['a']);
  });
});

describe('entorno automático (RF-4.1)', () => {
  it('sin clima queda pendiente; marea y luna locales', async () => {
    const e = await buildEnvironment({ ...PM, time: new Date('2026-12-14T12:00:00Z'), waterType: 'mar' }, null);
    expect(e.pending).toEqual(['weather']);
    expect(e.tide?.stamp.status).toBe('sintetico');
    expect(e.moon.phaseName).toBeTruthy();
  });
  it('en lago no hay marea', async () => {
    const e = await buildEnvironment({ ...PM, time: new Date(), waterType: 'lago' }, null);
    expect(e.tide).toBeUndefined();
  });
});

describe('compartir, navegación y mapas', () => {
  it('la tarjeta no lleva ubicación', () => {
    const lines = cardLines({ id: 'x', time: '2026-12-14T12:00:00Z', timeSource: 'manual', createdAt: '', speciesId: 'otro', speciesOtherText: 'Pejerrey', lengthCm: 30, lat: -41.123456, lon: -72.654321, spotId: 's' });
    const txt = JSON.stringify(lines);
    expect(txt).toContain('Pejerrey');
    expect(txt).not.toContain('41.12');
    expect(txt).not.toContain('72.65');
  });
  it('enlaces de navegación', () => {
    expect(wazeUrl(-41.5, -72.9)).toBe('https://waze.com/ul?ll=-41.500000,-72.900000&navigate=yes');
    expect(googleMapsUrl(-41.5, -72.9)).toContain('destination=-41.500000,-72.900000');
  });
  it('mapas: sin servidor configurado no hay URL; estilo usa pmtiles', () => {
    expect(mapsBaseUrl({})).toBeNull();
    expect(mapsBaseUrl({ VITE_MAPS_BASE_URL: 'https://mapas.ejemplo.cl/' })).toBe('https://mapas.ejemplo.cl');
    expect(packUrl(PACKS_FILE.packs[0], null)).toBeNull();
    const s = packStyle('https://x/llanquihue.pmtiles', true) as { sources: { osm: { url: string } } };
    expect(s.sources.osm.url).toBe('pmtiles://https://x/llanquihue.pmtiles');
  });
});
