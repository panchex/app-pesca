import { fmtTime } from '../../modules/time';

/** Curva de las próximas horas en SVG simple (sin librerías). */
export function TideChart({ points }: { points: { time: Date; heightShownM: number }[] }) {
  if (points.length < 2) return null;
  const W = 320;
  const H = 90;
  const hs = points.map((p) => p.heightShownM);
  const min = Math.min(...hs);
  const max = Math.max(...hs);
  const span = max - min || 1;
  const x = (i: number) => (i / (points.length - 1)) * W;
  const y = (h: number) => H - 8 - ((h - min) / span) * (H - 16);
  const d = points.map((p, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)},${y(p.heightShownM).toFixed(1)}`).join(' ');
  return (
    <svg className="tidechart" viewBox={`0 0 ${W} ${H + 14}`} role="img" aria-label="curva de marea">
      <path d={d} fill="none" stroke="currentColor" strokeWidth="2" />
      <text x="0" y={H + 12} fontSize="10" fill="currentColor">{fmtTime(points[0].time)}</text>
      <text x={W} y={H + 12} fontSize="10" textAnchor="end" fill="currentColor">{fmtTime(points[points.length - 1].time)}</text>
      <text x={W} y="10" fontSize="10" textAnchor="end" fill="currentColor">{max.toFixed(1)} m</text>
      <text x={W} y={H - 2} fontSize="10" textAnchor="end" fill="currentColor">{min.toFixed(1)} m</text>
    </svg>
  );
}
