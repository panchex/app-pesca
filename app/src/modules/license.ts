/** Licencia de pesca recreativa en el perfil local (RF-7.4, RF-7.5). Sin edad ni datos de discapacidad. */
import type { Profile, WaterType } from '../db/types';

export function computeExpiry(purchaseDate: string, duration: 'anual' | 'mensual' | 'semanal'): string {
  const [y, m, d] = purchaseDate.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d));
  if (duration === 'anual') dt.setUTCFullYear(dt.getUTCFullYear() + 1);
  else if (duration === 'mensual') dt.setUTCMonth(dt.getUTCMonth() + 1);
  else dt.setUTCDate(dt.getUTCDate() + 7);
  dt.setUTCDate(dt.getUTCDate() - 1); // vence el día anterior al mismo día del período siguiente (supuesto, por validar)
  return dt.toISOString().slice(0, 10);
}

export function coversWater(profile: Pick<Profile, 'licenseType' | 'exempt'>, water: WaterType): boolean {
  if (profile.exempt) return true;
  if (!profile.licenseType) return false;
  if (profile.licenseType === 'ambas') return true;
  return water === 'mar' ? profile.licenseType === 'maritima' : profile.licenseType === 'continental';
}

export type LicenseStatus = 'exento' | 'sin-licencia' | 'vigente' | 'por-vencer' | 'vencida';

/** Estado de la licencia en una fecha "YYYY-MM-DD" (hora de Chile). */
export function licenseStatus(p: Pick<Profile, 'exempt' | 'expiresOn' | 'remindDaysBefore' | 'licenseType'>, todayYmd: string): LicenseStatus {
  if (p.exempt) return 'exento';
  if (!p.licenseType || !p.expiresOn) return 'sin-licencia';
  if (todayYmd > p.expiresOn) return 'vencida';
  const days = (Date.parse(`${p.expiresOn}T00:00:00Z`) - Date.parse(`${todayYmd}T00:00:00Z`)) / 86_400_000;
  return days <= p.remindDaysBefore ? 'por-vencer' : 'vigente';
}

/** Recordatorio de licencia para un viaje (RF-7.5). A un usuario exento nunca se le muestra. */
export function tripLicenseReminder(p: Pick<Profile, 'exempt' | 'licenseType' | 'expiresOn'>, water: WaterType, tripYmd: string): 'ninguno' | 'no-cubre' | 'vencida-ese-dia' | 'sin-licencia' {
  if (p.exempt) return 'ninguno';
  if (!p.licenseType) return 'sin-licencia';
  if (!coversWater(p as Profile, water)) return 'no-cubre';
  if (p.expiresOn && tripYmd > p.expiresOn) return 'vencida-ese-dia';
  return 'ninguno';
}
