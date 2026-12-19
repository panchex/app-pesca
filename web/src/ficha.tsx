// Ficha de un spot público para quien no tiene cuenta: se ve como la ficha real, con datos reales del punto
// (viento, oleaje, luna, especies del catálogo) y capturas ilustradas. Las capturas reales piden cuenta.
import { useEffect, useRef, useState } from 'preact/hooks';
import { condiciones, luna, rumbo, type Condiciones } from './condiciones';
import { especies } from './data';
import { PezIlustrado, VARIANTES } from './pez';
import { FISHING_LABEL, WATER_LABEL, type PublicSpot, type Species } from './types';

const hora = (iso: string) => new Date(iso).toLocaleTimeString('es-CL', { hour: '2-digit', minute: '2-digit', hour12: false });

const AGUA_DE: Record<PublicSpot['waterType'], string> = { mar: 'agua de mar', lago: 'lago', rio: 'río' };

export function FichaSpot({ spot, cerrar, registrarse }: { spot: PublicSpot; cerrar: () => void; registrarse: () => void }) {
  const [cond, setCond] = useState<Condiciones | 'cargando' | 'error'>('cargando');
  const [esp, setEsp] = useState<Species[] | null>(null);
  const caja = useRef<HTMLElement>(null);
  const titulo = spot.fishingType ? FISHING_LABEL[spot.fishingType] : WATER_LABEL[spot.waterType];
  const l = luna();

  useEffect(() => {
    let vivo = true;
    setCond('cargando');
    condiciones(spot.lat, spot.lon, spot.waterType).then((c) => vivo && setCond(c)).catch(() => vivo && setCond('error'));
    especies().then((f) => vivo && setEsp(f.datos.filter((s) => s.waters?.includes(spot.waterType))));
    caja.current?.focus({ preventScroll: true });
    if (matchMedia('(max-width: 700px)').matches) caja.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    const tecla = (e: KeyboardEvent) => e.key === 'Escape' && cerrar();
    addEventListener('keydown', tecla);
    return () => {
      vivo = false;
      removeEventListener('keydown', tecla);
    };
  }, [spot.id]);

  const c = typeof cond === 'object' ? cond : null;
  return (
    <aside ref={caja} tabIndex={-1} class="ficha" role="dialog" aria-modal="false" aria-labelledby="ficha-titulo">
      <div class="ficha-cabeza">
        <span class={`ficha-punto pin-${spot.waterType}`} aria-hidden="true" />
        <div>
          <h3 id="ficha-titulo">{titulo}</h3>
          <span class="tenue">{[WATER_LABEL[spot.waterType], spot.region ?? 'Spot público'].join(' · ')}</span>
        </div>
        <button type="button" class="btn-icono" aria-label="Cerrar la ficha" onClick={cerrar}>✕</button>
      </div>
      <p class="ficha-sello">Vista simulada · contenido real · <button type="button" class="enlace" onClick={registrarse}>regístrate</button></p>

      <div class="ficha-cuerpo">
        <section>
          <h4>Ahora en este punto</h4>
          <dl class="ficha-datos">
            <div>
              <dt>Viento</dt>
              <dd>
                {cond === 'cargando' ? '…' : c?.viento
                  ? <>{Math.round(c.viento.kmh)} km/h{c.viento.desdeGrados !== null && <small> del {rumbo(c.viento.desdeGrados)}</small>}{c.viento.rafagaKmh !== null && <small>ráfagas {Math.round(c.viento.rafagaKmh)}</small>}</>
                  : <span class="nd">No disponible</span>}
              </dd>
            </div>
            {spot.waterType === 'mar' && (
              <div>
                <dt>Oleaje</dt>
                <dd>
                  {cond === 'cargando' ? '…' : c?.oleaje
                    ? <>{c.oleaje.alturaM.toFixed(1)} m{c.oleaje.periodoS !== null && <small>cada {Math.round(c.oleaje.periodoS)} s</small>}</>
                    : <span class="nd">No disponible</span>}
                </dd>
              </div>
            )}
            {spot.waterType === 'mar' && (
              <div>
                <dt>Marea</dt>
                <dd>
                  {cond === 'cargando' ? '…' : c?.marea
                    ? <>{c.marea.alturaM.toFixed(1)} m, {c.marea.tendencia}{c.marea.proximos.slice(0, 2).map((e) => <small>{e.tipo} {hora(e.t)} ({e.alturaM.toFixed(1)} m)</small>)}</>
                    : <span class="nd">No disponible</span>}
                </dd>
              </div>
            )}
            <div>
              <dt>Luna</dt>
              <dd>{l.nombre}<small>{l.iluminada}% iluminada</small></dd>
            </div>
          </dl>
          <p class="ficha-fuente">
            {c && (c.viento || c.oleaje) ? `Pronóstico de Open-Meteo para las ${c.hora}. ` : ''}
            {c?.marea ? `Marea: predicción con las constantes de ${c.marea.estacion} (a ${Math.round(c.marea.distanciaKm)} km)${c.marea.validacion?.horaMediaAbsMin != null ? `, contrastada con el mareógrafo: ${Math.round(c.marea.validacion.horaMediaAbsMin)} min de error medio en la hora` : ''}; alturas ${c.marea.ceroAprox ? 'sobre la marea más baja calculada (aprox. de las tablas)' : 'sobre el nivel medio'}. Es una predicción: no considera viento ni presión. ` : ''}
            Luna: cálculo astronómico.
          </p>
        </section>

        <section>
          <h4>Capturas en este spot</h4>
          <div class="ficha-capturas">
            {VARIANTES.map((v) => (
              <figure class="captura-simulada">
                <span class="etiqueta-ilustracion">Ilustración</span>
                <PezIlustrado variante={v} titulo="Ilustración de un pez, no es una captura real" />
                <figcaption aria-hidden="true">
                  <span class="borroso">■■■■■ ■■■</span>
                  <span class="borroso">■,■ kg · ■■■■■■</span>
                </figcaption>
              </figure>
            ))}
          </div>
          <p class="ficha-candado">Las capturas de arriba son dibujos. Con cuenta ves las capturas reales que la gente comparte en este spot.</p>
        </section>
        <section>
          <h4>Especies del catálogo para {AGUA_DE[spot.waterType]}</h4>
          {esp === null ? <p class="tenue">…</p> : esp.length === 0 ? <p class="tenue">El catálogo aún no tiene especies para este tipo de agua.</p> : (
            <ul class="ficha-especies">
              {esp.slice(0, 6).map((s) => <li>{s.commonName}</li>)}
              {esp.length > 6 && <li class="tenue">y {esp.length - 6} más</li>}
            </ul>
          )}
        </section>

      </div>

      <div class="ficha-pie">
        <button type="button" class="btn btn-primario" onClick={registrarse}>Crear cuenta</button>
        <button type="button" class="btn btn-texto" onClick={cerrar}>Cerrar</button>
      </div>
    </aside>
  );
}
