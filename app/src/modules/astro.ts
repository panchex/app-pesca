/** Luna y sol calculados en el dispositivo con suncalc (H4, RF-2.3). Sin red. */
import SunCalc from 'suncalc';

export type MoonPhaseName =
  | 'nueva'
  | 'creciente'
  | 'cuarto-creciente'
  | 'gibosa-creciente'
  | 'llena'
  | 'gibosa-menguante'
  | 'cuarto-menguante'
  | 'menguante';

/** phase de suncalc: 0 nueva, 0,25 cuarto creciente, 0,5 llena, 0,75 cuarto menguante. */
export function phaseName(phase: number): MoonPhaseName {
  const p = ((phase % 1) + 1) % 1;
  const names: MoonPhaseName[] = ['nueva', 'creciente', 'cuarto-creciente', 'gibosa-creciente', 'llena', 'gibosa-menguante', 'cuarto-menguante', 'menguante'];
  return names[Math.round(p * 8) % 8];
}

export interface AstroInfo {
  moon: { phase: number; phaseName: MoonPhaseName; illuminationPct: number; rise?: Date; set?: Date };
  sun: { sunrise?: Date; sunset?: Date; dawn?: Date; dusk?: Date };
}

const valid = (d: Date | undefined) => (d && !Number.isNaN(d.getTime()) ? d : undefined);

export function astroAt(lat: number, lon: number, at: Date): AstroInfo {
  const il = SunCalc.getMoonIllumination(at);
  const mt = SunCalc.getMoonTimes(at, lat, lon);
  const st = SunCalc.getTimes(at, lat, lon);
  return {
    moon: { phase: il.phase, phaseName: phaseName(il.phase), illuminationPct: Math.round(il.fraction * 1000) / 10, rise: valid(mt.rise), set: valid(mt.set) },
    sun: { sunrise: valid(st.sunrise), sunset: valid(st.sunset), dawn: valid(st.dawn), dusk: valid(st.dusk) },
  };
}
