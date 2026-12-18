// Mapa de solo lectura con los spots PÚBLICOS, sin nombres: solo tipo de pesca y zona. Al tocar uno se abre su ficha.
import { useEffect, useRef, useState } from 'preact/hooks';
import type maplibregl from 'maplibre-gl';
import { crearMapa, marcador, maplibregl as ml } from './map';
import { FichaSpot } from './ficha';
import { spotsPublicos } from './data';
import { FISHING_LABEL, WATER_LABEL, type Fuente, type PublicSpot, type WaterType } from './types';

export function MapaPublico({ registrarse }: { registrarse: () => void }) {
  const div = useRef<HTMLDivElement>(null);
  const mapa = useRef<maplibregl.Map | null>(null);
  const marcas = useRef<maplibregl.Marker[]>([]);
  const [fuente, setFuente] = useState<Fuente<PublicSpot[]> | null>(null);
  const [filtro, setFiltro] = useState<WaterType | 'todos'>('todos');
  const [elegido, setElegido] = useState<string | null>(null);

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
        const el = marcador(s.waterType, describir(s));
        if (s.id === elegido) el.classList.add('elegido');
        el.setAttribute('aria-pressed', String(s.id === elegido));
        el.addEventListener('click', () => setElegido((x) => (x === s.id ? null : s.id)));
        return new ml.Marker({ element: el }).setLngLat([s.lon, s.lat]).addTo(m);
      });
  }, [fuente, filtro, elegido]);

  const spot = fuente?.datos.find((s) => s.id === elegido) ?? null;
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
      <div class="mapa-con-ficha">
        <div ref={div} class="mapa" />
        {spot && <FichaSpot spot={spot} cerrar={() => setElegido(null)} registrarse={registrarse} />}
      </div>
      <p class="aviso-referencial">
        Los spots públicos van sin nombre: solo el tipo de pesca y la zona. Toca uno para ver su ficha. Los spots de cada
        persona son privados y nunca aparecen aquí.
        {fuente?.origen === 'ejemplo' && <strong class="ejemplo"> Puntos de EJEMPLO, NO REALES.</strong>}
      </p>
    </div>
  );
}


/** Texto para lectores de pantalla y la ayuda del marcador: tipo de pesca y zona, sin nombre. */
function describir(s: PublicSpot) {
  return [s.fishingType ? FISHING_LABEL[s.fishingType] : WATER_LABEL[s.waterType], s.region].filter(Boolean).join(', ');
}
