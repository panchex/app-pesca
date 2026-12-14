/** Adaptador "armónicas propias": implementa la interfaz común TideSource. */
import { findExtremes } from './analysis';
import type { TideCurve } from './model';
import type { TideExtreme, TideSource, TideSourceInfo } from './source';
import type { TideStation } from './station';

export function datumLabel(station: TideStation): string {
  return station.datum.chartDatumOffsetM === null ? 'sobre el nivel medio (sin calibrar a NRS)' : 'sobre NRS (calibrado)';
}

export class HarmonicTideSource implements TideSource {
  readonly info: TideSourceInfo;
  constructor(
    private readonly curve: TideCurve,
    station: TideStation,
  ) {
    this.info = {
      id: 'armonicas',
      name: `Armónicas propias (${station.name})`,
      attribution: station.source.citation ?? station.source.name,
      status: station.status,
      datumLabel: datumLabel(station),
    };
  }
  async heightAt(t: Date): Promise<number> {
    return this.curve.heightAt(t.getTime());
  }
  async extremes(from: Date, to: Date): Promise<TideExtreme[]> {
    return findExtremes(this.curve, from, to);
  }
}

/**
 * Convierte la altura de la curva (sobre el cero de la serie) a la altura a mostrar:
 * sobre el nivel medio, o sobre NRS si la estación ya se calibró contra la tabla SHOA.
 */
export function displayHeight(heightM: number, station: TideStation): number {
  const off = station.datum.chartDatumOffsetM;
  return off === null ? heightM - station.datum.meanM : heightM - station.datum.meanM + off;
}
