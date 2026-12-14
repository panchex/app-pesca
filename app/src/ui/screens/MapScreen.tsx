import { useEffect, useRef, useState } from 'react';
import maplibregl from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { FileSource, PMTiles, Protocol } from 'pmtiles';
import { db, getSetting } from '../../db/db';
import { t } from '../../i18n';
import { blankStyle, mapsBaseUrl, packStyle, PACKS_FILE, storedPackFile } from '../../modules/maps';
import { useNav } from '../nav';
import { useLive } from '../hooks';
import { Screen } from '../components';

let protocol: Protocol | null = null;
function pmProtocol(): Protocol {
  if (!protocol) {
    protocol = new Protocol();
    maplibregl.addProtocol('pmtiles', protocol.tile);
  }
  return protocol;
}

/** Mapa con los spots propios. Funciona sin red con un paquete de provincia descargado. */
export function MapScreen() {
  const nav = useNav();
  const el = useRef<HTMLDivElement>(null);
  const map = useRef<maplibregl.Map | null>(null);
  const markers = useRef<maplibregl.Marker[]>([]);
  const [hasBase, setHasBase] = useState<boolean | null>(null);
  const spots = useLive(() => db().spots.toArray(), [], []);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      const dark = (await getSetting('theme', 'dark')) === 'dark';
      const base = mapsBaseUrl();
      let style = blankStyle(dark);
      for (const p of PACKS_FILE.packs) {
        const f = await storedPackFile(p, base);
        if (f) {
          pmProtocol().add(new PMTiles(new FileSource(f)));
          style = packStyle(p.file, dark);
          break;
        }
      }
      if (cancelled || !el.current) return;
      setHasBase(Object.keys((style.sources ?? {}) as object).length > 0);
      map.current = new maplibregl.Map({ container: el.current, style: style as maplibregl.StyleSpecification, center: [-72.94, -41.47], zoom: 8, attributionControl: { compact: true } });
      map.current.addControl(new maplibregl.NavigationControl(), 'top-right');
      map.current.on('contextmenu', (e) => nav.go({ name: 'spot-form', lat: e.lngLat.lat, lon: e.lngLat.lng }));
    })().catch(console.error);
    return () => {
      cancelled = true;
      map.current?.remove();
      map.current = null;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const m = map.current;
    if (!m) return;
    markers.current.forEach((x) => x.remove());
    markers.current = spots.map((s) => {
      const node = document.createElement('button');
      node.className = `pin pin-${s.waterType}`;
      node.title = s.name;
      node.onclick = () => nav.go({ name: 'spot', id: s.id });
      return new maplibregl.Marker({ element: node }).setLngLat([s.lon, s.lat]).addTo(m);
    });
    if (spots.length > 0) {
      const b = new maplibregl.LngLatBounds();
      spots.forEach((s) => b.extend([s.lon, s.lat]));
      m.fitBounds(b, { padding: 60, maxZoom: 12, duration: 0 });
    }
  }, [spots, nav, hasBase]);

  return (
    <Screen title={t('mapa.titulo')} back={false} actions={<button onClick={() => nav.go({ name: 'spot-form' })}>{t('spots.nuevo')}</button>}>
      {hasBase === false && (
        <p className="banner">
          {t('mapa.sin-paquete')} <button className="link" onClick={() => nav.go({ name: 'mapas-offline' })}>{t('mapa.descargar')}</button>
        </p>
      )}
      <div ref={el} className="map" aria-label={t('mapa.titulo')} />
      <p className="hint">{t('mapa.ayuda')}</p>
    </Screen>
  );
}
