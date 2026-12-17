// Mapa de solo lectura con los spots PÚBLICOS. Nombres referenciales, nunca los de la app ni los de un usuario.
import { useEffect, useRef, useState } from 'preact/hooks';
import type maplibregl from 'maplibre-gl';
import { crearMapa, marcador, maplibregl as ml } from './map';
import { spotsPublicos } from './data';
import { FISHING_LABEL, WATER_LABEL, type Fuente, type PublicSpot, type WaterType } from './types';

export function MapaPublico() {
  const div = useRef<HTMLDivElement>(null);
  const mapa = useRef<maplibregl.Map | null>(null);
  const marcas = useRef<maplibregl.Marker[]>([]);
  const [fuente, setFuente] = useState<Fuente<PublicSpot[]> | null>(null);
  const [filtro, setFiltro] = useState<WaterType | 'todos'>('todos');

  useEffect(() => {
    let vivo = true;
    crearMapa(div.current!).then((m) => {
      if (!vivo) return m.remove();
      mapa.current = m;
      spotsPublicos().then((f) => {
        if (!vivo) return;
        // Encuadra los spots (Chile completo se ve muy chico en pantallas anchas).
        if (f.datos.length) {
          const b = new ml.LngLatBounds();
          f.datos.forEach((s) => b.extend([s.lon, s.lat]));
          m.fitBounds(b, { padding: 50, maxZoom: 9, duration: 0 });
        }
        setFuente(f);
      });
    });
    return () => {
      vivo = false;
      mapa.current?.remove();
    };
  }, []);

  useEffect(() => {
    const m = mapa.current;
    if (!m || !fuente) return;
    marcas.current.forEach((x) => x.remove());
    marcas.current = fuente.datos
      .filter((s) => filtro === 'todos' || s.waterType === filtro)
      .map((s) => {
        const pop = new ml.Popup({ offset: 14, closeButton: false }).setDOMContent(tarjeta(s));
        return new ml.Marker({ element: marcador(s.waterType, s.nombreReferencial) }).setLngLat([s.lon, s.lat]).setPopup(pop).addTo(m);
      });
  }, [fuente, filtro]);

  const cuenta = (t: WaterType) => fuente?.datos.filter((s) => s.waterType === t).length ?? 0;

  return (
    <div class="mapa-publico">
      <div class="filtros" role="group" aria-label="Filtrar por tipo de agua">
        {(['todos', 'mar', 'lago', 'rio'] as const).map((t) => (
          <button type="button" class={`chip${filtro === t ? ' activo' : ''}`} aria-pressed={filtro === t} onClick={() => setFiltro(t)}>
            {t === 'todos' ? `Todos (${fuente?.datos.length ?? 0})` : `${WATER_LABEL[t]} (${cuenta(t)})`}
          </button>
        ))}
      </div>
      <div ref={div} class="mapa" />
      <p class="aviso-referencial">
        Los nombres de este mapa son solo referenciales: no son los de la app ni los de ningún pescador. Se muestran
        únicamente spots públicos; los spots de cada persona son privados y nunca aparecen aquí.
        {fuente?.origen === 'ejemplo' && <strong class="ejemplo"> Puntos de EJEMPLO, NO REALES.</strong>}
      </p>
    </div>
  );
}

function tarjeta(s: PublicSpot) {
  const el = document.createElement('div');
  el.className = 'pop';
  const h = document.createElement('strong');
  h.textContent = s.nombreReferencial;
  const p = document.createElement('span');
  p.textContent = [s.fishingType ? FISHING_LABEL[s.fishingType] : WATER_LABEL[s.waterType], s.region].filter(Boolean).join(' · ');
  el.append(h, p);
  return el;
}
