/** Interfaz común de clima. Toda fuente (Open-Meteo u otra) la implementa. */
export interface WeatherQuery {
  lat: number;
  lon: number;
  from: Date;
  to: Date;
  /** pedir oleaje (spots de mar) */
  marine: boolean;
}

export interface HourlyWeather {
  time: Date;
  windKmh: number | null;
  gustKmh: number | null;
  windDirDeg: number | null;
  waveM?: number | null;
  wavePeriodS?: number | null;
  waveDirDeg?: number | null;
}

export interface WeatherResult {
  providerId: string;
  attribution: string;
  kind: 'pronostico' | 'historico';
  fetchedAt: Date;
  hourly: HourlyWeather[];
  /** viene de la caché porque no hubo red */
  fromCache?: boolean;
  stale?: boolean;
  /** el oleaje no estuvo disponible para estas fechas */
  marineUnavailable?: boolean;
}

export interface WeatherProvider {
  readonly id: string;
  readonly attribution: string;
  getHourly(q: WeatherQuery): Promise<WeatherResult>;
}

export type FetchFn = (url: string) => Promise<{ ok: boolean; status: number; json(): Promise<unknown> }>;
