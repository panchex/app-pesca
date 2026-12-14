/** Configuración de la app. Los valores salen de config/app-config.json (raíz del repo). */
import raw from '@config/app-config.json';

export interface AppConfig {
  regulations: { staleAfterDays: number };
  plans: {
    status: string;
    freeBackedUpCatchesWithPhoto: number;
    storageQuotaGB: number;
    trialDays: number;
    pricesCLP: { monthly: number; semesterTotal: number; annualTotal: number };
    photoRetentionDaysAfterExpiry: number | null;
  };
  tides: { precisionKm: { high: number; medium: number; low: number }; nextHoursWindow: number };
  weather: { cacheTtlMinutes: number; gridRoundingDeg: number; trendThresholdKmh: number; historicalAfterDays: number };
  photos: { maxDimensionPx: number; jpegQuality: number };
  trips: { reminderMinHoursBefore: number; reminderMaxHoursBefore: number; quietHoursStart: number; quietHoursEnd: number };
  license: { defaultRemindDaysBefore: number };
  timeZone: string;
  ui: { defaultTheme: 'dark' | 'light'; locale: string };
  share: { watermark: string };
}

export const CONFIG: AppConfig = raw as unknown as AppConfig;
