/** Fechas: se guardan en UTC y se muestran en hora de Chile, sin codificar el cambio de horario a mano. */
import { CONFIG } from '../config/appConfig';

const TZ = CONFIG.timeZone;

export function fmtDateTime(d: Date | string | number, tz = TZ): string {
  return new Intl.DateTimeFormat('es-CL', { timeZone: tz, dateStyle: 'medium', timeStyle: 'short' }).format(new Date(d));
}
export function fmtTime(d: Date | string | number, tz = TZ): string {
  return new Intl.DateTimeFormat('es-CL', { timeZone: tz, hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(d));
}
export function fmtDate(d: Date | string | number, tz = TZ): string {
  return new Intl.DateTimeFormat('es-CL', { timeZone: tz, dateStyle: 'medium' }).format(new Date(d));
}

/** Partes de fecha y hora en la zona dada. */
export function zonedParts(d: Date, tz = TZ): { y: number; mo: number; d: number; h: number; mi: number; s: number; weekday: number } {
  const f = new Intl.DateTimeFormat('en-US', {
    timeZone: tz, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false, weekday: 'short',
  });
  const p = Object.fromEntries(f.formatToParts(d).map((x) => [x.type, x.value]));
  const wd = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'].indexOf(p.weekday);
  return { y: +p.year, mo: +p.month, d: +p.day, h: +p.hour % 24, mi: +p.minute, s: +p.second, weekday: wd };
}

/** Desfase de la zona respecto de UTC en minutos en un instante (negativo en Chile). */
export function tzOffsetMinutes(d: Date, tz = TZ): number {
  const p = zonedParts(d, tz);
  const asUtc = Date.UTC(p.y, p.mo - 1, p.d, p.h, p.mi, p.s);
  return Math.round((asUtc - Math.floor(d.getTime() / 1000) * 1000) / 60000);
}

/** Convierte una hora "de reloj" en la zona dada a un instante UTC (maneja cambios de horario). */
export function zonedToUtc(y: number, mo: number, d: number, h = 0, mi = 0, s = 0, tz = TZ): Date {
  const guess = Date.UTC(y, mo - 1, d, h, mi, s);
  let off = tzOffsetMinutes(new Date(guess), tz);
  let t = guess - off * 60000;
  const off2 = tzOffsetMinutes(new Date(t), tz);
  if (off2 !== off) {
    off = off2;
    t = guess - off * 60000;
  }
  return new Date(t);
}

/** Valor para <input type="datetime-local"> en hora de Chile. */
export function toLocalInput(d: Date, tz = TZ): string {
  const p = zonedParts(d, tz);
  const z = (n: number) => String(n).padStart(2, '0');
  return `${p.y}-${z(p.mo)}-${z(p.d)}T${z(p.h)}:${z(p.mi)}`;
}
export function fromLocalInput(v: string, tz = TZ): Date {
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(v);
  if (!m) throw new Error(`fecha inválida: ${v}`);
  return zonedToUtc(+m[1], +m[2], +m[3], +m[4], +m[5], 0, tz);
}
