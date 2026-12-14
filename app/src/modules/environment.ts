/**
 * Entorno automático de una captura (RF-4.1, RF-4.2): marea y luna con el motor local,
 * viento y oleaje con el servicio de clima (histórico si la fecha es pasada).
 */
import { displayHeight, tideState } from '@app-pesca/tide-engine';
import type { Environment, WaterType } from '../db/types';
import { astroAt } from './astro';
import { spotTide } from './tides';
import type { Spot } from '../db/types';
import { nearestHour, type WeatherService } from './weather/service';

export interface EnvInput {
  lat: number;
  lon: number;
  time: Date;
  waterType: WaterType;
  tideManualOffset?: Spot['tideManualOffset'];
}

export async function buildEnvironment(input: EnvInput, weather: WeatherService | null): Promise<Environment> {
  const astro = astroAt(input.lat, input.lon, input.time);
  const env: Environment = {
    moon: { phaseName: astro.moon.phaseName, illuminationPct: astro.moon.illuminationPct, stamp: { source: 'suncalc (cálculo local)', at: input.time.toISOString() } },
    sun: { sunrise: astro.sun.sunrise?.toISOString(), sunset: astro.sun.sunset?.toISOString() },
  };

  const tr = spotTide({ lat: input.lat, lon: input.lon, waterType: input.waterType, tideManualOffset: input.tideManualOffset });
  if (tr.kind === 'ok') {
    const s = tideState(tr.curve, input.time);
    env.tide = {
      heightM: Math.round(displayHeight(s.heightM, tr.station) * 100) / 100,
      trend: s.trend,
      rateCmPerHour: Math.round(s.rateCmPerHour),
      cycleRangeM: Math.round(s.cycleRangeM * 100) / 100,
      precision: tr.precision.level,
      stamp: { source: tr.station.name, at: input.time.toISOString(), status: tr.station.status },
    };
  }

  if (weather) {
    try {
      const from = new Date(input.time.getTime() - 2 * 3_600_000);
      const to = new Date(input.time.getTime() + 2 * 3_600_000);
      const w = await weather.get({ lat: input.lat, lon: input.lon, from, to, marine: input.waterType === 'mar' });
      const h = nearestHour(w.hourly, input.time);
      if (h && h.windKmh != null) {
        env.wind = { speedKmh: h.windKmh, gustKmh: h.gustKmh ?? h.windKmh, directionDeg: h.windDirDeg ?? 0, stamp: { source: w.attribution, at: h.time.toISOString(), status: w.kind } };
      }
      if (h && h.waveM != null) {
        env.wave = { heightM: h.waveM, periodS: h.wavePeriodS ?? undefined, directionDeg: h.waveDirDeg ?? undefined, stamp: { source: w.attribution, at: h.time.toISOString(), status: w.kind } };
      }
      if (!env.wind) env.pending = ['weather'];
    } catch {
      env.pending = ['weather'];
    }
  } else {
    env.pending = ['weather'];
  }
  return env;
}
