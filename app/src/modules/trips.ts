/** Viajes locales (RF-8): planificación, aviso 24 a 36 h antes, acompañantes por apodo y gastos. */
import { CONFIG } from '../config/appConfig';
import { db, newId, nowIso } from '../db/db';
import type { Companion, Expense, Trip } from '../db/types';
import { t } from '../i18n';
import { getNotifier, noticeId, type LocalNotice } from './notifications';
import { zonedParts } from './time';

/**
 * Hora del aviso previo: dentro de la ventana [salida − máx, salida − mín] horas,
 * evitando horas de silencio (22 a 8 por defecto). Si el viaje está a menos de "mín" horas,
 * avisa en 1 minuto. Devuelve null si el viaje ya pasó.
 */
export function reminderTime(departure: Date, now: Date, cfg = CONFIG.trips, tz = CONFIG.timeZone): Date | null {
  const H = 3_600_000;
  if (departure.getTime() <= now.getTime()) return null;
  const earliest = departure.getTime() - cfg.reminderMaxHoursBefore * H;
  const latest = departure.getTime() - cfg.reminderMinHoursBefore * H;
  if (latest <= now.getTime()) return new Date(now.getTime() + 60_000);
  const quiet = (ms: number) => {
    const h = zonedParts(new Date(ms), tz).h;
    return cfg.quietHoursStart > cfg.quietHoursEnd ? h >= cfg.quietHoursStart || h < cfg.quietHoursEnd : h >= cfg.quietHoursStart && h < cfg.quietHoursEnd;
  };
  // preferencia: lo más cerca de 30 h antes, fuera de horas de silencio; se busca en pasos de 30 min
  const target = departure.getTime() - ((cfg.reminderMinHoursBefore + cfg.reminderMaxHoursBefore) / 2) * H;
  const start = Math.max(earliest, now.getTime() + 60_000);
  let best: number | null = null;
  for (let ms = start; ms <= latest; ms += 30 * 60_000) {
    if (quiet(ms)) continue;
    if (best === null || Math.abs(ms - target) < Math.abs(best - target)) best = ms;
  }
  return new Date(best ?? Math.max(start, Math.min(target, latest)));
}

export interface TripInput {
  spotId: string;
  departure: Date;
  shift?: Trip['shift'];
  companions?: Companion[];
}

/** Turno propuesto según la hora de salida (local). */
export function suggestShift(departure: Date, tz = CONFIG.timeZone): NonNullable<Trip['shift']> {
  const h = zonedParts(departure, tz).h;
  return h >= 5 && h < 12 ? 'dia' : h >= 12 && h < 19 ? 'tarde' : 'noche';
}

export function makeCompanion(nickname: string, relation: Companion['relation']): Companion {
  const n = nickname.trim();
  if (!n) throw new Error('trips.error.apodo');
  return { id: newId(), nickname: n, relation };
}

export function addExpense(trip: Trip, amountCLP: number, note: string): Trip {
  if (!Number.isFinite(amountCLP) || amountCLP <= 0) throw new Error('trips.error.monto');
  const e: Expense = { id: newId(), amountCLP: Math.round(amountCLP), note: note.trim().slice(0, 80) };
  return { ...trip, expenses: [...trip.expenses, e] };
}

export function totalExpenses(trip: Pick<Trip, 'expenses'>): number {
  return trip.expenses.reduce((s, e) => s + e.amountCLP, 0);
}

export async function scheduleTripReminder(trip: Trip, spotName: string, now = new Date()): Promise<number[]> {
  const n = await getNotifier();
  await n.cancel(trip.notificationIds);
  const at = reminderTime(new Date(trip.departure), now);
  if (!at) return [];
  const id = noticeId(`trip:${trip.id}`);
  const notice: LocalNotice = { id, at, title: t('trips.notif.titulo', { spot: spotName }), body: t('trips.notif.cuerpo'), extra: { route: `trip/${trip.id}` } };
  await n.schedule([notice]);
  return [id];
}

export async function saveTrip(input: TripInput, spotName: string, id?: string): Promise<Trip> {
  const existing = id ? await db().trips.get(id) : undefined;
  const trip: Trip = {
    id: id ?? newId(),
    spotId: input.spotId,
    departure: input.departure.toISOString(),
    shift: input.shift ?? suggestShift(input.departure),
    companions: input.companions ?? existing?.companions ?? [],
    expenses: existing?.expenses ?? [],
    notificationIds: existing?.notificationIds ?? [],
    forecastFetchedAt: existing?.forecastFetchedAt,
    createdAt: existing?.createdAt ?? nowIso(),
  };
  trip.notificationIds = await scheduleTripReminder(trip, spotName);
  await db().trips.put(trip);
  return trip;
}

export async function deleteTrip(id: string): Promise<void> {
  const trip = await db().trips.get(id);
  if (trip) await (await getNotifier()).cancel(trip.notificationIds);
  await db().trips.delete(id);
}

