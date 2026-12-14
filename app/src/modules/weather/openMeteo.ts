/**
 * Adaptador Open-Meteo (Forecast, Marine y Archive). Gratis para uso no comercial, sin clave,
 * atribución CC BY 4.0. NO PROBADO contra la API real desde el entorno de desarrollo
 * (el host estaba bloqueado): las pruebas usan respuestas simuladas con el formato documentado.
 */
import type { FetchFn, HourlyWeather, WeatherProvider, WeatherQuery, WeatherResult } from './types';

export const OPEN_METEO_ATTRIBUTION = 'Datos del tiempo: Open-Meteo.com (CC BY 4.0)';

export const ENDPOINTS = {
  forecast: 'https://api.open-meteo.com/v1/forecast',
  archive: 'https://archive-api.open-meteo.com/v1/archive',
  marine: 'https://marine-api.open-meteo.com/v1/marine',
};

const WIND_VARS = 'wind_speed_10m,wind_gusts_10m,wind_direction_10m';
const MARINE_VARS = 'wave_height,wave_period,wave_direction';

function ymd(d: Date): string {
  return d.toISOString().slice(0, 10);
}

interface OMHourly {
  hourly?: Record<string, (number | null)[] | string[]>;
  error?: boolean;
  reason?: string;
}

/** Open-Meteo con timezone=GMT devuelve "2026-12-14T05:00" sin zona: es UTC. */
function parseTimes(arr: string[]): Date[] {
  return arr.map((s) => new Date(s.length === 16 ? `${s}:00Z` : s.endsWith('Z') ? s : `${s}Z`));
}

export function buildUrl(base: string, q: WeatherQuery, hourly: string): string {
  const p = new URLSearchParams({
    latitude: q.lat.toFixed(4),
    longitude: q.lon.toFixed(4),
    hourly,
    timezone: 'GMT',
    start_date: ymd(q.from),
    end_date: ymd(q.to),
  });
  if (hourly.includes('wind_')) p.set('wind_speed_unit', 'kmh');
  return `${base}?${p.toString()}`;
}

export class OpenMeteoProvider implements WeatherProvider {
  readonly id = 'open-meteo';
  readonly attribution = OPEN_METEO_ATTRIBUTION;

  constructor(
    private readonly fetchFn: FetchFn = (u) => fetch(u),
    /** días hacia atrás desde los que se usa la API histórica */
    private readonly historicalAfterDays = 5,
    private readonly now: () => Date = () => new Date(),
  ) {}

  private async getJson(url: string): Promise<OMHourly> {
    const r = await this.fetchFn(url);
    const j = (await r.json()) as OMHourly;
    if (!r.ok || j.error) throw new Error(`Open-Meteo ${r.status}: ${j.reason ?? 'error'}`);
    return j;
  }

  async getHourly(q: WeatherQuery): Promise<WeatherResult> {
    const historical = q.to.getTime() < this.now().getTime() - this.historicalAfterDays * 86_400_000;
    const windBase = historical ? ENDPOINTS.archive : ENDPOINTS.forecast;
    const wind = await this.getJson(buildUrl(windBase, q, WIND_VARS));
    const times = parseTimes((wind.hourly?.time ?? []) as string[]);
    const ws = (wind.hourly?.wind_speed_10m ?? []) as (number | null)[];
    const wg = (wind.hourly?.wind_gusts_10m ?? []) as (number | null)[];
    const wd = (wind.hourly?.wind_direction_10m ?? []) as (number | null)[];
    const hourly: HourlyWeather[] = times.map((time, i) => ({ time, windKmh: ws[i] ?? null, gustKmh: wg[i] ?? null, windDirDeg: wd[i] ?? null }));

    let marineUnavailable = false;
    if (q.marine) {
      try {
        const m = await this.getJson(buildUrl(ENDPOINTS.marine, q, MARINE_VARS));
        const mt = parseTimes((m.hourly?.time ?? []) as string[]).map((d) => d.getTime());
        const idx = new Map(mt.map((t, i) => [t, i]));
        const wh = (m.hourly?.wave_height ?? []) as (number | null)[];
        const wp = (m.hourly?.wave_period ?? []) as (number | null)[];
        const wdir = (m.hourly?.wave_direction ?? []) as (number | null)[];
        for (const h of hourly) {
          const i = idx.get(h.time.getTime());
          h.waveM = i === undefined ? null : (wh[i] ?? null);
          h.wavePeriodS = i === undefined ? null : (wp[i] ?? null);
          h.waveDirDeg = i === undefined ? null : (wdir[i] ?? null);
        }
      } catch {
        marineUnavailable = true;
      }
    }
    const inRange = hourly.filter((h) => h.time.getTime() >= q.from.getTime() - 3_600_000 && h.time.getTime() <= q.to.getTime() + 3_600_000);
    return {
      providerId: this.id,
      attribution: this.attribution,
      kind: historical ? 'historico' : 'pronostico',
      fetchedAt: this.now(),
      hourly: inRange,
      marineUnavailable: q.marine ? marineUnavailable : undefined,
    };
  }
}
