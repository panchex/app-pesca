/** Carga el espejo de normativa: el real si existe en data/regulations/real/, si no el de EJEMPLO. */
import example from '@data/regulations/ejemplo.json';
import type { RegulationsMirror } from './regulations';

const realFiles = import.meta.glob<RegulationsMirror>('@data/regulations/real/*.json', { eager: true, import: 'default' });

export function loadMirror(): RegulationsMirror {
  const real = Object.values(realFiles).sort((a, b) => b.source.sourceDate.localeCompare(a.source.sourceDate));
  return real[0] ?? (example as RegulationsMirror);
}
