// Validación anual contra la tabla SHOA nueva. USO MANUAL: node dist/shoa-validar.js <estacion> <tabla.csv>
// CSV con encabezado: fecha_hora_utc,tipo,altura_m   (tipo = pleamar|bajamar). Solo se calcula el error;
// la tabla NO se guarda ni se copia en ningún lado. Marca la estación si pasa 10 min o 15 cm.
import { readFile, mkdir, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { cargar, modelo } from './mareas.js';
import { alturaMostrada, extremos } from './tides.js';
import { stateRoot } from './datos.js';

const [id, csv] = process.argv.slice(2);
if (!id || !csv) { console.error('Uso: shoa-validar <estacion> <tabla.csv>'); process.exit(2); }
const m = await cargar(); const est = m.est.get(id);
if (!est) { console.error(`estación desconocida: ${id}`); process.exit(1); }
const filas = (await readFile(csv, 'utf8')).trim().split(/\r?\n/).slice(1).map((l) => { const [f, t, a] = l.split(','); return { t: Date.parse(f), tipo: t.trim().toLowerCase(), h: Number(a) }; }).filter((x) => Number.isFinite(x.t) && Number.isFinite(x.h));
if (!filas.length) { console.error('la tabla no tiene filas válidas'); process.exit(1); }
const ini = Math.min(...filas.map((f) => f.t)) - 6 * 3_600_000, fin = Math.max(...filas.map((f) => f.t)) + 6 * 3_600_000;
const pred = extremos(modelo(m, id), ini, fin).map((e) => ({ t: e.timeMs, tipo: e.type === 'HIGH' ? 'pleamar' : 'bajamar', h: alturaMostrada(est, e.heightM) }));
const pares = filas.map((f) => { const c = pred.filter((p) => p.tipo === f.tipo).sort((a, b) => Math.abs(a.t - f.t) - Math.abs(b.t - f.t))[0]; return c && Math.abs(c.t - f.t) <= 3 * 3_600_000 ? { dtMin: (c.t - f.t) / 60000, dhCm: (c.h - f.h) * 100 } : null; }).filter((x): x is { dtMin: number; dhCm: number } => !!x);
const sesgo = pares.reduce((s, p) => s + p.dhCm, 0) / (pares.length || 1);
const abs = (a: number[]) => a.map(Math.abs);
const r = {
  estacion: id, calibradoANRS: est.datum.chartDatumOffsetM != null, pares: pares.length, sinPar: filas.length - pares.length,
  horaMin: { maxAbs: +Math.max(...abs(pares.map((p) => p.dtMin))).toFixed(1), mediaAbs: +(abs(pares.map((p) => p.dtMin)).reduce((s, x) => s + x, 0) / pares.length).toFixed(1) },
  alturaCm: { maxAbs: +Math.max(...abs(pares.map((p) => p.dhCm))).toFixed(1), sesgo: +sesgo.toFixed(1), maxAbsSinSesgo: +Math.max(...abs(pares.map((p) => p.dhCm - sesgo))).toFixed(1) },
};
const marcar = r.horaMin.maxAbs > 10 || (est.datum.chartDatumOffsetM != null ? r.alturaCm.maxAbs > 15 : r.alturaCm.maxAbsSinSesgo > 15);
const out = { ...r, marcada: marcar, criterio: 'más de 10 min o 15 cm', nota: r.calibradoANRS ? '' : 'estación sin calibrar a NRS: la altura se evalúa sin el sesgo medio' };
console.log(JSON.stringify(out, null, 2));
await mkdir(join(stateRoot(), 'shoa'), { recursive: true });
await writeFile(join(stateRoot(), 'shoa', `${id}-${new Date().toISOString().slice(0, 10)}.json`), JSON.stringify(out, null, 2));
process.exit(marcar ? 3 : 0);
