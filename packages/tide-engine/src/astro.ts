/**
 * Variables astronómicas (tau, s, h, p, N', p') en ciclos y sus derivadas en ciclos/día.
 * Port directo de ut_astron (UTide, MIT), que viene de t_astron.m de t_tide
 * (Pawlowicz et al. 2002), con fórmulas del Explanatory Supplement (1961).
 */
const COEFS: readonly (readonly number[])[] = [
  [270.434164, 13.1763965268, -0.000085, 0.000000039], // s
  [279.696678, 0.9856473354, 0.00002267, 0.0], // h
  [334.329556, 0.1114040803, -0.0007739, -0.00000026], // p
  [-259.183275, 0.0529539222, -0.0001557, -0.00000005], // np
  [281.220844, 0.0000470684, 0.0000339, 0.00000007], // pp
];

/** Equivalente a fmod de C / rem de MATLAB (conserva el signo del dividendo). */
export function fmod(a: number, b: number): number {
  return a % b;
}

export interface Astro {
  /** [tau, s, h, p, np, pp] en ciclos */
  astro: number[];
  /** derivadas en ciclos por día */
  ader: number[];
}

export function utAstron(jd: number): Astro {
  const daten = 693595.5;
  const d = jd - daten;
  const D = d / 10000;
  const args = [1, d, D * D, D * D * D];
  const astro5 = COEFS.map((c) => fmod((c[0] * args[0] + c[1] * args[1] + c[2] * args[2] + c[3] * args[3]) / 360, 1));
  const tau = (((jd % 1) + 1) % 1) + astro5[1] - astro5[0];
  const dargs = [0, 1, 2.0e-4 * D, 3.0e-4 * D * D];
  const ader5 = COEFS.map((c) => (c[0] * dargs[0] + c[1] * dargs[1] + c[2] * dargs[2] + c[3] * dargs[3]) / 360);
  const dtau = 1 + ader5[1] - ader5[0];
  return { astro: [tau, ...astro5], ader: [dtau, ...ader5] };
}
