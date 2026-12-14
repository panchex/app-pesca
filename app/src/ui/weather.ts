import { CONFIG } from '../config/appConfig';
import { OpenMeteoProvider } from '../modules/weather/openMeteo';
import { WeatherService } from '../modules/weather/service';
import { dexieWeatherCache } from '../modules/weather/dexieCache';

let svc: WeatherService | null = null;
/** Servicio de clima de la app (Open-Meteo + caché local). */
export function weatherService(): WeatherService {
  if (!svc) svc = new WeatherService(new OpenMeteoProvider(undefined, CONFIG.weather.historicalAfterDays), dexieWeatherCache);
  return svc;
}
