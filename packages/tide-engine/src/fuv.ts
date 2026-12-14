/**
 * Corrección nodal/satélite (F, U) y argumento astronómico (V) por constituyente.
 * Port de FUV() de UTide (harmonics.py, MIT) para fase de Greenwich con tiempos exactos,
 * que es la configuración por defecto de utide.solve / utide.reconstruct.
 */
import { utAstron } from './astro';
import { CONST, NCONST, SHALLOW_K, TABLES } from './constituents';

export interface FUV {
  F: Float64Array; // factor de amplitud
  U: Float64Array; // corrección de fase (ciclos)
  V: Float64Array; // argumento astronómico (ciclos)
}

const SAT = TABLES.sat;
const SH = TABLES.shallow;

export function computeFUV(jd: number, latDeg: number): FUV {
  const { astro } = utAstron(jd);
  let lat = latDeg;
  if (Math.abs(lat) < 5) lat = Math.sign(lat || 1) * 5;
  const slat = Math.sin((lat * Math.PI) / 180);

  const re = new Float64Array(NCONST).fill(1);
  const im = new Float64Array(NCONST);
  for (let k = 0; k < SAT.iconst.length; k++) {
    let rr = SAT.amprat[k];
    if (SAT.ilatfac[k] === 1) rr *= (0.36309 * (1.0 - 5.0 * slat * slat)) / slat;
    else if (SAT.ilatfac[k] === 2) rr *= 2.59808 * slat;
    const dd = SAT.deldood[k];
    const uu = (dd[0] * astro[3] + dd[1] * astro[4] + dd[2] * astro[5] + SAT.phcorr[k]) % 1;
    const ang = 2 * Math.PI * uu;
    const i = SAT.iconst[k] - 1;
    re[i] += rr * Math.cos(ang);
    im[i] += rr * Math.sin(ang);
  }
  const F = new Float64Array(NCONST);
  const U = new Float64Array(NCONST);
  for (let i = 0; i < NCONST; i++) {
    F[i] = Math.hypot(re[i], im[i]);
    U[i] = Math.atan2(im[i], re[i]) / (2 * Math.PI);
  }

  const V = new Float64Array(NCONST);
  for (let i = 0; i < NCONST; i++) {
    const c = CONST[i];
    if (c.ishallow !== null || c.semi === null) {
      V[i] = NaN;
      continue;
    }
    let v = c.semi;
    for (let j = 0; j < 6; j++) v += (c.doodson[j] as number) * astro[j];
    V[i] = v % 1;
  }

  for (const k of SHALLOW_K) {
    const c = CONST[k];
    const i0 = (c.ishallow as number) - 1;
    const n = c.nshallow as number;
    let f = 1;
    let u = 0;
    let v = 0;
    for (let m = 0; m < n; m++) {
      const j = SH.iname[i0 + m] - 1;
      const coef = SH.coef[i0 + m];
      f *= Math.pow(F[j], Math.abs(coef));
      u += U[j] * coef;
      v += V[j] * coef;
    }
    F[k] = f;
    U[k] = u;
    V[k] = v;
  }
  return { F, U, V };
}
