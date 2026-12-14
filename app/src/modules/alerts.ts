/** Alertas por spot (RF-3.1) y recordatorio por capturas pasadas (RF-3.2). Se evalúan en el teléfono. */
import { findExtremes, type TideCurve } from '@app-pesca/tide-engine';
import { CONFIG } from '../config/appConfig';
import type { Alert, Catch, TidePhaseFilter } from '../db/types';
import { noticeId } from './notifications';
import { zonedParts } from './time';
import type { HourlyWeather } from './weather/types';

export interface AlertWindow {
  start: Date;
  end: Date;
}

/** Fase de marea en un instante, para filtrar. "cerca" = a menos de una hora del extremo. */
export function tidePhasesAt(curve: TideCurve, at: Date): TidePhaseFilter[] {
  const out: TidePhaseFilter[] = [];
  out.push(curve.rateAt(at.getTime()) >= 0 ? 'subiendo' : 'bajando');
  const ext = findExtremes(curve, at.getTime() - 2 * 3_600_000, at.getTime() + 2 * 3_600_000);
  for (const e of ext) {
    if (Math.abs(e.time.getTime() - at.getTime()) <= 3_600_000) out.push(e.type === 'high' ? 'cerca-pleamar' : 'cerca-bajamar');
  }
  return out;
}

export function hourInWindow(h: number, from: number, to: number): boolean {
  return from <= to ? h >= from && h < to : h >= from || h < to;
}

/**
 * Horas que cumplen los umbrales de la alerta, agrupadas en ventanas continuas.
 * Sin dato de viento en una hora con umbral de viento: esa hora no cumple.
 */
export function evaluateAlert(alert: Pick<Alert, 'maxWindKmh' | 'tidePhases' | 'hourFrom' | 'hourTo'>, hourly: HourlyWeather[], curve: TideCurve | null, tz = CONFIG.timeZone): AlertWindow[] {
  const ok = hourly.filter((h) => {
    const local = zonedParts(h.time, tz).h;
    if (!hourInWindow(local, alert.hourFrom, alert.hourTo)) return false;
    if (alert.maxWindKmh !== undefined) {
      if (h.windKmh == null || h.windKmh > alert.maxWindKmh) return false;
      if (h.gustKmh != null && h.gustKmh > alert.maxWindKmh * 1.5) return false;
    }
    if (alert.tidePhases.length > 0) {
      if (!curve) return false;
      const ph = tidePhasesAt(curve, h.time);
      if (!alert.tidePhases.some((p) => ph.includes(p))) return false;
    }
    return true;
  });
  const windows: AlertWindow[] = [];
  for (const h of ok) {
    const last = windows[windows.length - 1];
    const end = new Date(h.time.getTime() + 3_600_000);
    if (last && h.time.getTime() <= last.end.getTime()) last.end = end;
    else windows.push({ start: h.time, end });
  }
  return windows;
}

export interface Conditions {
  moonPhase?: number; // 0..1
  tideTrend?: 'subiendo' | 'bajando';
  windKmh?: number;
}

/** Diferencia circular entre fases lunares (0..0,5). */
function moonDiff(a: number, b: number): number {
  const d = Math.abs(a - b) % 1;
  return Math.min(d, 1 - d);
}

/**
 * "Hace un mes pescaste esto con estas condiciones, hoy se repiten" (RF-3.2). Es un recordatorio,
 * no una estadística: busca capturas de hace 25 a 35 días con luna parecida (±2 días),
 * misma tendencia de marea y viento parecido (±10 km/h).
 */
export function similarPastCatches(today: Conditions, catches: (Catch & { moonPhase?: number })[], now: Date): Catch[] {
  const D = 86_400_000;
  return catches.filter((c) => {
    const age = (now.getTime() - Date.parse(c.time)) / D;
    if (age < 25 || age > 35) return false;
    const env = c.environment;
    if (!env) return false;
    if (today.moonPhase !== undefined && c.moonPhase !== undefined && moonDiff(today.moonPhase, c.moonPhase) > 2 / 29.53) return false;
    if (today.tideTrend && env.tide && env.tide.trend !== today.tideTrend) return false;
    if (today.windKmh !== undefined && env.wind && Math.abs(env.wind.speedKmh - today.windKmh) > 10) return false;
    return true;
  });
}

/** Avisos a programar: 2 horas antes de cada ventana (máximo 3), nunca en el pasado. */
export function planAlertNotices(alertId: string, spotName: string, windows: AlertWindow[], now: Date, title: string, bodyFor: (w: AlertWindow) => string): { id: number; at: Date; title: string; body: string }[] {
  return windows
    .filter((w) => w.end.getTime() > now.getTime())
    .slice(0, 3)
    .map((w, i) => ({
      id: noticeId(`alert:${alertId}:${i}`),
      at: new Date(Math.max(w.start.getTime() - 2 * 3_600_000, now.getTime() + 60_000)),
      title: title.replace('{spot}', spotName),
      body: bodyFor(w),
    }));
}
