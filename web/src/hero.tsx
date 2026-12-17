// Ilustración de portada: un pescador viejo en la roca del lago saca una trucha grande.
// Escena en SVG con los colores del tema (día o noche). La animación respeta prefers-reduced-motion.
import { useEffect, useRef } from 'preact/hooks';

const CICLO = 8000; // ms
const MANO = { x: 262, y: 318 };
const AGUA_Y = 432;
const FLOTE = { x: 600, y: AGUA_Y };
const SALTO_X = 70; // cuánto avanza el pez hacia la orilla durante el salto
const ESCALA_PEZ = 0.85;

/** Posición del pez y de la punta de la caña según el instante del ciclo (0..1). */
function pose(f: number) {
  // 0-0.4 calma, 0.4-0.48 pica, 0.48-0.72 salto, 0.72-1 vuelve al agua
  const calma = f < 0.4;
  const pica = f >= 0.4 && f < 0.48;
  const salto = f >= 0.48 && f < 0.72;
  let pez = { x: FLOTE.x, y: AGUA_Y + 40, rot: 0, visible: false };
  let tension = 0; // 0 caña recta, 1 muy doblada
  if (pica) tension = (f - 0.4) / 0.08;
  if (salto) {
    const s = (f - 0.48) / 0.24; // 0..1
    pez = { x: FLOTE.x - SALTO_X * s, y: AGUA_Y - 170 * 4 * s * (1 - s) + 10, rot: -35 + 80 * s, visible: true };
    tension = 1;
  }
  if (!calma && !pica && !salto) tension = Math.max(0, 1 - (f - 0.72) / 0.12);
  const bob = calma ? Math.sin(f * 40) * 3 : 0;
  const punta = { x: 440 + 30 * tension, y: 165 + 80 * tension };
  const fin = pez.visible ? { x: pez.x - 34 * ESCALA_PEZ, y: pez.y + 4 } : { x: FLOTE.x - SALTO_X * (f >= 0.72 ? 1 - (f - 0.72) / 0.28 : 0), y: AGUA_Y + bob };
  return { pez, punta, fin, tension, splash: f >= 0.7 && f < 0.85 ? (f - 0.7) / 0.15 : f >= 0.46 && f < 0.56 ? (f - 0.46) / 0.1 : -1 };
}

export function Hero() {
  const ref = useRef<SVGSVGElement>(null);
  useEffect(() => {
    const svg = ref.current!;
    const cana = svg.querySelector<SVGPathElement>('#cana')!;
    const sedal = svg.querySelector<SVGPathElement>('#sedal')!;
    const pez = svg.querySelector<SVGGElement>('#pez')!;
    const flote = svg.querySelector<SVGGElement>('#flote')!;
    const ondas = svg.querySelectorAll<SVGEllipseElement>('.onda');
    const pintar = (f: number) => {
      const p = pose(f);
      const ctrl = { x: (MANO.x + p.punta.x) / 2 + 30 * p.tension, y: (MANO.y + p.punta.y) / 2 - 60 + 40 * p.tension };
      cana.setAttribute('d', `M${MANO.x},${MANO.y} Q${ctrl.x},${ctrl.y} ${p.punta.x},${p.punta.y}`);
      const sag = p.pez.visible ? 0 : 50;
      sedal.setAttribute('d', `M${p.punta.x},${p.punta.y} Q${(p.punta.x + p.fin.x) / 2},${(p.punta.y + p.fin.y) / 2 + sag} ${p.fin.x},${p.fin.y}`);
      pez.setAttribute('transform', `translate(${p.pez.x} ${p.pez.y}) rotate(${p.pez.rot}) scale(${ESCALA_PEZ})`);
      pez.style.opacity = p.pez.visible ? '1' : '0';
      flote.setAttribute('transform', `translate(${p.fin.x} ${p.fin.y})`);
      flote.style.opacity = p.pez.visible ? '0' : '1';
      ondas.forEach((o, i) => {
        const s = p.splash - i * 0.15;
        o.style.opacity = s >= 0 && s <= 1 ? String(1 - s) : '0';
        o.setAttribute('rx', String(20 + 70 * Math.max(0, s)));
        o.setAttribute('ry', String(5 + 14 * Math.max(0, s)));
        o.setAttribute('cx', String(p.pez.visible || p.splash >= 0 ? FLOTE.x - (f > 0.6 ? SALTO_X : 10) : FLOTE.x));
      });
    };
    if (matchMedia('(prefers-reduced-motion: reduce)').matches) {
      pintar(0.6);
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
      aria-label="Un pescador viejo, de barba blanca y sombrero, saca una trucha grande desde una roca en un lago con volcanes al fondo">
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
        <ellipse class="onda" cx={FLOTE.x} cy={AGUA_Y + 2} rx="20" ry="5" />
        <ellipse class="onda" cx={FLOTE.x} cy={AGUA_Y + 2} rx="20" ry="5" />
      </g>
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
      <path id="cana" stroke="var(--cana)" stroke-width="5" stroke-linecap="round" fill="none" />
      <path id="sedal" stroke="var(--sedal)" stroke-width="1.6" fill="none" />
      <g id="flote">
        <circle r="7" fill="#ff5a1f" />
        <rect x="-7" y="-1" width="14" height="3" fill="#fff" />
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
