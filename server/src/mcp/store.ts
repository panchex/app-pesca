// Almacén en archivos del servidor MCP: clientes registrados (DCR) y tokens.
// Los tokens se guardan SOLO como hash SHA-256; el valor real nunca toca el disco ni los logs.
import { createHash, randomBytes } from 'node:crypto';
import { chmodSync, existsSync, mkdirSync, readFileSync, renameSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

export const hash = (t: string) => createHash('sha256').update(t).digest('hex');
export const nuevoToken = (bytes = 32) => randomBytes(bytes).toString('base64url');

export interface TokenRec {
  clientId: string;
  scopes: string[];
  resource?: string;
  expiresAt: number; // s epoch
  createdAt: number;
}
interface TokenFile {
  access: Record<string, TokenRec>;
  refresh: Record<string, TokenRec & { pair: string }>;
}

function escribirAtomico(ruta: string, data: unknown) {
  const tmp = `${ruta}.${process.pid}.tmp`;
  writeFileSync(tmp, JSON.stringify(data, null, 1), { mode: 0o600 });
  renameSync(tmp, ruta);
  chmodSync(ruta, 0o600);
}

export class Almacen {
  private rutaTokens: string;
  private rutaClientes: string;
  private cache: { mtime: number; data: TokenFile } | null = null;

  constructor(dir: string) {
    mkdirSync(dir, { recursive: true, mode: 0o700 });
    this.rutaTokens = join(dir, 'tokens.json');
    this.rutaClientes = join(dir, 'clients.json');
  }

  // --- tokens (se relee si el archivo cambia: así `revocar` desde la CLI surte efecto al instante)
  private tokens(): TokenFile {
    if (!existsSync(this.rutaTokens)) return { access: {}, refresh: {} };
    const m = statSync(this.rutaTokens).mtimeMs;
    if (!this.cache || this.cache.mtime !== m) this.cache = { mtime: m, data: JSON.parse(readFileSync(this.rutaTokens, 'utf8')) };
    return this.cache.data;
  }
  private guardarTokens(t: TokenFile) {
    const ahora = Math.floor(Date.now() / 1000);
    for (const k of Object.keys(t.access)) if (t.access[k].expiresAt < ahora) delete t.access[k];
    for (const k of Object.keys(t.refresh)) if (t.refresh[k].expiresAt < ahora) delete t.refresh[k];
    escribirAtomico(this.rutaTokens, t);
    this.cache = { mtime: statSync(this.rutaTokens).mtimeMs, data: t };
  }

  emitir(clientId: string, scopes: string[], resource: string | undefined, accessTtl: number, refreshTtl: number) {
    const ahora = Math.floor(Date.now() / 1000);
    const t = this.tokens();
    const access = nuevoToken();
    const refresh = nuevoToken();
    t.access[hash(access)] = { clientId, scopes, resource, expiresAt: ahora + accessTtl, createdAt: ahora };
    t.refresh[hash(refresh)] = { clientId, scopes, resource, expiresAt: ahora + refreshTtl, createdAt: ahora, pair: hash(access) };
    this.guardarTokens(t);
    return { access, refresh, expiresIn: accessTtl };
  }
  verificarAcceso(token: string): (TokenRec & { h: string }) | null {
    const h = hash(token);
    const r = this.tokens().access[h];
    if (!r || r.expiresAt < Math.floor(Date.now() / 1000)) return null;
    return { ...r, h };
  }
  /** Consume un refresh token (rotación): devuelve su registro y lo elimina junto con su access asociado. */
  consumirRefresh(token: string): TokenRec | null {
    const t = this.tokens();
    const h = hash(token);
    const r = t.refresh[h];
    if (!r || r.expiresAt < Math.floor(Date.now() / 1000)) return null;
    delete t.refresh[h];
    delete t.access[r.pair];
    this.guardarTokens(t);
    return r;
  }
  revocar(token: string, clientId: string) {
    const t = this.tokens();
    const h = hash(token);
    if (t.access[h]?.clientId === clientId) delete t.access[h];
    if (t.refresh[h]?.clientId === clientId) {
      delete t.access[t.refresh[h].pair];
      delete t.refresh[h];
    }
    this.guardarTokens(t);
  }
  revocarTodo(clientId?: string) {
    const t = this.tokens();
    for (const k of Object.keys(t.access)) if (!clientId || t.access[k].clientId === clientId) delete t.access[k];
    for (const k of Object.keys(t.refresh)) if (!clientId || t.refresh[k].clientId === clientId) delete t.refresh[k];
    this.guardarTokens(t);
  }
  resumen() {
    const t = this.tokens();
    return { accessTokens: Object.keys(t.access).length, refreshTokens: Object.keys(t.refresh).length, clientes: Object.keys(this.clientes()).length };
  }

  // --- clientes
  private clientes(): Record<string, any> {
    return existsSync(this.rutaClientes) ? JSON.parse(readFileSync(this.rutaClientes, 'utf8')) : {};
  }
  obtenerCliente(id: string) {
    return this.clientes()[id];
  }
  guardarCliente(c: any) {
    const todos = this.clientes();
    if (Object.keys(todos).length >= 100) throw new Error('demasiados clientes registrados');
    todos[c.client_id] = c;
    escribirAtomico(this.rutaClientes, todos);
  }
  borrarClientes() {
    escribirAtomico(this.rutaClientes, {});
  }
}
