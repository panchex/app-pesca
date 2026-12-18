// Estructura de la web: cabecera (ingreso arriba a la izquierda, campanita, tema), portada y panel.
// Rutas por #nombre: sin # la portada; #panel, #mapa, #spots, #capturas, #equipos, #sorteos, #cuenta el panel.
import { useEffect, useState } from 'preact/hooks';
import { Campanita } from './bell';
import { Hero } from './hero';
import { Ingreso } from './login';
import { MapaPublico } from './publicmap';
import { Panel, type Seccion } from './dashboard';
import { sesion } from './store';
import { useSignal } from './signal';
import { NOMBRE, REPO } from './config';

const SECCIONES_PANEL: Seccion[] = ['panel', 'mapa', 'spots', 'capturas', 'equipos', 'sorteos', 'cuenta'];
const leerHash = () => location.hash.replace(/^#/, '');

export function App() {
  const s = useSignal(sesion);
  const [hash, setHash] = useState(leerHash());
  const [ingreso, setIngreso] = useState(false);
  useEffect(() => {
    const f = () => setHash(leerHash());
    addEventListener('hashchange', f);
    return () => removeEventListener('hashchange', f);
  }, []);

  const ir = (h: string) => {
    if (h) location.hash = h;
    else history.replaceState(null, '', location.pathname + location.search);
    setHash(h);
    scrollTo({ top: 0 });
  };
  const enPanel = SECCIONES_PANEL.includes(hash as Seccion);
  if (enPanel && !s) queueMicrotask(() => ir(''));

  return (
    <>
      <header class="cabecera">
        <div class="cabecera-izq">
          {s ? (
            <button type="button" class="btn btn-cuenta" onClick={() => ir('cuenta')} aria-label="Tu cuenta">
              <span class="avatar" aria-hidden="true">{s.nombre.slice(0, 1).toUpperCase()}</span>
              <span class="solo-ancho">{s.nombre}</span>
            </button>
          ) : (
            <button type="button" class="btn btn-ingresar" onClick={() => setIngreso(true)}>Ingresar</button>
          )}
          <a href="#" class="marca" onClick={(e) => { e.preventDefault(); ir(''); }}>
            <Logo /> <span>{NOMBRE}</span>
          </a>
        </div>
        <div class="cabecera-der">
          {s && !enPanel && <button type="button" class="btn btn-texto" onClick={() => ir('panel')}>Mi panel</button>}
          <Campanita />
          <BotonTema />
        </div>
      </header>
      {enPanel && s ? <Panel seccion={hash as Seccion} ir={ir} /> : <Portada abrirIngreso={() => setIngreso(true)} irPanel={() => ir('panel')} conSesion={!!s} />}
      {ingreso && <Ingreso cerrar={() => setIngreso(false)} alEntrar={() => { setIngreso(false); ir('panel'); }} />}
    </>
  );
}

function Portada({ abrirIngreso, irPanel, conSesion }: { abrirIngreso: () => void; irPanel: () => void; conSesion: boolean }) {
  return (
    <main>
      <section class="hero">
        <Hero />
        <div class="hero-texto">
          <h1>Marea, viento y luna para pescar en Chile</h1>
          <p>Guarda tus spots y capturas, revisa el pronóstico del lugar y la normativa vigente. Gratis y sin anuncios.</p>
          <div class="acciones">
            {conSesion
              ? <button type="button" class="btn btn-primario" onClick={irPanel}>Ir a mi panel</button>
              : <button type="button" class="btn btn-primario" onClick={abrirIngreso}>Crear cuenta</button>}
            <a class="btn btn-claro" href="#spots-publicos" onClick={(e) => { e.preventDefault(); document.getElementById('spots-publicos')?.scrollIntoView({ behavior: 'smooth' }); }}>Ver el mapa</a>
          </div>
        </div>
      </section>

      <section id="spots-publicos" class="banda">
        <div class="contenido">
          <h2>Spots públicos de Chile</h2>
          <p class="entrada">Lugares de pesca públicos, para que sepas por dónde partir. Tus propios spots siempre quedan privados.</p>
          <MapaPublico registrarse={conSesion ? irPanel : abrirIngreso} />
        </div>
      </section>

      <section class="banda banda-color">
        <div class="contenido">
          <h2>Lo que trae la app</h2>
          <ul class="rasgos">
            {RASGOS.map(([t, d]) => <li><strong>{t}</strong><span>{d}</span></li>)}
          </ul>
        </div>
      </section>

      <section class="banda">
        <div class="contenido premios">
          <div>
            <h2>Premios a la mejor pesca</h2>
            <p class="entrada">Cada mes se premia la mejor pesca entre quienes participan. Los premios entregados se anuncian en la campanita de arriba: solo el pez, nunca el pescador ni el lugar.</p>
            <p class="sello">Sorteos: próximamente</p>
          </div>
          <TruchaDibujo />
        </div>
      </section>

      <footer class="pie">
        <div class="contenido">
          <p>{NOMBRE}. Software libre con licencia MIT, sin anuncios ni analítica. <a href={REPO}>Código fuente</a>.</p>
          <p class="tenue">Mapas © colaboradores de OpenStreetMap (ODbL), vía OpenFreeMap. Clima de Open-Meteo.</p>
        </div>
      </footer>
    </main>
  );
}

const RASGOS: [string, string][] = [
  ['Marea del spot', 'Altura, fuerza y la curva del día, calculada en el teléfono.'],
  ['Viento y oleaje', 'Pronóstico por hora para el lugar donde vas.'],
  ['Luna y sol', 'Fase, salida y puesta para planificar la jornada.'],
  ['Spots privados', 'Tus lugares quedan en tu teléfono; nadie más los ve.'],
  ['Capturas', 'Foto sin ubicación, especie, medidas y el equipo que usaste.'],
  ['Normativa', 'Vedas y límites por región, con aviso cuando están por vencer.'],
  ['Mapas sin señal', 'Descarga tu región o provincia antes de salir.'],
  ['Equipos', 'Cañas, carretes, líneas y señuelos, con tus conjuntos favoritos.'],
];

function BotonTema() {
  const [tema, setTema] = useState<string | undefined>(document.documentElement.dataset.tema);
  const sistemaNoche = matchMedia('(prefers-color-scheme: dark)').matches;
  const noche = tema ? tema === 'noche' : sistemaNoche;
  const cambiar = () => {
    const nuevo = noche ? 'dia' : 'noche';
    document.documentElement.dataset.tema = nuevo;
    try { localStorage.setItem('pesca.tema', nuevo); } catch { /* sin almacenamiento */ }
    setTema(nuevo);
  };
  return (
    <button type="button" class="btn-icono" onClick={cambiar} aria-label={noche ? 'Cambiar a tema de día' : 'Cambiar a tema de noche'} title={noche ? 'Día' : 'Noche'}>
      {noche ? (
        <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><circle cx="12" cy="12" r="5" fill="currentColor" /><g stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M12 2v2M12 20v2M2 12h2M20 12h2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" /></g></svg>
      ) : (
        <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><path d="M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5Z" fill="currentColor" /></svg>
      )}
    </button>
  );
}

function Logo() {
  return (
    <svg viewBox="0 0 32 32" width="28" height="28" aria-hidden="true">
      <circle cx="16" cy="16" r="15" fill="var(--acento)" />
      <path d="M6 17q5-7 12-4 3 1 5 3l3-3q-1 4 0 7l-3-2q-3 3-7 3-6 0-10-4z" fill="#fff" />
      <circle cx="10" cy="16" r="1.2" fill="var(--acento)" />
    </svg>
  );
}

function TruchaDibujo() {
  return (
    <svg class="trucha-premio" viewBox="-60 -50 200 110" role="img" aria-label="Trucha con una medalla">
      <path d="M-36 4 Q-10 -26 40 -16 Q70 -10 84 4 L110 -14 Q104 4 112 26 L84 12 Q60 30 20 30 Q-20 28 -36 4Z" fill="var(--lago-1)" />
      <circle cx="-18" cy="0" r="3.4" fill="var(--fondo)" />
      <g transform="translate(40 -36)">
        <path d="M-8 -14 L0 2 L8 -14Z" fill="var(--acento-2)" />
        <circle r="12" fill="var(--acento)" />
        <path d="M0 -6 l2 4 4.5.6-3.3 3.1.8 4.5L0 4l-4 2.2.8-4.5L-6.5-1.4-2-2z" fill="#fff" />
      </g>
    </svg>
  );
}
