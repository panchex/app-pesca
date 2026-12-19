// Datos reales del punto para la ficha pública: viento y oleaje de la API (Open-Meteo vía el servidor), la marea
// (constantes armónicas de la estación real más cercana, validadas contra el mareógrafo) y la luna.
// Todo se valida antes de mostrarlo; si algo no llega, la ficha dice "no disponible" y no inventa nada.
import type { WaterType } from './types';

export interface Viento { kmh: number; rafagaKmh: number | null; desdeGrados: number | null }
export interface Oleaje { alturaM: number; periodoS: number | null }
export interface Extremo { t: string; alturaM: number; tipo: 'pleamar' | 'bajamar' }
export interface Marea {
  alturaM: number; tendencia: 'sube' | 'baja'; proximos: Extremo[];
  estacion: string; distanciaKm: number; precision: string; ceroAprox: boolean;
  validacion: { rmsAlturaM: number | null; horaMediaAbsMin: number | null } | null;
}
export interface Condiciones { hora: string; viento: Viento | null; oleaje: Oleaje | null; marea: Marea | null }

function leerMarea(d: any): Marea | null {
  const alturaM = num(d?.ahora?.alturaM, -5, 20);
  if (alturaM === null || !Array.isArray(d?.proximos) || typeof d?.estacion?.name !== 'string') return null;
  const proximos = d.proximos
    .filter((e: any) => typeof e?.t === 'string' && num(e?.alturaM, -5, 20) !== null && (e.tipo === 'pleamar' || e.tipo === 'bajamar'))
    .map((e: any) => ({ t: e.t, alturaM: e.alturaM, tipo: e.tipo }));
  const v = d.validacion;
  return {
    alturaM, tendencia: d.ahora.tendencia === 'baja' ? 'baja' : 'sube', proximos,
    estacion: d.estacion.name, distanciaKm: num(d.distanciaKm, 0, 20000) ?? 0, precision: String(d.precision ?? ''),
    ceroAprox: d.cero === 'LAT_calculada_aprox_NRS',
    validacion: v ? { rmsAlturaM: num(v.rmsAlturaM, 0, 10), horaMediaAbsMin: num(v.horaMediaAbsMin, 0, 600) } : null,
  };
}

const num = (v: unknown, min: number, max: number): number | null =>
  typeof v === 'number' && Number.isFinite(v) && v >= min && v <= max ? v : null;

async function json(url: string, ms = 8000): Promise<unknown> {
  const ctl = new AbortController();
  const t = setTimeout(() => ctl.abort(), ms);
  try {
    const r = await fetch(url, { signal: ctl.signal, headers: { Accept: 'application/json' } });
    if (!r.ok) throw new Error(String(r.status));
    return await r.json();
  } finally {
    clearTimeout(t);
  }
}

/** Índice de la hora UTC actual en las series horarias de Open-Meteo (timezone GMT). */
function indiceAhora(horas: unknown): number {
  if (!Array.isArray(horas)) return -1;
  const ahora = new Date().toISOString().slice(0, 13); // YYYY-MM-DDTHH
  return horas.findIndex((h) => typeof h === 'string' && h.startsWith(ahora));
}

const serie = (d: any, k: string, i: number) => (Array.isArray(d?.hourly?.[k]) ? d.hourly[k][i] : undefined);

export async function condiciones(lat: number, lon: number, agua: WaterType): Promise<Condiciones> {
  const hoy = new Date().toISOString().slice(0, 10);
  const q = (f: string) => `/api/clima?lat=${lat.toFixed(4)}&lon=${lon.toFixed(4)}&desde=${hoy}&hasta=${hoy}&fuente=${f}`;
  const [v, m, t] = await Promise.allSettled([
    json(q('viento')),
    agua === 'mar' ? json(q('marino')) : Promise.reject(),
    agua === 'mar' ? json(`/api/mareas/cerca?lat=${lat.toFixed(4)}&lon=${lon.toFixed(4)}`) : Promise.reject(),
  ]);
  let viento: Viento | null = null;
  let oleaje: Oleaje | null = null;
  if (v.status === 'fulfilled') {
    const i = indiceAhora((v.value as any)?.hourly?.time);
    const kmh = i >= 0 ? num(serie(v.value, 'wind_speed_10m', i), 0, 300) : null;
    if (kmh !== null) viento = { kmh, rafagaKmh: num(serie(v.value, 'wind_gusts_10m', i), 0, 400), desdeGrados: num(serie(v.value, 'wind_direction_10m', i), 0, 360) };
  }
  if (m.status === 'fulfilled') {
    const i = indiceAhora((m.value as any)?.hourly?.time);
    const alturaM = i >= 0 ? num(serie(m.value, 'wave_height', i), 0, 30) : null;
    if (alturaM !== null) oleaje = { alturaM, periodoS: num(serie(m.value, 'wave_period', i), 0, 40) };
  }
  const marea = t.status === 'fulfilled' ? leerMarea(t.value) : null;
  return { hora: new Date().toLocaleTimeString('es-CL', { hour: '2-digit', minute: '2-digit', hour12: false }), viento, oleaje, marea };
}

const PUNTOS = ['norte', 'noreste', 'este', 'sureste', 'sur', 'suroeste', 'oeste', 'noroeste'];
/** "del suroeste" a partir de los grados de donde viene el viento. */
export const rumbo = (g: number) => PUNTOS[Math.round(g / 45) % 8];

/**
 * Fase de la luna por cálculo astronómico simple (luna nueva de referencia 2000-01-06 18:14 UTC, mes sinódico medio).
 * El error es de unas horas, suficiente para nombrar la fase del día.
 */
export function luna(fecha = new Date()) {
  const SINODICO = 29.530588853;
  const ref = Date.UTC(2000, 0, 6, 18, 14);
  const edad = ((((fecha.getTime() - ref) / 86_400_000) % SINODICO) + SINODICO) % SINODICO;
  const iluminada = Math.round(((1 - Math.cos((2 * Math.PI * edad) / SINODICO)) / 2) * 100);
  const nombre =
    edad < 1.85 ? 'Luna nueva' : edad < 5.54 ? 'Creciente' : edad < 9.23 ? 'Cuarto creciente' : edad < 12.92 ? 'Gibosa creciente'
    : edad < 16.61 ? 'Luna llena' : edad < 20.3 ? 'Gibosa menguante' : edad < 23.99 ? 'Cuarto menguante' : edad < 27.68 ? 'Menguante' : 'Luna nueva';
  return { nombre, iluminada, edadDias: Math.round(edad) };
}
