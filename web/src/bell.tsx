// Campanita de avisos públicos, visible sin iniciar sesión. Titila si hay avisos que esta persona no ha visto.
import { useEffect, useRef, useState } from 'preact/hooks';
import { avisosPublicos } from './data';
import type { Fuente, PublicNotice } from './types';

const K_VISTO = 'pesca.avisos.visto';
const fechaLarga = (iso: string) =>
  new Date(`${iso}T12:00:00`).toLocaleDateString('es-CL', { day: 'numeric', month: 'long', year: 'numeric' });

export function Campanita() {
  const [fuente, setFuente] = useState<Fuente<PublicNotice[]> | null>(null);
  const [abierta, setAbierta] = useState(false);
  const [visto, setVisto] = useState(() => {
    try {
      return localStorage.getItem(K_VISTO) ?? '';
    } catch {
      return '';
    }
  });
  const caja = useRef<HTMLDivElement>(null);

  useEffect(() => {
    avisosPublicos().then(setFuente);
  }, []);
  useEffect(() => {
    if (!abierta) return;
    const fuera = (e: Event) => caja.current && !caja.current.contains(e.target as Node) && setAbierta(false);
    const esc = (e: KeyboardEvent) => e.key === 'Escape' && setAbierta(false);
    document.addEventListener('pointerdown', fuera);
    document.addEventListener('keydown', esc);
    return () => {
      document.removeEventListener('pointerdown', fuera);
      document.removeEventListener('keydown', esc);
    };
  }, [abierta]);

  const avisos = fuente?.datos ?? [];
  const nuevos = avisos.filter((a) => a.fecha > visto).length;

  const alternar = () => {
    const abrir = !abierta;
    setAbierta(abrir);
    if (abrir && avisos[0]) {
      setVisto(avisos[0].fecha);
      try {
        localStorage.setItem(K_VISTO, avisos[0].fecha);
      } catch {
        /* sin almacenamiento */
      }
    }
  };

  return (
    <div class="campanita" ref={caja}>
      <button type="button" class={`btn-icono${nuevos ? ' titila' : ''}`} onClick={alternar}
        aria-expanded={abierta} aria-label={nuevos ? `Avisos: ${nuevos} nuevos` : 'Avisos'}>
        <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true">
          <path d="M12 3a6 6 0 0 0-6 6v3.6L4.4 16a1 1 0 0 0 .9 1.4h13.4a1 1 0 0 0 .9-1.4L18 12.6V9a6 6 0 0 0-6-6Zm0 19a2.6 2.6 0 0 0 2.5-2h-5a2.6 2.6 0 0 0 2.5 2Z" fill="currentColor" />
        </svg>
        {nuevos > 0 && <span class="burbuja">{nuevos}</span>}
      </button>
      {abierta && (
        <div class="avisos" role="dialog" aria-label="Avisos">
          <h3>Avisos</h3>
          {fuente?.origen === 'ejemplo' && <p class="ejemplo">Avisos de ejemplo, no reales.</p>}
          {avisos.length === 0 && <p class="tenue">Aún no hay avisos.</p>}
          <ul>
            {avisos.map((a) => (
              <li class={`aviso aviso-${a.tipo}`}>
                <span class="aviso-icono" aria-hidden="true">{a.tipo === 'premio' ? '★' : '•'}</span>
                <div>
                  <strong>{a.titulo}</strong>
                  {a.detalle && <p>{a.detalle}</p>}
                  <time dateTime={a.fecha}>{fechaLarga(a.fecha)}</time>
                </div>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
