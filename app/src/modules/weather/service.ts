/** Servicio de clima con caché sin conexión. La interfaz llama a esto, nunca al proveedor directo. */
import { CONFIG } from '../../config/appConfig';
import type { HourlyWeather, WeatherProvider, WeatherQuery, WeatherResult } from './types';

export interface WeatherCache {
  get(key: string): Promise<{ fetchedAt: string; value: unknown } | undefined>;
  put(key: string, value: unknown): Promise<void>;
}

export function cacheKey(providerId: string, q: WeatherQuery, gridDeg = CONFIG.weather.gridRoundingDeg): string {
  const r = (x: number) => (Math.round(x / gridDeg) * gridDeg).toFixed(2);
  const day = (d: Date) => d.toISOString().slice(0, 10);
  return `w:${providerId}:${r(q.lat)}:${r(q.lon)}:${day(q.from)}:${day(q.to)}:${q.marine ? 'm' : 'n'}`;
}

interface Serialized extends Omit<WeatherResult, 'hourly' | 'fetchedAt'> {
  fetchedAt: string;
  hourly: (Omit<HourlyWeather, 'time'> & { time: string })[];
}

const ser = (r: WeatherResult): Serialized => ({ ...r, fetchedAt: r.fetchedAt.toISOString(), hourly: r.hourly.map((h) => ({ ...h, time: h.time.toISOString() })) });
const de = (s: Serialized): WeatherResult => ({ ...s, fetchedAt: new Date(s.fetchedAt), hourly: s.hourly.map((h) => ({ ...h, time: new Date(h.time) })) });

export class WeatherService {
  constructor(
    private readonly provider: WeatherProvider,
    private readonly cache: WeatherCache,
    private readonly ttlMinutes = CONFIG.weather.cacheTtlMinutes,
    private readonly now: () => Date = () => new Date(),
  ) {}

  async get(q: WeatherQuery): Promise<WeatherResult> {
    const key = cacheKey(this.provider.id, q);
    const cached = await this.cache.get(key);
    const age = cached ? (this.now().getTime() - new Date(cached.fetchedAt).getTime()) / 60000 : Infinity;
    if (cached) {
      const v = de(cached.value as Serialized);
      // lo histórico no cambia: siempre sirve la caché
      if (v.kind === 'historico' || age < this.ttlMinutes) return { ...v, fromCache: true };
    }
    try {
      const fresh = await this.provider.getHourly(q);
      await this.cache.put(key, ser(fresh));
      return fresh;
    } catch (e) {
      if (cached) return { ...de(cached.value as Serialized), fromCache: true, stale: true };
      throw e;
    }
  }
}

/** Hora más cercana de la serie (máximo 90 minutos de distancia). */
export function nearestHour(hourly: HourlyWeather[], t: Date): HourlyWeather | undefined {
  let best: HourlyWeather | undefined;
  let bd = Infinity;
  for (const h of hourly) {
    const d = Math.abs(h.time.getTime() - t.getTime());
    if (d < bd) {
      bd = d;
      best = h;
    }
  }
  return bd <= 90 * 60000 ? best : undefined;
}

export type WindTrend = 'sube' | 'baja' | 'estable' | 'sin-datos';

/** Tendencia del viento: compara la media de las próximas N horas con la hora actual. */
export function windTrend(hourly: HourlyWeather[], at: Date, hours: number, thresholdKmh = CONFIG.weather.trendThresholdKmh): WindTrend {
  const now = nearestHour(hourly, at)?.windKmh;
  const window = hourly.filter((h) => h.time > at && h.time.getTime() <= at.getTime() + hours * 3_600_000 && h.windKmh != null);
  if (now == null || window.length === 0) return 'sin-datos';
  const mean = window.reduce((s, h) => s + (h.windKmh as number), 0) / window.length;
  const d = mean - now;
  return d > thresholdKmh ? 'sube' : d < -thresholdKmh ? 'baja' : 'estable';
}

export function compassPoint(deg: number | null | undefined): string {
  if (deg == null) return '–';
  const pts = ['N', 'NNE', 'NE', 'ENE', 'E', 'ESE', 'SE', 'SSE', 'S', 'SSO', 'SO', 'OSO', 'O', 'ONO', 'NO', 'NNO'];
  return pts[Math.round((((deg % 360) + 360) % 360) / 22.5) % 16];
}
