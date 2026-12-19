// Port a TypeScript del modelo armónico de core/.../tides (Astro, Fuv, HarmonicModel, Analysis, Offset).
// Debe dar los mismos números que la app: se valida contra core/src/test/resources/crosscheck.json.
// Las tablas de constituyentes se leen de core/src/main/resources/ut_constants.json (una sola fuente).
import { readFileSync } from 'node:fs';

interface ConstRow { name: string; freq: number; doodson: (number | null)[]; semi: number | null; ishallow: number | null; nshallow: number | null }
interface Tables {
  const: ConstRow[];
  sat: { iconst: number[]; deldood: number[][]; phcorr: number[]; amprat: number[]; ilatfac: number[] };
  shallow: { iconst: number[]; iname: number[]; coef: number[] };
}

let T: Tables | null = null;
let indexByName: Map<string, number>;
let shallowIdx: number[];
export function cargarTablas(ruta = process.env.UT_CONSTANTS || '/srv/app-pesca/deploy/core/src/main/resources/ut_constants.json'): void {
  T = JSON.parse(readFileSync(ruta, 'utf8')) as Tables;
  indexByName = new Map(T.const.map((c, i) => [c.name.toUpperCase(), i]));
  shallowIdx = T.const.map((c, i) => (c.ishallow != null ? i : -1)).filter((i) => i >= 0);
}
const tables = (): Tables => { if (!T) cargarTablas(); return T!; };
export const conocido = (n: string) => { tables(); return indexByName.has(n.toUpperCase()); };

const MS_H = 3_600_000, MS_MIN = 60_000, MS_DAY = 86_400_000;
const toUtideDays = (ms: number) => 719163.0 + ms / MS_DAY;

const COEFS = [
  [270.434164, 13.1763965268, -0.000085, 0.000000039],
  [279.696678, 0.9856473354, 0.00002267, 0.0],
  [334.329556, 0.1114040803, -0.0007739, -0.00000026],
  [-259.183275, 0.0529539222, -0.0001557, -0.00000005],
  [281.220844, 0.0000470684, 0.0000339, 0.00000007],
];
function astro(jd: number): number[] {
  const d = jd - 693595.5, dd = d / 10000.0;
  const a1 = d, a2 = dd * dd, a3 = dd * dd * dd;
  const out = new Array(6).fill(0);
  for (let k = 0; k < 5; k++) { const c = COEFS[k]; out[k + 1] = ((c[0] + c[1] * a1 + c[2] * a2 + c[3] * a3) / 360.0) % 1.0; }
  out[0] = ((jd % 1.0) + 1.0) % 1.0 + out[2] - out[1];
  return out;
}

function computeV(a: number[]): number[] {
  const t = tables(); const rows = t.const; const v = new Array(rows.length).fill(0);
  for (let i = 0; i < rows.length; i++) {
    const c = rows[i];
    if (c.ishallow != null || c.semi == null) { v[i] = NaN; continue; }
    let x = c.semi;
    for (let j = 0; j < 6; j++) x += (c.doodson[j] ?? 0) * a[j];
    v[i] = x % 1.0;
  }
  for (const k of shallowIdx) {
    const c = rows[k]; const i0 = c.ishallow! - 1; let x = 0;
    for (let m = 0; m < c.nshallow!; m++) x += v[t.shallow.iname[i0 + m] - 1] * t.shallow.coef[i0 + m];
    v[k] = x;
  }
  return v;
}

function fuv(jd: number, latDeg: number) {
  const t = tables(); const n = t.const.length; const a = astro(jd);
  let lat = latDeg;
  if (Math.abs(lat) < 5) lat = (lat === 0 ? 1 : Math.sign(lat)) * 5;
  const slat = Math.sin((lat * Math.PI) / 180);
  const re = new Array(n).fill(1), im = new Array(n).fill(0);
  const s = t.sat;
  for (let k = 0; k < s.iconst.length; k++) {
    let rr = s.amprat[k];
    if (s.ilatfac[k] === 1) rr *= (0.36309 * (1 - 5 * slat * slat)) / slat;
    else if (s.ilatfac[k] === 2) rr *= 2.59808 * slat;
    const dd = s.deldood[k];
    const uu = (dd[0] * a[3] + dd[1] * a[4] + dd[2] * a[5] + s.phcorr[k]) % 1.0;
    const ang = 2 * Math.PI * uu; const i = s.iconst[k] - 1;
    re[i] += rr * Math.cos(ang); im[i] += rr * Math.sin(ang);
  }
  const f = new Array(n), u = new Array(n);
  for (let i = 0; i < n; i++) { f[i] = Math.hypot(re[i], im[i]); u[i] = Math.atan2(im[i], re[i]) / (2 * Math.PI); }
  const v = computeV(a);
  for (const k of shallowIdx) {
    const c = t.const[k]; const i0 = c.ishallow! - 1; let ff = 1, uu = 0;
    for (let m = 0; m < c.nshallow!; m++) { const j = t.shallow.iname[i0 + m] - 1; const coef = t.shallow.coef[i0 + m]; ff *= Math.pow(f[j], Math.abs(coef)); uu += u[j] * coef; }
    f[k] = ff; u[k] = uu;
  }
  return { f, u, v };
}

export interface Estacion {
  id: string; name: string; lat: number; lon: number; status: string; label?: string | null;
  datum: { meanM: number; chartDatumOffsetM?: number | null; chartDatumSource?: string | null; description?: string | null };
  constituents: { name: string; A: number; g: number }[];
  observation?: { provider: 'ioc' | 'uhslc'; code: string };
  [k: string]: unknown;
}

export interface Curva { heightAt(ms: number): number; rateAt(ms: number): number; meanM: number }

export class HarmonicModel implements Curva {
  meanM: number;
  private lat: number; private idx: number[]; private amp: number[]; private phase: number[]; private omega: number[];
  private key = -Infinity; private cf: number[] = []; private cu: number[] = [];
  constructor(est: Estacion) {
    const t = tables();
    this.meanM = est.datum.meanM; this.lat = est.lat;
    this.idx = []; this.amp = []; this.phase = []; this.omega = [];
    for (const c of est.constituents) {
      const i = indexByName.get(c.name.toUpperCase());
      if (i === undefined) throw new Error(`Constituyente desconocido: ${c.name}`);
      this.idx.push(i); this.amp.push(c.A); this.phase.push((c.g * Math.PI) / 180); this.omega.push(2 * Math.PI * t.const[i].freq);
    }
  }
  private ensure(ms: number) {
    const six = 6 * MS_H; const key = Math.floor(ms / six);
    if (key !== this.key) { const r = fuv(toUtideDays(key * six + six / 2), this.lat); this.cf = r.f; this.cu = r.u; this.key = key; }
  }
  private v(ms: number) { return computeV(astro(toUtideDays(ms))); }
  heightAt(ms: number): number {
    this.ensure(ms); const v = this.v(ms); let h = this.meanM;
    for (let k = 0; k < this.idx.length; k++) { const i = this.idx[k]; h += this.cf[i] * this.amp[k] * Math.cos(2 * Math.PI * (this.cu[i] + v[i]) - this.phase[k]); }
    return h;
  }
  rateAt(ms: number): number {
    this.ensure(ms); const v = this.v(ms); let r = 0;
    for (let k = 0; k < this.idx.length; k++) { const i = this.idx[k]; r -= this.cf[i] * this.amp[k] * this.omega[k] * Math.sin(2 * Math.PI * (this.cu[i] + v[i]) - this.phase[k]); }
    return r;
  }
  heightExact(ms: number): number {
    const r = fuv(toUtideDays(ms), this.lat); let h = this.meanM;
    for (let k = 0; k < this.idx.length; k++) { const i = this.idx[k]; h += r.f[i] * this.amp[k] * Math.cos(2 * Math.PI * (r.u[i] + r.v[i]) - this.phase[k]); }
    return h;
  }
}

export interface Desfase { timeMinutes: number; heightFactor: number; heightOffsetM: number }
export function conDesfase(base: Curva, o: Partial<Desfase>): Curva {
  const tm = o.timeMinutes ?? 0, hf = o.heightFactor ?? 1, ho = o.heightOffsetM ?? 0;
  if (tm === 0 && hf === 1 && ho === 0) return base;
  if (!(hf > 0)) throw new Error('heightFactor debe ser positivo');
  const dt = Math.round(tm * MS_MIN); const m = base.meanM;
  return { meanM: m + ho, heightAt: (ms) => m + hf * (base.heightAt(ms - dt) - m) + ho, rateAt: (ms) => hf * base.rateAt(ms - dt) };
}

export interface Extremo { timeMs: number; heightM: number; type: 'HIGH' | 'LOW' }
function refine(c: Curva, a: number, b: number): number {
  let ra = c.rateAt(a), lo = a, hi = b, i = 0;
  while (i < 40 && hi - lo > 1000) {
    const mid = Math.trunc((lo + hi) / 2); const rm = c.rateAt(mid);
    if (Math.sign(rm) === Math.sign(ra)) { lo = mid; ra = rm; } else hi = mid;
    i++;
  }
  return Math.trunc((lo + hi) / 2);
}
export function extremos(c: Curva, from: number, to: number, stepMinutes = 10, minRangeM = 0.02): Extremo[] {
  const step = stepMinutes * MS_MIN; const raw: Extremo[] = [];
  let tPrev = from, rPrev = c.rateAt(from), t = from + step;
  while (t <= to + step) {
    const tt = Math.min(t, to); const r = c.rateAt(tt);
    if (r === 0) { if (rPrev !== 0) raw.push({ timeMs: tt, heightM: c.heightAt(tt), type: rPrev > 0 ? 'HIGH' : 'LOW' }); }
    else if (rPrev !== 0 && Math.sign(r) !== Math.sign(rPrev)) { const te = refine(c, tPrev, tt); raw.push({ timeMs: te, heightM: c.heightAt(te), type: rPrev > 0 ? 'HIGH' : 'LOW' }); }
    tPrev = tt; rPrev = r !== 0 ? r : -rPrev;
    if (tt === to) break; t += step;
  }
  const out: Extremo[] = [];
  for (const e of raw) {
    const last = out.at(-1);
    if (last && Math.abs(last.heightM - e.heightM) < minRangeM) { out.pop(); continue; }
    if (last && last.type === e.type) { const more = (e.type === 'HIGH' && e.heightM > last.heightM) || (e.type === 'LOW' && e.heightM < last.heightM); if (more) out[out.length - 1] = e; continue; }
    out.push(e);
  }
  return out;
}
export const alturaMostrada = (e: Estacion, h: number) => h - e.datum.meanM + (e.datum.chartDatumOffsetM ?? 0);
