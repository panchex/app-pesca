import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { hasKey, t } from './index';

function files(dir: string): string[] {
  return readdirSync(dir).flatMap((f) => {
    const p = join(dir, f);
    return statSync(p).isDirectory() ? files(p) : /\.(ts|tsx)$/.test(f) && !/\.test\./.test(f) ? [p] : [];
  });
}

const SRC = resolve(__dirname, '..');
const code = files(SRC).map((f) => readFileSync(f, 'utf8')).join('\n');

describe('textos es-CL', () => {
  it('toda clave fija usada en el código existe', () => {
    const keys = new Set<string>();
    for (const m of code.matchAll(/\bt\(\s*'([a-z][a-z0-9.-]*\.[a-z0-9.-]+)'/g)) keys.add(m[1]);
    for (const m of code.matchAll(/'([a-z]+\.(?:error|notif)\.[a-zA-Z.-]+)'/g)) keys.add(m[1]);
    for (const m of code.matchAll(/key: '([a-z]+\.[a-z-]+)'/g)) keys.add(m[1]);
    const missing = [...keys].filter((k) => !hasKey(k));
    expect(missing).toEqual([]);
    expect(keys.size).toBeGreaterThan(150);
  });
  it('familias dinámicas completas', () => {
    const fam: Record<string, string[]> = {
      agua: ['mar', 'lago', 'rio'],
      'marea.fase': ['subiendo', 'bajando', 'cerca-pleamar', 'cerca-bajamar'],
      'marea.precision': ['alta', 'media', 'baja', 'muy-baja', 'ajustada'],
      moon: ['nueva', 'creciente', 'cuarto-creciente', 'gibosa-creciente', 'llena', 'gibosa-menguante', 'cuarto-menguante', 'menguante'],
      'norma.tipo': ['temporada', 'veda', 'talla', 'cuota', 'devolucion', 'otra'],
      'licencia.estado': ['exento', 'sin-licencia', 'vigente', 'por-vencer', 'vencida'],
      'licencia.viaje': ['no-cubre', 'vencida-ese-dia', 'sin-licencia'],
      'clima.tendencia': ['sube', 'baja', 'estable', 'sin-datos'],
      clima: ['pronostico', 'historico'],
      'capturas.fuente': ['ahora', 'exif', 'manual'],
      'viajes.turno': ['dia', 'tarde', 'noche'],
      'viajes.rel': ['adulto', 'menor'],
      avisos: ['no-rescate', 'marea-prediccion', 'norma-vigente', 'viento-tendencia'],
    };
    const missing = Object.entries(fam).flatMap(([p, xs]) => xs.map((x) => `${p}.${x}`)).filter((k) => !hasKey(k));
    for (const s of ['open-meteo', 'uhslc', 'osm', 'sernapesca', 'utide', 'maplibre', 'suncalc']) {
      if (!hasKey(`atrib.${s}.nombre`) || !hasKey(`atrib.${s}.texto`)) missing.push(`atrib.${s}`);
    }
    expect(missing).toEqual([]);
  });
  it('reemplaza variables', () => {
    expect(t('marea.en-min', { min: 12 })).toBe('en 12 min');
  });
  it('los avisos de la sección 11 existen', () => {
    expect(t('avisos.no-rescate')).toMatch(/no es un servicio de rescate/);
    expect(t('avisos.marea-prediccion')).toMatch(/predicción/);
    expect(t('avisos.norma-vigente')).toMatch(/norma vigente/);
  });
});
