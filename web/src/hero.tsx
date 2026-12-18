// Ilustración de portada: un pescador viejo en la roca del lago lanza, recoge el señuelo, pica una trucha grande,
// la pelea (salta una vez) y la saca. Escena en SVG con los colores del tema (día o noche).
// Respeta prefers-reduced-motion: en ese caso queda quieta en el salto del pez.
import { useEffect, useRef } from 'preact/hooks';

const CICLO = 15000; // ms
const MANO = { x: 262, y: 318 };
const LARGO_CANA = 240;
const AGUA_Y = 432;
const CAE_X = 900; // donde cae el señuelo
const HONDO = AGUA_Y + 24; // profundidad a la que se recoge
const ESCALA_PEZ = 0.85;
const BOCA = { x: -36, y: 4 }; // boca de la trucha en su dibujo (mirando a la izquierda)

type P = { x: number; y: number };
const tramo = (f: number, a: number, b: number) => Math.min(1, Math.max(0, (f - a) / (b - a)));
const suave = (s: number) => s * s * (3 - 2 * s);
const entre = (a: number, b: number, s: number) => a + (b - a) * s;
const rad = (g: number) => (g * Math.PI) / 180;

/** Ángulo de la caña (grados sobre la horizontal) y cuánto se dobla (0..1). */
function cana(f: number) {
  if (f < 0.05) return { ang: entre(40, 112, suave(tramo(f, 0, 0.05))), doblez: 0.1 };
  if (f < 0.085) return { ang: entre(112, 22, tramo(f, 0.05, 0.085) ** 2), doblez: 0.2 };
  if (f < 0.2) return { ang: 22, doblez: 0.05 };
  if (f < 0.5) return { ang: entre(22, 35, tramo(f, 0.2, 0.5)) + 3 * Math.sin(f * 260), doblez: 0.12 };
  if (f < 0.53) return { ang: entre(35, 62, suave(tramo(f, 0.5, 0.53))), doblez: entre(0.12, 1, tramo(f, 0.5, 0.53)) };
  if (f < 0.86) return { ang: 62 + 8 * Math.sin(f * 90), doblez: 0.78 + 0.2 * Math.sin(f * 120) };
  if (f < 0.93) return { ang: entre(62, 78, suave(tramo(f, 0.86, 0.93))), doblez: 0.6 };
  return { ang: entre(78, 40, suave(tramo(f, 0.93, 1))), doblez: entre(0.6, 0.1, tramo(f, 0.93, 0.97)) };
}

const puntaRecta = (ang: number): P => ({ x: MANO.x + LARGO_CANA * Math.cos(rad(ang)), y: MANO.y - LARGO_CANA * Math.sin(rad(ang)) });

/** Boca del pez, su giro y si se ve. Antes de aparecer devuelve visible=false. */
function pez(f: number): { boca: P; rot: number; visible: number } {
  if (f < 0.34 || f >= 0.99) return { boca: { x: 0, y: 0 }, rot: 0, visible: 0 };
  if (f < 0.5) {
    const k = suave(tramo(f, 0.34, 0.5));
    const s = senuelo(f);
    return { boca: { x: s.x + 40 + 110 * (1 - k), y: s.y + 10 + 50 * (1 - k) }, rot: -6 * (1 - k), visible: k };
  }
  if (f < 0.53) {
    const s = senuelo(0.5), k = suave(tramo(f, 0.5, 0.53));
    return { boca: { x: s.x + 40 * (1 - k), y: s.y + 10 * (1 - k) }, rot: 0, visible: 1 };
  }
  if (f < 0.86) {
    const s = tramo(f, 0.53, 0.86);
    const base = { x: entre(senuelo(0.5).x, 430, s) + 55 * Math.sin(s * Math.PI * 5), y: HONDO + 18 + 14 * Math.sin(s * Math.PI * 7) };
    const salto = tramo(f, 0.66, 0.74);
    if (salto > 0 && salto < 1) return { boca: { x: base.x - 40 * salto, y: base.y - 200 * 4 * salto * (1 - salto) }, rot: entre(-40, 45, salto), visible: 1 };
    return { boca: base, rot: 12 * Math.sin(f * 150), visible: 1 };
  }
  // la saca: de la pelea a colgar bajo la punta, boca arriba
  const desde = pez(0.859).boca;
  const k = suave(tramo(f, 0.86, 0.93));
  const punta = puntaDoblada(f, null);
  const colgado = { x: punta.x, y: punta.y + 22 };
  const fade = f > 0.95 ? 1 - tramo(f, 0.95, 0.99) : 1;
  return { boca: { x: entre(desde.x, colgado.x, k), y: entre(desde.y, colgado.y, k) }, rot: entre(0, 90, k) + (k >= 1 ? 6 * Math.sin(f * 200) : 0), visible: fade };
}

/** Posición del señuelo hasta la picada (después va en la boca del pez). */
function senuelo(f: number): P {
  if (f < 0.085) { const t = puntaRecta(cana(f).ang); return { x: t.x, y: t.y + 14 }; }
  if (f < 0.17) {
    const a = puntaRecta(22), s = tramo(f, 0.085, 0.17);
    return { x: entre(a.x, CAE_X, s), y: entre(a.y + 14, AGUA_Y, s) - 170 * 4 * s * (1 - s) };
  }
  if (f < 0.2) return { x: CAE_X, y: entre(AGUA_Y, HONDO, tramo(f, 0.17, 0.2)) };
  const s = tramo(f, 0.2, 0.5);
  return { x: entre(CAE_X, 600, s), y: HONDO + 8 * Math.sin(s * Math.PI * 8) };
}

/** Hacia dónde tira el sedal: el señuelo o la boca del pez. */
function tiro(f: number): P {
  return f < 0.5 ? senuelo(f) : pez(f).boca;
}

/** Punta de la caña, doblada hacia donde tira el sedal. */
function puntaDoblada(f: number, hacia: P | null): P {
  const c = cana(f);
  const r = puntaRecta(c.ang);
  const h = hacia ?? { x: r.x, y: r.y + 100 };
  const dx = h.x - r.x, dy = h.y - r.y, d = Math.hypot(dx, dy) || 1;
  return { x: r.x + (dx / d) * 40 * c.doblez, y: r.y + (dy / d) * 40 * c.doblez };
}

/** Chapoteos: instante (fracción del ciclo) y dónde. */
const CHAPOTEOS = [
  { t: 0.17, x: () => CAE_X, gotas: false },
  { t: 0.505, x: () => senuelo(0.5).x, gotas: true },
  { t: 0.665, x: () => pez(0.665).boca.x + 40, gotas: true },
  { t: 0.735, x: () => pez(0.735).boca.x + 40, gotas: true },
  { t: 0.875, x: () => pez(0.875).boca.x + 30, gotas: false },
].map((c) => ({ ...c, x: c.x() }));
const DURA = 0.07;

export function Hero() {
  const ref = useRef<SVGSVGElement>(null);
  useEffect(() => {
    const svg = ref.current!;
    const q = <T extends Element>(sel: string) => svg.querySelector<T>(sel)!;
    const canaEl = q<SVGPathElement>('#cana');
    const sedal = q<SVGPathElement>('#sedal');
    const sedalAgua = q<SVGPathElement>('#sedal-agua');
    const pezEl = q<SVGGElement>('#pez');
    const senueloEl = q<SVGGElement>('#senuelo');
    const manilla = q<SVGGElement>('#manilla');
    const estela = q<SVGPathElement>('#estela');
    const pico = q<SVGGElement>('#pico');
    const ondas = svg.querySelectorAll<SVGEllipseElement>('.onda');
    const gotas = svg.querySelectorAll<SVGCircleElement>('.gota');

    const pintar = (f: number) => {
      const p = pez(f);
      const objetivo = tiro(f);
      const punta = puntaDoblada(f, objetivo);
      const c = cana(f);
      const r = puntaRecta(c.ang);
      const ctrl = { x: (MANO.x + r.x) / 2 + (punta.x - r.x) * 0.9, y: (MANO.y + r.y) / 2 + (punta.y - r.y) * 0.9 };
      canaEl.setAttribute('d', `M${MANO.x},${MANO.y} Q${ctrl.x},${ctrl.y} ${punta.x},${punta.y}`);

      // sedal: sobre el agua desde la punta hasta donde entra, y bajo el agua hasta el señuelo o la boca
      const bajoAgua = objetivo.y > AGUA_Y + 2;
      const tenso = f >= 0.5;
      if (bajoAgua) {
        const entra = { x: objetivo.x - (objetivo.y - AGUA_Y) * 0.8, y: AGUA_Y };
        const comba = tenso ? 4 : 28;
        sedal.setAttribute('d', `M${punta.x},${punta.y} Q${(punta.x + entra.x) / 2},${(punta.y + entra.y) / 2 + comba} ${entra.x},${entra.y}`);
        sedalAgua.setAttribute('d', `M${entra.x},${entra.y} L${objetivo.x},${objetivo.y}`);
        sedalAgua.style.opacity = '0.5';
      } else {
        const comba = f >= 0.085 && f < 0.17 ? 34 : tenso ? 0 : 8;
        sedal.setAttribute('d', `M${punta.x},${punta.y} Q${(punta.x + objetivo.x) / 2},${(punta.y + objetivo.y) / 2 + comba} ${objetivo.x},${objetivo.y}`);
        sedalAgua.style.opacity = '0';
      }

      // señuelo (hasta que lo muerde el pez)
      const s = senuelo(Math.min(f, 0.5));
      senueloEl.setAttribute('transform', `translate(${s.x} ${s.y}) rotate(${f < 0.17 ? -30 + 400 * f : 8 * Math.sin(f * 300)})`);
      senueloEl.style.opacity = f < 0.52 ? (s.y > AGUA_Y + 2 ? '0.75' : '1') : '0';

      // estela en la superficie mientras se recoge
      const recoge = f >= 0.2 && f < 0.5;
      estela.setAttribute('d', `M${s.x - 4},${AGUA_Y} l26,-5 M${s.x - 4},${AGUA_Y} l26,5`);
      estela.style.opacity = recoge ? String(0.35 + 0.25 * Math.sin(f * 400)) : '0';

      // pez: más tenue bajo el agua
      const rot = p.rot;
      const cos = Math.cos(rad(rot)), sin = Math.sin(rad(rot));
      const bx = BOCA.x * ESCALA_PEZ, by = BOCA.y * ESCALA_PEZ;
      const tx = p.boca.x - (bx * cos - by * sin), ty = p.boca.y - (bx * sin + by * cos);
      pezEl.setAttribute('transform', `translate(${tx} ${ty}) rotate(${rot}) scale(${ESCALA_PEZ})`);
      const hundido = p.boca.y > AGUA_Y + 8;
      pezEl.style.opacity = String(p.visible * (hundido ? 0.5 : 1));
      pezEl.classList.toggle('bajo-agua', hundido);

      // carrete: la manilla gira al recoger y al pelear
      const giro = recoge ? f * 9000 : f >= 0.53 && f < 0.86 ? f * 6000 : 0;
      manilla.setAttribute('transform', `rotate(${giro % 360} ${MANO.x + 6} ${MANO.y + 16})`);

      // "¡!" cuando pica
      pico.style.opacity = f >= 0.5 && f < 0.58 ? '1' : '0';

      // chapoteos y gotas
      const activos = CHAPOTEOS.map((ch) => ({ ...ch, s: (f - ch.t) / DURA })).filter((ch) => ch.s >= 0 && ch.s <= 1);
      ondas.forEach((o, i) => {
        const ch = activos[Math.floor(i / 2)];
        const s2 = ch ? ch.s - (i % 2) * 0.25 : -1;
        if (!ch || s2 < 0) { o.style.opacity = '0'; return; }
        o.style.opacity = String(1 - s2);
        o.setAttribute('cx', String(ch.x));
        o.setAttribute('rx', String(12 + 70 * s2));
        o.setAttribute('ry', String(4 + 12 * s2));
      });
      const conGotas = activos.find((ch) => ch.gotas);
      gotas.forEach((g, i) => {
        if (!conGotas) { g.style.opacity = '0'; return; }
        const s3 = conGotas.s, vx = (i - (gotas.length - 1) / 2) * 22;
        g.setAttribute('cx', String(conGotas.x + vx * s3));
        g.setAttribute('cy', String(AGUA_Y - (90 + 25 * (i % 2)) * 4 * s3 * (1 - s3) * 0.5 - 2));
        g.style.opacity = String(1 - s3);
      });
    };

    if (matchMedia('(prefers-reduced-motion: reduce)').matches) {
      pintar(0.7);
      return;
    }
    let raf = 0;
    const t0 = performance.now();
    const loop = (t: number) => {
      pintar(((t - t0) % CICLO) / CICLO);
      raf = requestAnimationFrame(loop);
    };
    raf = requestAnimationFrame(loop);
    return () => cancelAnimationFrame(raf);
  }, []);

  return (
    <svg ref={ref} class="hero-svg" viewBox="0 0 1200 600" preserveAspectRatio="xMidYMax slice" role="img"
      aria-label="Un pescador viejo, de barba blanca y sombrero, lanza desde una roca en un lago con volcanes al fondo, recoge el señuelo, pica una trucha grande, la pelea y la saca">
      <defs>
        <linearGradient id="g-cielo" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stop-color="var(--cielo-1)" />
          <stop offset="1" stop-color="var(--cielo-2)" />
        </linearGradient>
        <linearGradient id="g-lago" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stop-color="var(--lago-1)" />
          <stop offset="1" stop-color="var(--lago-2)" />
        </linearGradient>
        <linearGradient id="g-trucha" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stop-color="#5d6b3f" />
          <stop offset=".45" stop-color="#c9b98a" />
          <stop offset=".55" stop-color="#e6866f" />
          <stop offset="1" stop-color="#f1ece0" />
        </linearGradient>
      </defs>
      <rect width="1200" height="600" fill="url(#g-cielo)" />
      <g class="estrellas">
        {[[90, 60], [180, 130], [330, 50], [460, 110], [560, 40], [700, 90], [860, 60], [1010, 150], [1120, 70], [400, 180], [640, 170]].map(([x, y]) => (
          <circle cx={x} cy={y} r="1.8" />
        ))}
      </g>
      <circle class="astro" cx="580" cy="130" r="38" />
      {/* cordillera y volcán */}
      <path d="M0 330 L120 260 L210 300 L330 230 L450 300 L560 250 L700 310 L800 260 L1200 320 L1200 440 L0 440Z" fill="var(--cerro-2)" />
      <path d="M200 400 L400 175 Q430 150 460 175 L680 400Z" fill="var(--cerro-1)" />
      <path d="M375 205 L400 175 Q430 150 460 175 L486 205 Q468 196 452 214 Q436 198 420 216 Q404 198 375 205Z" fill="var(--nieve)" />
      <path d="M0 400 L180 360 L320 395 L470 350 L640 392 L820 365 L1000 395 L1200 370 L1200 440 L0 440Z" fill="var(--bosque)" />
      {/* lago */}
      <rect y={AGUA_Y - 4} width="1200" height={600 - AGUA_Y + 4} fill="url(#g-lago)" />
      <g class="brillos">
        <path d="M640 470h140M850 500h120M450 540h90M960 455h80M700 560h160" />
      </g>
      <g fill="none" stroke="var(--espuma)" stroke-width="3">
        {[0, 1, 2, 3].map(() => <ellipse class="onda" cx={CAE_X} cy={AGUA_Y + 2} rx="12" ry="4" style="opacity:0" />)}
      </g>
      <path id="estela" stroke="var(--espuma)" stroke-width="2" stroke-linecap="round" fill="none" style="opacity:0" />
      {/* roca */}
      <path d="M0 600 L0 360 Q60 330 140 342 Q240 330 300 372 Q350 400 360 460 L380 600Z" fill="var(--roca-1)" />
      <path d="M0 600 L0 430 Q120 400 220 430 Q300 455 320 600Z" fill="var(--roca-2)" />
      {/* pescador */}
      <g class="pescador">
        <path d="M188 356 l-8 52 h22 l6 -48z M222 356 l2 52 h22 l-4 -54z" fill="var(--pantalon)" />
        <path d="M174 404 h32 v12 h-36z M220 404 h32 v12 h-34z" fill="#2b2b2b" />
        <path d="M176 300 Q172 262 212 252 Q252 262 250 300 L254 362 H174Z" fill="var(--chaqueta)" />
        <path d="M214 270 L270 312 L262 324 L206 290Z" fill="var(--chaqueta)" />
        <circle cx={MANO.x} cy={MANO.y} r="9" fill="#e9b48f" />
        <circle cx="212" cy="232" r="22" fill="#e9b48f" />
        <path d="M192 236 Q194 274 214 280 Q234 274 234 236 Q224 250 212 248 Q200 250 192 236Z" fill="#f4f1ea" />
        <path d="M200 240 q12 -6 24 0" stroke="#f4f1ea" stroke-width="5" fill="none" />
        <circle cx="220" cy="228" r="2.4" fill="#2b2b2b" />
        <path d="M166 220 Q212 200 260 220 Q240 214 236 206 Q212 178 188 206 Q184 214 166 220Z" fill="var(--sombrero)" />
      </g>
      <g id="pico" style="opacity:0">
        <circle cx="236" cy="176" r="16" fill="var(--fondo)" stroke="var(--acento)" stroke-width="3" />
        <path d="M236 166 v12 M236 183 v2" stroke="var(--acento)" stroke-width="4" stroke-linecap="round" />
      </g>
      {/* carrete bajo la mano */}
      <circle cx={MANO.x + 6} cy={MANO.y + 16} r="9" fill="#3b3b3b" />
      <g id="manilla">
        <path d={`M${MANO.x + 6} ${MANO.y + 16} h14`} stroke="#9a9a9a" stroke-width="3" stroke-linecap="round" />
        <circle cx={MANO.x + 20} cy={MANO.y + 16} r="3" fill="#d8d8d8" />
      </g>
      <path id="cana" stroke="var(--cana)" stroke-width="5" stroke-linecap="round" fill="none" />
      <path id="sedal" stroke="var(--sedal)" stroke-width="1.6" fill="none" />
      <path id="sedal-agua" stroke="var(--sedal)" stroke-width="1.4" fill="none" style="opacity:0" />
      {/* señuelo tipo cucharita */}
      <g id="senuelo">
        <ellipse rx="9" ry="4.5" fill="#d9dde0" stroke="#7d868c" stroke-width="1.2" />
        <path d="M-9 0 h-4 M9 0 q6 0 6 5 q0 4 -4 3" stroke="#7d868c" stroke-width="1.4" fill="none" />
        <circle cx="3" r="2" fill="#ff5a1f" />
      </g>
      <g fill="var(--espuma)">
        {[0, 1, 2, 3, 4].map(() => <circle class="gota" r="3.2" cx="0" cy="0" style="opacity:0" />)}
      </g>
      {/* trucha (dibujada mirando a la izquierda, boca en -34,4) */}
      <g id="pez" style="opacity:0">
        <path d="M-36 4 Q-10 -26 40 -16 Q70 -10 84 4 L110 -14 Q104 4 112 26 L84 12 Q60 30 20 30 Q-20 28 -36 4Z" fill="url(#g-trucha)" stroke="#3f4a2a" stroke-width="2" />
        <circle cx="-18" cy="0" r="3.4" fill="#1d1d1d" />
        {[[6, -6], [20, -10], [34, -4], [48, -10], [60, -2], [14, 6], [40, 6]].map(([x, y]) => (
          <circle cx={x} cy={y} r="2.2" fill="#2f3a20" />
        ))}
      </g>
    </svg>
  );
}
