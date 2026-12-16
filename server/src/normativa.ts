// Revisión diaria de las fuentes oficiales de normativa de pesca recreativa.
// Detecta enlaces nuevos o retirados en los listados (Sernapesca, Subpesca). NO interpreta ni inventa reglas:
// si hay cambios deja el informe y avisa al dueño; el borrador de datos lo prepara una persona con
// tools/regulations/ (hace falta la planilla real y su mapeo).
import { mkdir, readFile, rename, writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { stateRoot } from './datos.js';
import { avisar } from './jobs.js';

interface Fuente { id: string; nombre: string; url: string; incluir: string; habilitada: boolean }
type Snap = { fecha: string; enlaces: Record<string, string> };

const decode = (s: string) => s.replace(/&#8211;|&ndash;/g, '–').replace(/&#038;|&amp;/g, '&').replace(/&nbsp;/g, ' ').replace(/&#(\d+);/g, (_, n) => String.fromCharCode(Number(n)));

export function extraerEnlaces(html: string, base: string, incluir: RegExp): Record<string, string> {
  const out: Record<string, string> = {};
  for (const m of html.matchAll(/<a\s[^>]*href="([^"#]+)"[^>]*>([\s\S]*?)<\/a>/gi)) {
    let u: URL;
    try { u = new URL(decode(m[1]), base); } catch { continue; }
    u.search = ''; u.hash = ''; // quita ?ts= y similares: cambian sin que cambie el documento
    const url = u.toString();
    if (!incluir.test(url)) continue;
    const texto = decode(m[2].replace(/<[^>]+>/g, ' ')).replace(/\s+/g, ' ').trim();
    if (!out[url] || (!out[url] && texto)) out[url] = texto;
  }
  return out;
}

export async function revisarNormativa(): Promise<string> {
  const dir = dirname(fileURLToPath(import.meta.url));
  const fuentes: Fuente[] = JSON.parse(await readFile(join(dir, '..', 'fuentes-normativa.json'), 'utf8')).fuentes;
  const base = join(stateRoot(), 'normativa');
  await mkdir(join(base, 'cambios'), { recursive: true });
  const resumen: string[] = []; const fallas: string[] = []; let hubo = false;
  for (const f of fuentes.filter((x) => x.habilitada)) {
    try {
      const r = await fetch(f.url, { signal: AbortSignal.timeout(30_000), redirect: 'follow', headers: { 'user-agent': 'Mozilla/5.0 app-pesca-server', 'accept-language': 'es-CL' } });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      const enlaces = extraerEnlaces(await r.text(), r.url || f.url, new RegExp(f.incluir, 'i'));
      if (Object.keys(enlaces).length === 0) throw new Error('0 enlaces: la página cambió de estructura o el filtro no sirve');
      const ruta = join(base, `${f.id}.json`);
      let previo: Snap | null = null;
      try { previo = JSON.parse(await readFile(ruta, 'utf8')); } catch { /* primera vez */ }
      const snap: Snap = { fecha: new Date().toISOString(), enlaces };
      if (!previo) { resumen.push(`${f.id}: línea base (${Object.keys(enlaces).length} enlaces)`); }
      else {
        const nuevos = Object.keys(enlaces).filter((u) => !(u in previo!.enlaces));
        const quitados = Object.keys(previo.enlaces).filter((u) => !(u in enlaces));
        if (nuevos.length || quitados.length) {
          hubo = true;
          const md = `## Cambios en ${f.nombre}\n\nFuente: ${f.url}\nRevisado: ${snap.fecha}\n\n### Nuevos (${nuevos.length})\n${nuevos.map((u) => `- ${enlaces[u] || '(sin texto)'}\n  ${u}`).join('\n') || '-'}\n\n### Retirados (${quitados.length})\n${quitados.map((u) => `- ${previo!.enlaces[u]}\n  ${u}`).join('\n') || '-'}\n\nSiguiente paso: revisar el texto oficial y, si cambia temporadas, vedas, tallas, cuotas o devolución, preparar un borrador con tools/regulations/ y publicarlo con datos-cli (queda en borrador hasta tu aprobación).\n`;
          await writeFile(join(base, 'cambios', `${snap.fecha.slice(0, 10)}-${f.id}.md`), md);
          await avisar(`Normativa: cambios detectados en ${f.nombre}`, md);
          resumen.push(`${f.id}: +${nuevos.length} -${quitados.length}`);
        } else resumen.push(`${f.id}: sin cambios (${Object.keys(enlaces).length})`);
      }
      const tmp = ruta + '.tmp'; await writeFile(tmp, JSON.stringify(snap, null, 1)); await rename(tmp, ruta);
    } catch (e) { fallas.push(`${f.id}: ${(e as Error).message}`); }
  }
  if (fallas.length) throw new Error(`fuentes con error → ${fallas.join(' | ')}`);
  return resumen.join('; ') + (hubo ? ' (hay cambios: ver aviso)' : '');
}
