/** Tarjeta compartible (RF-9). Se genera al compartir y NO lleva ubicación. */
import { CONFIG } from '../config/appConfig';
import type { Catch, Lure } from '../db/types';
import { t } from '../i18n';
import { compassPoint } from './weather/service';
import { getSpecies } from './species';
import { fmtDateTime } from './time';

export interface CardLine {
  label: string;
  value: string;
}

/** Datos de la tarjeta. Por diseño no incluye spot, coordenadas ni nombre del lugar. */
export function cardLines(c: Catch, lure?: Lure): CardLine[] {
  const lines: CardLine[] = [];
  const sp = getSpecies(c.speciesId);
  if (sp) lines.push({ label: t('share.especie'), value: sp.commonName });
  else if (c.speciesOtherText) lines.push({ label: t('share.especie'), value: c.speciesOtherText });
  if (c.lengthCm) lines.push({ label: t('share.talla'), value: `${c.lengthCm} cm` });
  if (c.weightKg) lines.push({ label: t('share.peso'), value: `${c.weightKg} kg` });
  lines.push({ label: t('share.hora'), value: fmtDateTime(c.time) });
  const e = c.environment;
  if (e?.tide) lines.push({ label: t('share.marea'), value: `${t(`marea.fase.${e.tide.trend}`)} · ${e.tide.heightM.toFixed(1)} m` });
  if (e?.wind) lines.push({ label: t('share.viento'), value: `${Math.round(e.wind.speedKmh)} km/h ${compassPoint(e.wind.directionDeg)}` });
  if (e?.moon) lines.push({ label: t('share.luna'), value: `${t(`moon.${e.moon.phaseName}`)} (${Math.round(e.moon.illuminationPct)}%)` });
  if (lure) lines.push({ label: t('share.senuelo'), value: lure.name });
  return lines;
}

/** Dibuja la tarjeta bajo la foto. Devuelve un PNG sin metadatos. Solo en navegador. */
export async function renderCard(photo: Blob | null, lines: CardLine[], withData: boolean): Promise<Blob> {
  const W = 1080;
  let img: ImageBitmap | null = null;
  if (photo) img = await createImageBitmap(photo);
  const photoH = img ? Math.round((img.height / img.width) * W) : 0;
  const dataH = withData ? 60 + lines.length * 56 : 0;
  const H = photoH + dataH + 56;
  const cv = document.createElement('canvas');
  cv.width = W;
  cv.height = H;
  const g = cv.getContext('2d')!;
  g.fillStyle = '#0b1620';
  g.fillRect(0, 0, W, H);
  if (img) g.drawImage(img, 0, 0, W, photoH);
  if (withData) {
    g.font = '36px system-ui, sans-serif';
    lines.forEach((l, i) => {
      const y = photoH + 70 + i * 56;
      g.fillStyle = '#8fb3c4';
      g.fillText(l.label, 48, y);
      g.fillStyle = '#e8f1f5';
      g.fillText(l.value, 360, y);
    });
  }
  g.font = '28px system-ui, sans-serif';
  g.fillStyle = '#3fb6d9';
  g.fillText(CONFIG.share.watermark, W - 48 - g.measureText(CONFIG.share.watermark).width, H - 20);
  return new Promise((res, rej) => cv.toBlob((b) => (b ? res(b) : rej(new Error('no se pudo generar la tarjeta'))), 'image/png'));
}

/** Comparte con el menú del sistema (Capacitor Share en APK, Web Share en navegador). */
export async function shareFile(blob: Blob, filename: string, title: string): Promise<'compartido' | 'descargado'> {
  const file = new File([blob], filename, { type: blob.type });
  const nav = navigator as Navigator & { canShare?: (d: unknown) => boolean };
  if (nav.canShare?.({ files: [file] })) {
    await nav.share({ files: [file], title });
    return 'compartido';
  }
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 5000);
  return 'descargado';
}
