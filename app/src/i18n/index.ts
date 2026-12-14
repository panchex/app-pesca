/** Textos de la interfaz. Todo texto visible sale de un archivo de traducción (RF-11.3). */
import esCL from './es-CL.json';

type Dict = Record<string, string>;
const LOCALES: Record<string, Dict> = { 'es-CL': esCL as Dict };
let current: Dict = LOCALES['es-CL'];

export function setLocale(locale: string): void {
  current = LOCALES[locale] ?? LOCALES['es-CL'];
}

export function hasKey(key: string): boolean {
  return key in current;
}

/** t('clave', { var: valor }) -> texto con {var} reemplazado. Si falta la clave, devuelve la clave (y la prueba lo detecta). */
export function t(key: string, vars?: Record<string, string | number>): string {
  const s = current[key] ?? key;
  if (!vars) return s;
  return s.replace(/\{(\w+)\}/g, (_, k: string) => (k in vars ? String(vars[k]) : `{${k}}`));
}

export const LOCALE = 'es-CL';
