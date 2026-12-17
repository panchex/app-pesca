// Mapa con MapLibre GL JS (el mismo motor que MapLibre Native de la app).
// Estilo en línea de OpenFreeMap; si no responde, mapa base propio con las regiones de Chile.
import maplibregl, { type StyleSpecification } from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { CHILE, ESTILO_MAPA, MAPA_BASE_LOCAL } from './config';
import type { WaterType } from './types';

let estiloCache: Promise<StyleSpecification | string> | null = null;

/** Prueba el estilo en línea una vez por carga de página; si falla, usa el local. */
function estilo(): Promise<StyleSpecification | string> {
  estiloCache ??= (async () => {
    try {
      const ctl = new AbortController();
      const t = setTimeout(() => ctl.abort(), 4000);
      const r = await fetch(ESTILO_MAPA, { signal: ctl.signal });
      clearTimeout(t);
      if (!r.ok) throw new Error(String(r.status));
      return (await r.json()) as StyleSpecification;
    } catch {
      return estiloLocal();
    }
  })();
  return estiloCache;
}

function estiloLocal(): StyleSpecification {
  const css = getComputedStyle(document.documentElement);
  const v = (n: string, d: string) => css.getPropertyValue(n).trim() || d;
  return {
    version: 8,
    sources: {
      regiones: {
        type: 'geojson',
        data: new URL(MAPA_BASE_LOCAL, document.baseURI).href,
        attribution: '© colaboradores de OpenStreetMap (ODbL)',
      },
    },
    layers: [
      { id: 'agua', type: 'background', paint: { 'background-color': v('--mapa-agua', '#a9d3df') } },
      { id: 'tierra', type: 'fill', source: 'regiones', paint: { 'fill-color': v('--mapa-tierra', '#eef1ea') } },
      { id: 'limites', type: 'line', source: 'regiones', paint: { 'line-color': v('--mapa-linea', '#9aa8a0'), 'line-width': 0.8 } },
    ],
  };
}

export async function crearMapa(contenedor: HTMLElement, opciones: Partial<maplibregl.MapOptions> = {}) {
  const st = await estilo();
  // El filtro nocturno es solo para el estilo en línea; el local ya trae sus colores de noche.
  contenedor.classList.toggle('mapa-local', typeof st === 'object' && !st.sprite);
  const map = new maplibregl.Map({
    container: contenedor,
    style: st,
    bounds: CHILE,
    fitBoundsOptions: { padding: 20 },
    attributionControl: { compact: true },
    cooperativeGestures: true,
    ...opciones,
  });
  map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
  return map;
}

export function marcador(tipo: WaterType, titulo: string, opciones: { borrador?: boolean } = {}) {
  const el = document.createElement('button');
  el.type = 'button';
  el.className = `pin pin-${tipo}${opciones.borrador ? ' pin-borrador' : ''}`;
  el.setAttribute('aria-label', titulo);
  el.title = titulo;
  return el;
}

export { maplibregl };
