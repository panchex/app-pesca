import { describe, expect, it } from 'vitest';
import reg from '@data/regulations/ejemplo.json';
import { queryRules, ruleActiveOn, type RegulationsMirror } from './regulations';
import { computeExpiry, coversWater, licenseStatus, tripLicenseReminder } from './license';

const M = reg as RegulationsMirror;
const d = (s: string) => new Date(s);

describe('normativa (RF-7)', () => {
  it('rango que cruza el año (noviembre a mayo)', () => {
    const r = { from: '11-14', to: '05-03' };
    expect(ruleActiveOn(r, d('2026-12-20T15:00:00Z'))).toBe(true);
    expect(ruleActiveOn(r, d('2027-03-01T15:00:00Z'))).toBe(true);
    expect(ruleActiveOn(r, d('2026-07-01T15:00:00Z'))).toBe(false);
  });
  it('usa la fecha en hora de Chile, no UTC', () => {
    // 14-nov 01:00Z = 13-nov 22:00 en Chile: aún no abre
    expect(ruleActiveOn({ from: '11-14', to: '05-03' }, d('2026-11-14T01:00:00Z'))).toBe(false);
  });
  it('lago con filas propias suma la general', () => {
    const a = queryRules({ waterType: 'lago', bodyName: 'lago ejemplo', regionCode: 'CL-LL', date: d('2026-12-10T15:00:00Z') }, M, 45, d('2026-12-14T12:00:00Z'));
    expect(a.usedGeneral).toBe(false);
    expect(a.rules.map((r) => r.id).sort()).toEqual(['ej-1', 'ej-2', 'ej-3']);
    expect(a.isExample).toBe(true);
    expect(a.stale).toBe(false);
  });
  it('lago sin filas propias cae a la regla general y lo avisa', () => {
    const a = queryRules({ waterType: 'lago', bodyName: 'Lago Sin Datos', regionCode: 'CL-LL', date: d('2026-12-10T15:00:00Z') }, M, 45, d('2026-12-14T12:00:00Z'));
    expect(a.usedGeneral).toBe(true);
    expect(a.rules.map((r) => r.id)).toEqual(['ej-1']);
  });
  it('río con tramo pide confirmar desembocadura', () => {
    const a = queryRules({ waterType: 'rio', bodyName: 'Río Ejemplo', regionCode: 'CL-LL', date: d('2026-12-10T15:00:00Z') }, M);
    expect(a.needsSectionConfirmation).toBe(true);
  });
  it('mar: por especie y región', () => {
    const a = queryRules({ waterType: 'mar', regionCode: 'CL-LL', speciesId: 'robalo', date: d('2026-12-10T15:00:00Z') }, M);
    expect(a.rules.map((r) => r.id)).toEqual(['ej-5']);
    expect(a.usedGeneral).toBe(false);
  });
  it('gris tras 45 días (constante configurable)', () => {
    const q = { waterType: 'lago' as const, date: d('2026-12-10T15:00:00Z') };
    expect(queryRules(q, M, 45, d('2026-12-16T12:00:00Z')).stale).toBe(false); // 45 días
    expect(queryRules(q, M, 45, d('2026-12-17T12:00:00Z')).stale).toBe(true); // 46 días
    expect(queryRules(q, M, 60, d('2026-12-17T12:00:00Z')).stale).toBe(false);
  });
});

describe('licencia (RF-7.4, RF-7.5)', () => {
  it('vencimiento por duración', () => {
    expect(computeExpiry('2026-03-10', 'anual')).toBe('2027-03-09');
    expect(computeExpiry('2026-01-31', 'mensual')).toBe('2026-03-02'); // supuesto: 31-ene + 1 mes = 3-mar, menos un día
    expect(computeExpiry('2026-03-10', 'semanal')).toBe('2026-03-16');
  });
  it('cobertura por tipo de agua', () => {
    expect(coversWater({ licenseType: 'continental', exempt: false }, 'mar')).toBe(false);
    expect(coversWater({ licenseType: 'maritima', exempt: false }, 'mar')).toBe(true);
    expect(coversWater({ licenseType: 'ambas', exempt: false }, 'rio')).toBe(true);
    expect(coversWater({ exempt: true }, 'rio')).toBe(true);
  });
  it('estados y recordatorio de viaje', () => {
    const p = { exempt: false, licenseType: 'continental' as const, expiresOn: '2026-12-20', remindDaysBefore: 7 };
    expect(licenseStatus(p, '2026-12-01')).toBe('vigente');
    expect(licenseStatus(p, '2026-12-14')).toBe('por-vencer');
    expect(licenseStatus(p, '2026-12-21')).toBe('vencida');
    expect(tripLicenseReminder(p, 'mar', '2026-12-15')).toBe('no-cubre');
    expect(tripLicenseReminder(p, 'lago', '2026-12-22')).toBe('vencida-ese-dia');
    expect(tripLicenseReminder({ ...p, exempt: true }, 'mar', '2026-12-22')).toBe('ninguno');
  });
});
