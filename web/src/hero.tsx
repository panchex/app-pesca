// Portada: animación "Pesca en el sur de Chile" (pesca-chilena-v7, aportada por el dueño).
// El marcado es contenido propio del repo (sin datos de usuarios), por eso se inserta tal cual.
// El día/noche sigue el tema de la web; respeta prefers-reduced-motion y trae botón de pausa.
import { useEffect } from 'preact/hooks';
import escena from './escena/escena.html?raw';
import { iniciarEscena } from './escena/escena.js';
import './escena/escena.css';

const noche = () => {
  const t = document.documentElement.dataset.tema;
  return t === 'noche' || (t !== 'dia' && matchMedia('(prefers-color-scheme: dark)').matches);
};

function alCambiarTema(f: () => void) {
  const obs = new MutationObserver(f);
  obs.observe(document.documentElement, { attributes: true, attributeFilter: ['data-tema'] });
  const mq = matchMedia('(prefers-color-scheme: dark)');
  mq.addEventListener('change', f);
  return () => {
    obs.disconnect();
    mq.removeEventListener('change', f);
  };
}

export function Hero() {
  useEffect(() => iniciarEscena({ esNoche: noche, alCambiarTema }), []);
  return <div class="hero-escena" dangerouslySetInnerHTML={{ __html: escena }} />;
}
