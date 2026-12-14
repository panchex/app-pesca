import { describe, expect, it } from 'vitest';
import { buildUrl, ENDPOINTS, OpenMeteoProvider } from './openMeteo';
import { cacheKey, compassPoint, nearestHour, WeatherService, windTrend, type WeatherCache } from './service';
import type { FetchFn, HourlyWeather } from './types';

/** Respuestas simuladas con el formato documentado de Open-Meteo (no son datos reales). */
function fakeFetch(calls: string[], opts: { marineFails?: boolean; down?: boolean } = {}): FetchFn {
  return async (url) => {
    calls.push(url);
    if (opts.down) throw new Error('sin red');
    if (url.startsWith(ENDPOINTS.marine)) {
      if (opts.marineFails) return { ok: false, status: 400, json: async () => ({ error: true, reason: 'fuera de rango' }) };
      return { ok: true, status: 200, json: async () => ({ hourly: { time: ['2026-12-14T12:00', '2026-12-14T13:00'], wave_height: [1.2, 1.4], wave_period: [9, 9.5], wave_direction: [250, 255] } }) };
    }
    return {
      ok: true,
      status: 200,
      json: async () => ({ hourly: { time: ['2026-12-14T12:00', '2026-12-14T13:00', '2026-12-14T14:00'], wind_speed_10m: [10, 18, 25], wind_gusts_10m: [15, 25, 35], wind_direction_10m: [200, 210, null] } }),
    };
  };
}

const q = { lat: -41.47, lon: -72.94, from: new Date('2026-12-14T12:00:00Z'), to: new Date('2026-12-14T14:00:00Z'), marine: true };
const NOW = new Date('2026-12-14T11:00:00Z');

function memCache(): WeatherCache & { m: Map<string, { key: string; fetchedAt: string; value: unknown }> } {
  const m = new Map();
  return { m, get: async (k) => m.get(k), put: async (k, v) => void m.set(k, { key: k, value: v, fetchedAt: NOW.toISOString() }) };
}

describe('Open-Meteo (adaptador)', () => {
  it('arma la URL en UTC con viento en km/h', () => {
    const u = new URL(buildUrl(ENDPOINTS.forecast, q, 'wind_speed_10m'));
    expect(u.searchParams.get('timezone')).toBe('GMT');
    expect(u.searchParams.get('wind_speed_unit')).toBe('kmh');
    expect(u.searchParams.get('start_date')).toBe('2026-12-14');
  });
  it('une viento y oleaje por hora (horas UTC)', async () => {
    const calls: string[] = [];
    const r = await new OpenMeteoProvider(fakeFetch(calls), 5, () => NOW).getHourly(q);
    expect(r.kind).toBe('pronostico');
    expect(r.hourly[0].time.toISOString()).toBe('2026-12-14T12:00:00.000Z');
    expect(r.hourly[1].waveM).toBe(1.4);
    expect(r.hourly[2].waveM).toBeNull();
    expect(r.hourly[2].windDirDeg).toBeNull();
    expect(calls).toHaveLength(2);
  });
  it('fechas pasadas usan la API histórica', async () => {
    const calls: string[] = [];
    const r = await new OpenMeteoProvider(fakeFetch(calls), 5, () => new Date('2027-01-30T00:00:00Z')).getHourly({ ...q, marine: false });
    expect(r.kind).toBe('historico');
    expect(calls[0].startsWith(ENDPOINTS.archive)).toBe(true);
  });
  it('si falla el oleaje, sigue con viento y lo marca', async () => {
    const r = await new OpenMeteoProvider(fakeFetch([], { marineFails: true }), 5, () => NOW).getHourly(q);
    expect(r.marineUnavailable).toBe(true);
    expect(r.hourly[0].windKmh).toBe(10);
  });
});

describe('servicio con caché', () => {
  it('sirve de caché dentro del TTL y redondea la grilla', async () => {
    const calls: string[] = [];
    const cache = memCache();
    const svc = new WeatherService(new OpenMeteoProvider(fakeFetch(calls), 5, () => NOW), cache, 60, () => NOW);
    await svc.get(q);
    const second = await svc.get({ ...q, lat: q.lat + 0.001 });
    expect(second.fromCache).toBe(true);
    expect(calls).toHaveLength(2); // solo la primera consulta (viento + oleaje)
    expect(cacheKey('x', q)).toBe(cacheKey('x', { ...q, lat: q.lat + 0.001 }));
  });
  it('sin red devuelve la caché vieja marcada', async () => {
    const cache = memCache();
    await new WeatherService(new OpenMeteoProvider(fakeFetch([]), 5, () => NOW), cache, 60, () => NOW).get(q);
    const later = () => new Date(NOW.getTime() + 5 * 3_600_000);
    const r = await new WeatherService(new OpenMeteoProvider(fakeFetch([], { down: true }), 5, later), cache, 60, later).get(q);
    expect(r.stale).toBe(true);
  });
  it('sin red y sin caché, falla', async () => {
    const svc = new WeatherService(new OpenMeteoProvider(fakeFetch([], { down: true }), 5, () => NOW), memCache(), 60, () => NOW);
    await expect(svc.get(q)).rejects.toThrow();
  });
});

describe('utilidades', () => {
  const H = (h: number, w: number | null): HourlyWeather => ({ time: new Date(Date.UTC(2026, 11, 14, h)), windKmh: w, gustKmh: null, windDirDeg: null });
  it('hora más cercana dentro de 90 min', () => {
    const s = [H(10, 5), H(11, 6)];
    expect(nearestHour(s, new Date(Date.UTC(2026, 11, 14, 11, 20)))?.windKmh).toBe(6);
    expect(nearestHour(s, new Date(Date.UTC(2026, 11, 14, 14)))).toBeUndefined();
  });
  it('tendencia del viento', () => {
    const s = [H(10, 10), H(11, 20), H(12, 22)];
    expect(windTrend(s, new Date(Date.UTC(2026, 11, 14, 10)), 2, 5)).toBe('sube');
    expect(windTrend([H(10, 20), H(11, 19)], new Date(Date.UTC(2026, 11, 14, 10)), 2, 5)).toBe('estable');
    expect(windTrend([H(10, null)], new Date(Date.UTC(2026, 11, 14, 10)), 2, 5)).toBe('sin-datos');
  });
  it('rosa de los vientos', () => {
    expect(compassPoint(0)).toBe('N');
    expect(compassPoint(225)).toBe('SO');
    expect(compassPoint(-90)).toBe('O');
    expect(compassPoint(null)).toBe('–');
  });
});
