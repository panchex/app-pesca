// Panel de la cuenta: mismas secciones que la app (spots, capturas, equipo) más el mapa para crear y mover spots.
import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import type maplibregl from 'maplibre-gl';
import { crearMapa, marcador, maplibregl as ml } from './map';
import { borrar, cargarEjemplo, datos, nuevoId, salir, sesion, upsert, vincularGoogle } from './store';
import { useSignal } from './signal';
import { especies } from './data';
import {
  FISHING_LABEL, GEAR_LABEL, WATER_LABEL,
  type Catch, type FishingType, type GearKind, type Lure, type Species, type Spot, type WaterType,
} from './types';

export type Seccion = 'panel' | 'mapa' | 'spots' | 'capturas' | 'equipos' | 'sorteos' | 'cuenta';
const SECCIONES: [Seccion, string][] = [
  ['panel', 'Resumen'],
  ['mapa', 'Mapa'],
  ['spots', 'Spots'],
  ['capturas', 'Capturas'],
  ['equipos', 'Equipos'],
  ['sorteos', 'Sorteos'],
  ['cuenta', 'Cuenta'],
];

const PLURAL: Record<GearKind, string> = { senuelo: 'Señuelos', cana: 'Cañas', carrete: 'Carretes', linea: 'Líneas', conjunto: 'Conjuntos' };
const fecha = (ms: number) => new Date(ms).toLocaleDateString('es-CL', { day: 'numeric', month: 'short', year: 'numeric' });
const aguaDe = (f: FishingType): WaterType => (f.startsWith('mar') ? 'mar' : f.startsWith('lago') ? 'lago' : 'rio');

function useEspecies() {
  const [l, setL] = useState<Species[]>([]);
  useEffect(() => { especies().then((f) => setL(f.datos)); }, []);
  return l;
}

export function Panel({ seccion, ir }: { seccion: Seccion; ir: (s: Seccion) => void }) {
  const s = useSignal(sesion)!;
  return (
    <div class="panel">
      <nav class="panel-nav" aria-label="Secciones">
        {SECCIONES.map(([id, nombre]) => (
          <a href={`#${id}`} class={seccion === id ? 'activo' : ''} aria-current={seccion === id ? 'page' : undefined}
            onClick={(e) => { e.preventDefault(); ir(id); }}>
            {nombre}
            {id === 'sorteos' && <span class="pronto">Pronto</span>}
          </a>
        ))}
      </nav>
      <main class="panel-main">
        <p class="demo-banda">Demostración: lo que guardes aquí queda solo en este navegador ({s.email}).</p>
        {seccion === 'panel' && <Resumen ir={ir} />}
        {seccion === 'mapa' && <MapaSpots />}
        {seccion === 'spots' && <Spots ir={ir} />}
        {seccion === 'capturas' && <Capturas />}
        {seccion === 'equipos' && <Equipos />}
        {seccion === 'sorteos' && <Sorteos />}
        {seccion === 'cuenta' && <Cuenta />}
      </main>
    </div>
  );
}

function Resumen({ ir }: { ir: (s: Seccion) => void }) {
  const d = useSignal(datos);
  const esp = useEspecies();
  const nombreEsp = (id?: string | null) => esp.find((e) => e.id === id)?.commonName ?? id ?? 'Sin especie';
  const ultimas = [...d.capturas].sort((a, b) => b.time - a.time).slice(0, 5);
  const vacio = !d.spots.length && !d.capturas.length && !d.equipo.length;
  return (
    <section>
      <h1>Tu pesca</h1>
      <div class="cifras">
        <button type="button" onClick={() => ir('spots')}><b>{d.spots.length}</b> spots</button>
        <button type="button" onClick={() => ir('capturas')}><b>{d.capturas.length}</b> capturas</button>
        <button type="button" onClick={() => ir('equipos')}><b>{d.equipo.length}</b> piezas de equipo</button>
      </div>
      {vacio ? (
        <div class="vacio">
          <p>Aún no tienes nada guardado. Parte creando un spot en el mapa, o carga datos de ejemplo para ver cómo se ve.</p>
          <div class="acciones">
            <button type="button" class="btn btn-primario" onClick={() => ir('mapa')}>Crear un spot</button>
            <button type="button" class="btn" onClick={cargarEjemplo}>Cargar ejemplo</button>
          </div>
        </div>
      ) : (
        <>
          <h2>Últimas capturas</h2>
          {ultimas.length ? (
            <ul class="lista">
              {ultimas.map((c) => (
                <li><strong>{c.speciesOtherText || nombreEsp(c.speciesId)}</strong>
                  <span>{[c.lengthCm && `${c.lengthCm} cm`, c.weightKg && `${c.weightKg} kg`, fecha(c.time)].filter(Boolean).join(' · ')}</span></li>
              ))}
            </ul>
          ) : <p class="tenue">Sin capturas todavía.</p>}
        </>
      )}
    </section>
  );
}

// ---------- Mapa con spots propios: tocar el mapa crea, tocar un spot edita, arrastrar mueve ----------
function MapaSpots() {
  const div = useRef<HTMLDivElement>(null);
  const mapa = useRef<maplibregl.Map | null>(null);
  const marcas = useRef<maplibregl.Marker[]>([]);
  const borradorMarca = useRef<maplibregl.Marker | null>(null);
  const d = useSignal(datos);
  const [edit, setEdit] = useState<Spot | null>(null);
  const [listo, setListo] = useState(false);
  const editRef = useRef(edit);
  editRef.current = edit;

  useEffect(() => {
    let vivo = true;
    crearMapa(div.current!, { cooperativeGestures: false }).then((m) => {
      if (!vivo) return m.remove();
      mapa.current = m;
      if (datos.get().spots.length) {
        const b = new ml.LngLatBounds();
        datos.get().spots.forEach((s) => b.extend([s.lon, s.lat]));
        m.fitBounds(b, { padding: 60, maxZoom: 11, duration: 0 });
      }
      m.on('click', (e) => {
        if (editRef.current) return;
        const t = Date.now();
        setEdit({ id: nuevoId(), name: '', lat: +e.lngLat.lat.toFixed(6), lon: +e.lngLat.lng.toFixed(6), waterType: 'lago', fishingType: null, origin: 'propio', createdAt: t, updatedAt: t });
      });
      setListo(true); // pinta las marcas con el mapa listo
    });
    return () => { vivo = false; mapa.current?.remove(); };
  }, []);

  useEffect(() => {
    const m = mapa.current;
    if (!m) return;
    marcas.current.forEach((x) => x.remove());
    borradorMarca.current?.remove();
    marcas.current = d.spots.filter((s) => s.id !== edit?.id).map((s) => {
      const el = marcador(s.waterType, s.name);
      el.addEventListener('click', (ev) => { ev.stopPropagation(); setEdit({ ...s }); });
      return new ml.Marker({ element: el }).setLngLat([s.lon, s.lat]).addTo(m);
    });
    if (edit) {
      const mk = new ml.Marker({ element: marcador(edit.waterType, 'Spot en edición', { borrador: true }), draggable: true })
        .setLngLat([edit.lon, edit.lat]).addTo(m);
      mk.on('dragend', () => {
        const p = mk.getLngLat();
        setEdit((x) => x && { ...x, lat: +p.lat.toFixed(6), lon: +p.lng.toFixed(6) });
      });
      borradorMarca.current = mk;
    }
  }, [d.spots, edit, listo]);

  const existe = edit && d.spots.some((s) => s.id === edit.id);
  return (
    <section class="con-mapa">
      <h1>Mapa</h1>
      <p class="tenue">Toca el mapa para crear un spot. Toca uno tuyo para editarlo; mientras lo editas, arrástralo para moverlo.</p>
      <div class="mapa-y-hoja">
        <div ref={div} class="mapa mapa-panel" />
        {edit && (
          <FormSpot spot={edit} cambiar={setEdit} nuevo={!existe}
            guardar={() => { upsert('spots', { ...edit, updatedAt: Date.now() }); setEdit(null); }}
            borrar={existe ? () => { borrar('spots', edit.id); setEdit(null); } : undefined}
            cancelar={() => setEdit(null)} />
        )}
      </div>
    </section>
  );
}

function FormSpot({ spot, cambiar, guardar, borrar: alBorrar, cancelar, nuevo }: {
  spot: Spot; cambiar: (s: Spot) => void; guardar: () => void; borrar?: () => void; cancelar: () => void; nuevo: boolean;
}) {
  const [confirmar, setConfirmar] = useState(false);
  const set = (p: Partial<Spot>) => cambiar({ ...spot, ...p });
  return (
    <form class="hoja-lateral" onSubmit={(e) => { e.preventDefault(); if (spot.name.trim()) guardar(); }}>
      <h2>{nuevo ? 'Nuevo spot' : 'Editar spot'}</h2>
      <label for="sp-nombre">Nombre</label>
      <input id="sp-nombre" value={spot.name} required onInput={(e) => set({ name: e.currentTarget.value })} />
      <label for="sp-pesca">Tipo de pesca</label>
      <select id="sp-pesca" value={spot.fishingType ?? ''} onChange={(e) => {
        const f = (e.currentTarget.value || null) as FishingType | null;
        set({ fishingType: f, waterType: f ? aguaDe(f) : spot.waterType });
      }}>
        <option value="">Sin indicar</option>
        {Object.entries(FISHING_LABEL).map(([v, l]) => <option value={v}>{l}</option>)}
      </select>
      {!spot.fishingType && (
        <>
          <label for="sp-agua">Agua</label>
          <select id="sp-agua" value={spot.waterType} onChange={(e) => set({ waterType: e.currentTarget.value as WaterType })}>
            {Object.entries(WATER_LABEL).map(([v, l]) => <option value={v}>{l}</option>)}
          </select>
        </>
      )}
      <label for="sp-notas">Notas</label>
      <textarea id="sp-notas" rows={3} value={spot.notes ?? ''} onInput={(e) => set({ notes: e.currentTarget.value })} />
      <p class="coords">{spot.lat.toFixed(5)}, {spot.lon.toFixed(5)}</p>
      <div class="acciones">
        <button type="submit" class="btn btn-primario" disabled={!spot.name.trim()}>Guardar</button>
        <button type="button" class="btn" onClick={cancelar}>Cancelar</button>
        {alBorrar && (confirmar
          ? <button type="button" class="btn btn-peligro" onClick={alBorrar}>Confirmar borrado</button>
          : <button type="button" class="btn btn-texto" onClick={() => setConfirmar(true)}>Borrar</button>)}
      </div>
    </form>
  );
}

function Spots({ ir }: { ir: (s: Seccion) => void }) {
  const d = useSignal(datos);
  const capturasDe = (id: string) => d.capturas.filter((c) => c.spotId === id).length;
  return (
    <section>
      <div class="titulo-accion">
        <h1>Spots</h1>
        <button type="button" class="btn btn-primario" onClick={() => ir('mapa')}>Nuevo en el mapa</button>
      </div>
      <p class="tenue">Tus spots son privados. Nadie más los ve.</p>
      {d.spots.length === 0 ? <p class="vacio">Aún no tienes spots.</p> : (
        <ul class="lista">
          {[...d.spots].sort((a, b) => a.name.localeCompare(b.name, 'es')).map((s) => (
            <li>
              <span class={`punto punto-${s.waterType}`} aria-hidden="true" />
              <strong>{s.name}</strong>
              <span>{[s.fishingType ? FISHING_LABEL[s.fishingType] : WATER_LABEL[s.waterType], `${capturasDe(s.id)} capturas`].join(' · ')}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

// ---------- Capturas ----------
function Capturas() {
  const d = useSignal(datos);
  const esp = useEspecies();
  const [edit, setEdit] = useState<Catch | null>(null);
  const nombreEsp = (c: Catch) => c.speciesOtherText || esp.find((e) => e.id === c.speciesId)?.commonName || c.speciesId || 'Sin especie';
  const nueva = (): Catch => ({ id: nuevoId(), time: Date.now(), timeSource: 'manual', createdAt: Date.now() });
  return (
    <section>
      <div class="titulo-accion">
        <h1>Capturas</h1>
        <button type="button" class="btn btn-primario" onClick={() => setEdit(nueva())}>Nueva captura</button>
      </div>
      {edit && <FormCaptura c={edit} esp={esp} cerrar={() => setEdit(null)} />}
      {d.capturas.length === 0 ? <p class="vacio">Aún no tienes capturas.</p> : (
        <ul class="lista">
          {[...d.capturas].sort((a, b) => b.time - a.time).map((c) => (
            <li>
              <strong>{nombreEsp(c)}</strong>
              <span>{[c.lengthCm && `${c.lengthCm} cm`, c.weightKg && `${c.weightKg} kg`, d.spots.find((s) => s.id === c.spotId)?.name, fecha(c.time)].filter(Boolean).join(' · ')}</span>
              <button type="button" class="btn btn-texto" onClick={() => setEdit({ ...c })}>Editar</button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function FormCaptura({ c, esp, cerrar }: { c: Catch; esp: Species[]; cerrar: () => void }) {
  const d = useSignal(datos);
  const [x, setX] = useState(c);
  const set = (p: Partial<Catch>) => setX({ ...x, ...p });
  const conjuntos = d.equipo.filter((e) => e.kind === 'conjunto');
  const existe = d.capturas.some((k) => k.id === c.id);
  const dia = new Date(x.time - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 16);
  const num = (v: string) => (v.trim() === '' ? null : Number(v.replace(',', '.')));
  return (
    <form class="tarjeta-form" onSubmit={(e) => { e.preventDefault(); upsert('capturas', x); cerrar(); }}>
      <h2>{existe ? 'Editar captura' : 'Nueva captura'}</h2>
      <div class="rejilla">
        <div>
          <label for="ca-esp">Especie</label>
          <select id="ca-esp" value={x.speciesOtherText ? 'otro' : x.speciesId ?? ''} onChange={(e) => {
            const v = e.currentTarget.value;
            set(v === 'otro' ? { speciesId: 'otro', speciesOtherText: x.speciesOtherText ?? '' } : { speciesId: v || null, speciesOtherText: null });
          }}>
            <option value="">Sin indicar</option>
            {esp.map((s) => <option value={s.id}>{s.commonName}</option>)}
            <option value="otro">Otra o no identificada</option>
          </select>
        </div>
        {x.speciesId === 'otro' && (
          <div>
            <label for="ca-otra">¿Cuál?</label>
            <input id="ca-otra" value={x.speciesOtherText ?? ''} onInput={(e) => set({ speciesOtherText: e.currentTarget.value })} />
          </div>
        )}
        <div>
          <label for="ca-fecha">Fecha y hora</label>
          <input id="ca-fecha" type="datetime-local" value={dia} onInput={(e) => { const t = new Date(e.currentTarget.value).getTime(); if (!isNaN(t)) set({ time: t }); }} />
        </div>
        <div>
          <label for="ca-spot">Spot</label>
          <select id="ca-spot" value={x.spotId ?? ''} onChange={(e) => set({ spotId: e.currentTarget.value || null })}>
            <option value="">Sin spot</option>
            {d.spots.map((s) => <option value={s.id}>{s.name}</option>)}
          </select>
        </div>
        <div>
          <label for="ca-largo">Largo (cm)</label>
          <input id="ca-largo" inputMode="decimal" value={x.lengthCm ?? ''} onInput={(e) => set({ lengthCm: num(e.currentTarget.value) })} />
        </div>
        <div>
          <label for="ca-peso">Peso (kg)</label>
          <input id="ca-peso" inputMode="decimal" value={x.weightKg ?? ''} onInput={(e) => set({ weightKg: num(e.currentTarget.value) })} />
        </div>
        <div>
          <label for="ca-equipo">Equipo</label>
          <select id="ca-equipo" value={x.setId ?? ''} onChange={(e) => set({ setId: e.currentTarget.value || null })}>
            <option value="">Sin indicar</option>
            {conjuntos.map((s) => <option value={s.id}>{s.favorite ? `★ ${s.name}` : s.name}</option>)}
          </select>
        </div>
        <div>
          <label for="ca-senuelo">Señuelo</label>
          <input id="ca-senuelo" list="senuelos" value={x.lure ?? ''} onInput={(e) => set({ lure: e.currentTarget.value || null })} />
          <datalist id="senuelos">{d.equipo.filter((e) => e.kind === 'senuelo').map((e) => <option value={e.name} />)}</datalist>
        </div>
      </div>
      <label for="ca-notas">Notas</label>
      <textarea id="ca-notas" rows={2} value={x.notes ?? ''} onInput={(e) => set({ notes: e.currentTarget.value })} />
      <p class="tenue">Las fotos y el entorno (marea, viento, luna) se agregan desde la app al registrar en el lugar.</p>
      <div class="acciones">
        <button type="submit" class="btn btn-primario">Guardar</button>
        <button type="button" class="btn" onClick={cerrar}>Cancelar</button>
        {existe && <button type="button" class="btn btn-texto" onClick={() => { borrar('capturas', x.id); cerrar(); }}>Borrar</button>}
      </div>
    </form>
  );
}

// ---------- Equipos ----------
function Equipos() {
  const d = useSignal(datos);
  const [edit, setEdit] = useState<Lure | null>(null);
  const grupos = useMemo(() => (Object.keys(GEAR_LABEL) as GearKind[]).map((k) => [k, d.equipo.filter((e) => e.kind === k)] as const), [d.equipo]);
  return (
    <section>
      <div class="titulo-accion">
        <h1>Equipos</h1>
        <button type="button" class="btn btn-primario" onClick={() => setEdit({ id: nuevoId(), name: '', kind: 'senuelo', createdAt: Date.now() })}>Agregar</button>
      </div>
      {edit && <FormEquipo e={edit} cerrar={() => setEdit(null)} />}
      {d.equipo.length === 0 && <p class="vacio">Aún no tienes equipo guardado.</p>}
      {grupos.filter(([, l]) => l.length).map(([k, l]) => (
        <div class="grupo">
          <h2>{PLURAL[k]}</h2>
          <ul class="lista">
            {l.map((e) => (
              <li>
                <strong>{e.favorite ? '★ ' : ''}{e.name}</strong>
                <span>{[e.type, e.color, e.weightG && `${e.weightG} g`, e.brand, e.spec, e.fishingTypes?.map((f) => FISHING_LABEL[f]).join(', ')].filter(Boolean).join(' · ')}</span>
                <button type="button" class="btn btn-texto" onClick={() => setEdit({ ...e })}>Editar</button>
              </li>
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
}

function FormEquipo({ e, cerrar }: { e: Lure; cerrar: () => void }) {
  const d = useSignal(datos);
  const [x, setX] = useState(e);
  const set = (p: Partial<Lure>) => setX({ ...x, ...p });
  const existe = d.equipo.some((k) => k.id === e.id);
  const tipos = x.fishingTypes ?? [];
  return (
    <form class="tarjeta-form" onSubmit={(ev) => { ev.preventDefault(); if (x.name.trim()) { upsert('equipo', x); cerrar(); } }}>
      <h2>{existe ? 'Editar equipo' : 'Agregar equipo'}</h2>
      <div class="rejilla">
        <div>
          <label for="eq-tipo">Tipo</label>
          <select id="eq-tipo" value={x.kind} onChange={(ev) => set({ kind: ev.currentTarget.value as GearKind })}>
            {Object.entries(GEAR_LABEL).map(([v, l]) => <option value={v}>{l}</option>)}
          </select>
        </div>
        <div>
          <label for="eq-nombre">Nombre</label>
          <input id="eq-nombre" required value={x.name} onInput={(ev) => set({ name: ev.currentTarget.value })} />
        </div>
        {x.kind === 'senuelo' && (
          <>
            <div><label for="eq-st">Tipo de señuelo</label><input id="eq-st" value={x.type ?? ''} onInput={(ev) => set({ type: ev.currentTarget.value || null })} /></div>
            <div><label for="eq-color">Color</label><input id="eq-color" value={x.color ?? ''} onInput={(ev) => set({ color: ev.currentTarget.value || null })} /></div>
            <div><label for="eq-peso">Peso (g)</label><input id="eq-peso" inputMode="decimal" value={x.weightG ?? ''} onInput={(ev) => { const v = ev.currentTarget.value.replace(',', '.'); set({ weightG: v ? Number(v) : null }); }} /></div>
          </>
        )}
        <div><label for="eq-marca">Marca</label><input id="eq-marca" value={x.brand ?? ''} onInput={(ev) => set({ brand: ev.currentTarget.value || null })} /></div>
        <div><label for="eq-spec">Detalle</label><input id="eq-spec" placeholder="Largo, acción, libras…" value={x.spec ?? ''} onInput={(ev) => set({ spec: ev.currentTarget.value || null })} /></div>
      </div>
      {x.kind === 'conjunto' && (
        <fieldset>
          <legend>Para qué pesca se propone</legend>
          <div class="chips">
            {(Object.entries(FISHING_LABEL) as [FishingType, string][]).map(([v, l]) => (
              <label class="chip-check">
                <input type="checkbox" checked={tipos.includes(v)} onChange={(ev) => set({ fishingTypes: ev.currentTarget.checked ? [...tipos, v] : tipos.filter((t) => t !== v) })} /> {l}
              </label>
            ))}
          </div>
          <label class="chip-check"><input type="checkbox" checked={!!x.favorite} onChange={(ev) => set({ favorite: ev.currentTarget.checked })} /> Favorito</label>
        </fieldset>
      )}
      <div class="acciones">
        <button type="submit" class="btn btn-primario" disabled={!x.name.trim()}>Guardar</button>
        <button type="button" class="btn" onClick={cerrar}>Cancelar</button>
        {existe && <button type="button" class="btn btn-texto" onClick={() => { borrar('equipo', x.id); cerrar(); }}>Borrar</button>}
      </div>
    </form>
  );
}

function Sorteos() {
  return (
    <section class="proximamente">
      <h1>Sorteos y premios</h1>
      <p class="sello">Próximamente</p>
      <p>Aquí vas a ver los sorteos del mes, las bases y tus participaciones. Los premios que se entreguen aparecen en la campanita de la portada.</p>
    </section>
  );
}

function Cuenta() {
  const s = useSignal(sesion)!;
  const [vinculando, setVinculando] = useState(false);
  return (
    <section>
      <h1>Cuenta</h1>
      <dl class="datos-cuenta">
        <dt>Correo</dt><dd>{s.email}</dd>
        <dt>Ingreso</dt><dd>{s.metodo === 'google' ? 'Con Google' : 'Con correo y contraseña'}</dd>
        <dt>Google</dt><dd>{s.googleVinculado ? `Vinculada (${s.googleVinculado})` : 'Sin vincular'}</dd>
      </dl>
      {!s.googleVinculado && (
        <div class="tarjeta-form">
          <h2>Vincular tu cuenta de Google</h2>
          <p>Si creaste la cuenta con un correo de prueba, puedes vincular tu Google y entrar con él desde ahora, en la app y en la web, sin perder lo que guardaste.</p>
          <p class="tenue">Para vincular hay que tener la sesión abierta aquí y además confirmar con Google; así nadie puede unir una cuenta que no es suya.</p>
          {vinculando ? (
            <div class="acciones">
              <button type="button" class="btn btn-primario" onClick={() => { vincularGoogle('demo.google@gmail.com'); setVinculando(false); }}>Confirmar con Google (demo)</button>
              <button type="button" class="btn" onClick={() => setVinculando(false)}>Cancelar</button>
            </div>
          ) : (
            <button type="button" class="btn btn-google" onClick={() => setVinculando(true)}>Vincular con Google</button>
          )}
        </div>
      )}
      <div class="acciones">
        <button type="button" class="btn" onClick={() => { salir(); location.hash = ''; }}>Cerrar sesión</button>
      </div>
    </section>
  );
}
