/** Conversión de fechas. Todo se trabaja en UTC (ms desde 1970). */

/** Ordinal proléptico gregoriano de 1970-01-01 (datetime.date(1970,1,1).toordinal() en Python). */
export const UNIX_EPOCH_ORDINAL = 719163;
export const MS_PER_DAY = 86_400_000;
export const MS_PER_HOUR = 3_600_000;
export const MS_PER_MINUTE = 60_000;

/** Convierte un instante a "días ordinales" como los usa UTide (1 = 0001-01-01 00:00 UTC). */
export function toUtideDays(t: Date | number): number {
  const ms = typeof t === 'number' ? t : t.getTime();
  return UNIX_EPOCH_ORDINAL + ms / MS_PER_DAY;
}

export function fromUtideDays(d: number): Date {
  return new Date((d - UNIX_EPOCH_ORDINAL) * MS_PER_DAY);
}

export function toMs(t: Date | number): number {
  return typeof t === 'number' ? t : t.getTime();
}
