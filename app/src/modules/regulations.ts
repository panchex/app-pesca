/**
 * Normativa (RF-7, sección 5). La app muestra la regla con su fuente y su fecha y NUNCA decide si se puede pescar.
 * Una regla depende del tipo de agua, el nombre del cuerpo de agua, la especie y la fecha.
 */
import { CONFIG } from '../config/appConfig';
import { zonedParts } from './time';

export type RuleKind = 'temporada' | 'veda' | 'talla' | 'cuota' | 'devolucion' | 'otra';

export interface Rule {
  id: string;
  waterType: 'mar' | 'lago' | 'rio';
  /** null = regla general del tipo de agua en la región */
  bodyName: string | null;
  regionCode: string | null;
  /** tramo, por ejemplo "desembocadura" */
  section: string | null;
  speciesId: string | null;
  kind: RuleKind;
  /** "MM-DD" (cada año) o "YYYY-MM-DD" (fecha fija). Sin fechas = rige todo el año. */
  from?: string;
  to?: string;
  minSizeCm?: number;
  dailyQuota?: number;
  text: string;
  citation: string;
}

export interface RegulationsMirror {
  schema: 'app-pesca/regulations';
  schemaVersion: number;
  status: 'real' | 'ejemplo';
  label?: string;
  source: { name: string; url: string; sourceDate: string };
  rules: Rule[];
}

export interface RuleQuery {
  waterType: 'mar' | 'lago' | 'rio';
  bodyName?: string | null;
  regionCode?: string | null;
  speciesId?: string | null;
  date: Date;
}

export interface RuleAnswer {
  rules: Rule[];
  /** el cuerpo de agua no tiene filas propias: rige la regla general (y el aviso lo dice) */
  usedGeneral: boolean;
  /** hay reglas por tramo (desembocadura): pedir al usuario confirmar el tipo de agua */
  needsSectionConfirmation: boolean;
  sourceDate: string;
  daysSinceSource: number;
  /** datos viejos: se muestran en gris */
  stale: boolean;
  isExample: boolean;
}

const norm = (s: string) => s.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase().trim();

/** ¿La fecha (en hora de Chile) cae dentro del rango de la regla? Maneja rangos que cruzan el año. */
export function ruleActiveOn(rule: Pick<Rule, 'from' | 'to'>, date: Date, tz = CONFIG.timeZone): boolean {
  if (!rule.from && !rule.to) return true;
  const p = zonedParts(date, tz);
  const ymd = `${p.y}-${String(p.mo).padStart(2, '0')}-${String(p.d).padStart(2, '0')}`;
  const md = ymd.slice(5);
  const from = rule.from ?? '';
  const to = rule.to ?? '';
  if (from.length === 10 || to.length === 10) {
    return (!from || ymd >= from) && (!to || ymd <= to);
  }
  if (from <= to) return md >= from && md <= to;
  return md >= from || md <= to; // cruza el año (por ejemplo, noviembre a mayo)
}

export function daysBetween(a: Date, b: Date): number {
  return Math.floor((b.getTime() - a.getTime()) / 86_400_000);
}

export function queryRules(q: RuleQuery, mirror: RegulationsMirror, staleAfterDays = CONFIG.regulations.staleAfterDays, now = new Date()): RuleAnswer {
  const region = q.regionCode ?? null;
  const candidates = mirror.rules.filter(
    (r) => r.waterType === q.waterType && (r.regionCode === null || region === null || r.regionCode === region) && (!q.speciesId || r.speciesId === null || r.speciesId === q.speciesId),
  );
  const body = q.bodyName ? norm(q.bodyName) : null;
  const own = body ? candidates.filter((r) => r.bodyName !== null && norm(r.bodyName) === body) : [];
  const general = candidates.filter((r) => r.bodyName === null);
  // en mar la regla es por especie y región: no hay cuerpo de agua
  const usedGeneral = q.waterType !== 'mar' && own.length === 0;
  const pool = q.waterType === 'mar' ? general : own.length > 0 ? [...own, ...general.filter((g) => !own.some((o) => o.kind === g.kind && o.speciesId === g.speciesId))] : general;
  const rules = pool.filter((r) => ruleActiveOn(r, q.date));
  const sourceDate = mirror.source.sourceDate;
  const days = daysBetween(new Date(`${sourceDate}T12:00:00Z`), now);
  return {
    rules,
    usedGeneral,
    needsSectionConfirmation: own.some((r) => r.section !== null),
    sourceDate,
    daysSinceSource: days,
    stale: days > staleAfterDays,
    isExample: mirror.status !== 'real',
  };
}
