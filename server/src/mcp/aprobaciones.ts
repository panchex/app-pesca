// Solicitudes de acceso pendientes de aprobación POR COMANDO (sin clave). El servicio crea una solicitud cuando un
// conector pide autorización y muestra un código corto en la pantalla; el dueño, en una terminal del servidor, corre
// `infra/mcp-config.sh aprobar` y escribe ese código. Solo entonces el servicio emite el código OAuth.
//
// Comunicación servicio <-> CLI por archivos en <stateDir>/pendientes/ (sin carreras: nadie reescribe un archivo ajeno):
//   <CODIGO>.json  metadatos NO secretos (cliente, IP, hora), los escribe el servicio
//   <CODIGO>.ok    marca de aprobación, la crea la CLI (O_EXCL)
// Los datos sensibles de la solicitud (PKCE, redirect, id de la pantalla) viven solo en la memoria del servicio.
import { chmodSync, existsSync, mkdirSync, readFileSync, readdirSync, renameSync, unlinkSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { randomInt } from 'node:crypto';

export const TTL_MS = 10 * 60_000;
export const MAX_PENDIENTES = 3;
const ALFABETO = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // sin 0/O/1/I para que no se confundan al leerlo
const LARGO = 6;

export interface Meta {
  codigo: string;
  cliente: string; // nombre que declaró el cliente (dato no confiable: ya viene saneado)
  clientId: string;
  ip: string;
  creada: number; // ms epoch
  expira: number;
}

/** Deja un texto no confiable imprimible y corto (sin secuencias de escape de terminal ni saltos de línea). */
export const sanear = (s: unknown, max = 40) => String(s ?? '').replace(/[^\x20-\x7E]/g, '?').slice(0, max);

/** "k7m-4qp" -> "K7M4QP"; null si no tiene la forma de un código. */
export function normalizarCodigo(s: string): string | null {
  const c = s.toUpperCase().replace(/[\s-]/g, '');
  return new RegExp(`^[${ALFABETO}]{${LARGO}}$`).test(c) ? c : null;
}
export const mostrarCodigo = (c: string) => `${c.slice(0, 3)}-${c.slice(3)}`;

export class Aprobaciones {
  readonly dir: string;
  constructor(stateDir: string) {
    this.dir = join(stateDir, 'pendientes');
    mkdirSync(this.dir, { recursive: true, mode: 0o700 });
  }
  private ruta(codigo: string, ext: 'json' | 'ok') {
    return join(this.dir, `${codigo}.${ext}`);
  }
  private borrar(codigo: string) {
    for (const e of ['json', 'ok'] as const) if (existsSync(this.ruta(codigo, e))) unlinkSync(this.ruta(codigo, e));
  }

  /** Solicitudes vigentes, las más antiguas primero. Borra las vencidas. */
  listar(): Meta[] {
    const ahora = Date.now();
    const res: Meta[] = [];
    for (const f of readdirSync(this.dir)) {
      const codigo = normalizarCodigo(f.replace(/\.(json|ok)$/, ''));
      if (!codigo) continue;
      if (f.endsWith('.ok') && !existsSync(this.ruta(codigo, 'json'))) {
        this.borrar(codigo);
        continue;
      }
      if (!f.endsWith('.json')) continue;
      try {
        const m = JSON.parse(readFileSync(join(this.dir, f), 'utf8')) as Meta;
        if (m.expira < ahora) this.borrar(codigo);
        else res.push(m);
      } catch {
        this.borrar(codigo);
      }
    }
    return res.sort((a, b) => a.creada - b.creada);
  }

  /** Crea una solicitud. Si ya hay MAX_PENDIENTES, descarta las más antiguas (la solicitud nueva siempre entra). */
  crear(d: { cliente: string; clientId: string; ip: string }): Meta {
    const vivas = this.listar();
    while (vivas.length >= MAX_PENDIENTES) this.borrar(vivas.shift()!.codigo);
    let codigo = '';
    do codigo = Array.from({ length: LARGO }, () => ALFABETO[randomInt(ALFABETO.length)]).join('');
    while (existsSync(this.ruta(codigo, 'json')));
    const ahora = Date.now();
    const meta: Meta = { codigo, cliente: sanear(d.cliente), clientId: sanear(d.clientId, 60), ip: sanear(d.ip, 64), creada: ahora, expira: ahora + TTL_MS };
    const tmp = `${this.ruta(codigo, 'json')}.tmp`;
    writeFileSync(tmp, JSON.stringify(meta), { mode: 0o600 });
    renameSync(tmp, this.ruta(codigo, 'json'));
    chmodSync(this.ruta(codigo, 'json'), 0o600);
    return meta;
  }

  /** CLI: aprueba una solicitud vigente. false si no existe o ya venció. */
  aprobar(codigo: string): Meta | null {
    const m = this.listar().find((x) => x.codigo === codigo);
    if (!m) return null;
    writeFileSync(this.ruta(codigo, 'ok'), '', { mode: 0o600, flag: 'a' });
    return m;
  }
  /** CLI: rechaza (borra) una solicitud o todas. */
  rechazar(codigo?: string): number {
    const lista = this.listar().filter((m) => !codigo || m.codigo === codigo);
    for (const m of lista) this.borrar(m.codigo);
    return lista.length;
  }

  /** Servicio: ¿ya fue aprobada y sigue vigente? */
  estaAprobada(codigo: string): boolean {
    return existsSync(this.ruta(codigo, 'ok')) && existsSync(this.ruta(codigo, 'json'));
  }
  /** Servicio: consume la solicitud (un solo uso). */
  consumir(codigo: string) {
    this.borrar(codigo);
  }
}
