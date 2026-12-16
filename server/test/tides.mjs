// Valida el port contra el crosscheck de UTide del repo (sintético).
import { readFileSync } from 'node:fs';
import { HarmonicModel, extremos, cargarTablas } from '../dist/tides.js';
const R = process.argv[2] || new URL('../../', import.meta.url).pathname;
cargarTablas(`${R}/core/src/main/resources/ut_constants.json`);
const est = JSON.parse(readFileSync(`${R}/core/src/test/resources/synthetic_station.json`, 'utf8'));
const cc = JSON.parse(readFileSync(`${R}/core/src/test/resources/crosscheck.json`, 'utf8'));
const m = new HarmonicModel(est);
let max = 0, maxEx = 0;
for (const p of cc.points) { const d = Math.abs(m.heightExact(Date.parse(p.t)) - p.utide); if (d > max) max = d; const d2 = Math.abs(m.heightAt(Date.parse(p.t)) - p.utide); if (d2 > maxEx) maxEx = d2; }
console.log('max |exacto - utide| (m):', max.toExponential(2), ' max |cache - utide| (m):', maxEx.toExponential(2));
console.log('truthExtremesWindow', JSON.stringify(cc.truthExtremesWindow), 'n=', cc.truthExtremes.length, JSON.stringify(cc.truthExtremes[0]));
const w = cc.truthExtremesWindow; const [a, b] = Array.isArray(w) ? w.map((x) => Date.parse(x)) : [Date.parse(w.from ?? w.start), Date.parse(w.to ?? w.end)];
const ex = extremos(m, a, b);
console.log('extremos calculados', ex.length);
let maxMin = 0;
for (const t of cc.truthExtremes) { const tt = Date.parse(t.t ?? t.time); const best = ex.filter((e) => (e.type === 'HIGH') === (t.type === 'HIGH' || t.type === 'high' || t.type === 'pleamar')).sort((x, y) => Math.abs(x.timeMs - tt) - Math.abs(y.timeMs - tt))[0]; if (best) maxMin = Math.max(maxMin, Math.abs(best.timeMs - tt) / 60000); }
console.log('max diferencia de hora vs verdad (min):', maxMin.toFixed(2));
if (max > 1e-6 || maxEx > 1e-3 || maxMin > 3) { console.error('FALLA: el port se aleja de UTide'); process.exit(1); }
console.log('OK: el port coincide con UTide');
