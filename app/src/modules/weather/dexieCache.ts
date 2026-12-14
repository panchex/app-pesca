import { db } from '../../db/db';
import type { WeatherCache } from './service';

export const dexieWeatherCache: WeatherCache = {
  get: (key) => db().cache.get(key),
  put: async (key, value) => {
    await db().cache.put({ key, value, fetchedAt: new Date().toISOString() });
  },
};
