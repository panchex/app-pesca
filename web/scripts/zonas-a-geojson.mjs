// Convierte chile-zonas.json (el que genera la CI de la app y publica en la pre-release debug-latest)
// en un GeoJSON liviano de regiones para el mapa base sin conexión de la web.
// Uso: node scripts/zonas-a-geojson.mjs <chile-zonas.json> [salida]
// Datos © colaboradores de OpenStreetMap (ODbL).
import { readFileSync, writeFileSync } from 'node:fs';

const [, , entrada, salida = 'public/base/chile-regiones.geojson'] = process.argv;
if (!entrada) {
  console.error('Uso: node scripts/zonas-a-geojson.mjs <chile-zonas.json> [salida]');
  process.exit(1);
}
const zonas = JSON.parse(readFileSync(entrada, 'utf8'));
const r3 = (n) => Math.round(n * 1000) / 1000;

const limpiar = (anillo) => {
  const out = [];
  for (const [x, y] of anillo) {
    const p = [r3(x), r3(y)];
    const u = out.at(-1);
    if (!u || u[0] !== p[0] || u[1] !== p[1]) out.push(p);
  }
  if (out.length && (out[0][0] !== out.at(-1)[0] || out[0][1] !== out.at(-1)[1])) out.push(out[0]);
  return out.length >= 4 ? out : null;
};

const features = zonas.regions.map((r) => ({
  type: 'Feature',
  properties: { id: r.id, nombre: r.name, ref: r.ref ?? null },
  geometry: {
    type: 'MultiPolygon',
    coordinates: (r.rings ?? []).map(limpiar).filter(Boolean).map((a) => [a]),
  },
}));

writeFileSync(
  salida,
  JSON.stringify({ type: 'FeatureCollection', attribution: zonas.attribution, generatedAt: zonas.generatedAt, features }),
);
console.log(`${features.length} regiones → ${salida}`);
