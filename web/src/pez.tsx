// Ilustraciones genéricas de peces para la ficha pública. Son dibujos, no fotos ni retratos fieles de una especie.
export type VariantePez = 'pintado' | 'plateado' | 'robusto';

const PALETA: Record<VariantePez, { lomo: string; vientre: string; banda: string; linea: string }> = {
  pintado: { lomo: '#556b3a', vientre: '#f1ece0', banda: '#e6866f', linea: '#33401f' },
  plateado: { lomo: '#3f6f86', vientre: '#eef3f5', banda: '#b9cfd8', linea: '#28495a' },
  robusto: { lomo: '#7a6a45', vientre: '#efe6cf', banda: '#c9a66b', linea: '#4d4129' },
};

/** Cuerpo de cada variante, mirando a la izquierda (boca en x≈10). */
const CUERPO: Record<VariantePez, string> = {
  pintado: 'M10 50 Q40 22 96 28 Q130 32 148 48 L176 30 Q170 50 178 72 L148 56 Q124 72 80 72 Q36 70 10 50Z',
  plateado: 'M8 50 Q44 34 104 36 Q138 38 154 48 L180 34 Q174 50 180 66 L154 54 Q132 62 100 63 Q44 64 8 50Z',
  robusto: 'M12 52 Q30 14 92 18 Q132 22 148 46 L174 26 Q166 50 174 76 L148 58 Q130 84 86 84 Q36 82 12 52Z',
};

export function PezIlustrado({ variante, titulo }: { variante: VariantePez; titulo: string }) {
  const c = PALETA[variante];
  const id = `g-${variante}`;
  return (
    <svg class="pez-ilustrado" viewBox="0 0 190 100" role="img" aria-label={titulo}>
      <defs>
        <linearGradient id={id} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stop-color={c.lomo} />
          <stop offset=".5" stop-color={c.banda} />
          <stop offset="1" stop-color={c.vientre} />
        </linearGradient>
      </defs>
      <ellipse cx="96" cy="92" rx="70" ry="5" class="pez-sombra" />
      {/* aletas */}
      <path d={variante === 'robusto' ? 'M70 22 Q92 0 120 24Z' : 'M76 31 Q96 14 116 33Z'} fill={c.lomo} opacity=".85" />
      <path d="M84 70 Q94 86 106 70Z" fill={c.lomo} opacity=".7" />
      <path d={CUERPO[variante]} fill={`url(#${id})`} stroke={c.linea} stroke-width="2" />
      <path d="M44 40 Q50 52 44 64" fill="none" stroke={c.linea} stroke-width="1.6" opacity=".7" />
      <path d="M52 52 Q60 58 68 54" fill={c.lomo} opacity=".6" />
      <circle cx="28" cy="45" r="4" fill="#1d1d1d" />
      <circle cx="29.3" cy="43.7" r="1.2" fill="#fff" />
      {variante === 'pintado' &&
        [[70, 38], [86, 34], [100, 40], [114, 36], [126, 44], [92, 50], [110, 52], [136, 50]].map(([x, y]) => <circle cx={x} cy={y} r="2.4" fill={c.linea} />)}
      {variante === 'plateado' && <path d="M40 50 H150" stroke="#ffffff" stroke-width="2" opacity=".7" />}
      {variante === 'robusto' && <path d="M48 52 Q100 44 146 52" fill="none" stroke={c.linea} stroke-width="1.4" opacity=".6" />}
    </svg>
  );
}

export const VARIANTES: VariantePez[] = ['pintado', 'plateado', 'robusto'];
