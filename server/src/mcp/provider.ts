// Servidor de autorización OAuth 2.1 para el conector MCP. El protocolo (PKCE, registro dinámico,
// validación de redirect_uri, límites de tasa) lo hace el SDK oficial; aquí solo está el "provider".
// La pantalla de autorización pide UNA clave larga generada en el servidor (se guarda solo su hash scrypt).
import { scryptSync, timingSafeEqual } from 'node:crypto';
import type { Request, Response } from 'express';
import type { OAuthRegisteredClientsStore } from '@modelcontextprotocol/sdk/server/auth/clients.js';
import type { AuthorizationParams, OAuthServerProvider } from '@modelcontextprotocol/sdk/server/auth/provider.js';
import type { AuthInfo } from '@modelcontextprotocol/sdk/server/auth/types.js';
import type { OAuthClientInformationFull, OAuthTokens } from '@modelcontextprotocol/sdk/shared/auth.js';
import { InvalidGrantError, InvalidRequestError } from '@modelcontextprotocol/sdk/server/auth/errors.js';
import type { McpConfig } from './config.js';
import { Almacen, nuevoToken } from './store.js';

export const SCOPE = 'mcp:read';

const VENTANA_IP_MS = 15 * 60_000;
const MAX_FALLOS_IP = 5; // por IP en 15 min
const VENTANA_GLOBAL_MS = 60 * 60_000;
const MAX_FALLOS_GLOBAL = 20; // en total en 1 h (frena ataques repartidos entre muchas IP)
const MAX_INTENTOS_POR_SOLICITUD = 5;

interface Pendiente {
  clientId: string;
  redirectUri: string;
  codeChallenge: string;
  state?: string;
  resource?: string;
  scopes: string[];
  intentos: number;
  expira: number;
}
interface Codigo {
  clientId: string;
  redirectUri: string;
  codeChallenge: string;
  resource?: string;
  scopes: string[];
  expira: number;
}

export function log(evt: string, datos: Record<string, unknown> = {}) {
  // Nunca recibe tokens, claves, códigos ni cabeceras: solo metadatos.
  console.log(JSON.stringify({ t: new Date().toISOString(), evt, ...datos }));
}

const esc = (s: string) => s.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);

function pagina(id: string, mensaje = ''): string {
  return `<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>APK-pesca: acceso de solo lectura</title>
<style>body{font:16px system-ui,sans-serif;max-width:26rem;margin:12vh auto;padding:0 1rem;color:#111}input,button{font:inherit;width:100%;box-sizing:border-box;padding:.6rem;margin-top:.6rem}.m{color:#b00020}</style></head>
<body><h1>APK-pesca</h1><p>Un conector de Claude pide acceso de <b>solo lectura</b> a este servidor. Ingresa la clave de acceso.</p>
${mensaje ? `<p class="m">${esc(mensaje)}</p>` : ''}
<form method="post" action="/mcp/oauth/login" autocomplete="off"><input type="hidden" name="id" value="${esc(id)}">
<input type="password" name="clave" placeholder="Clave de acceso" autocomplete="off" autofocus required maxlength="200"><button type="submit">Autorizar</button></form></body></html>`;
}

/** Formato: scrypt:N:r:p:saltBase64url:hashBase64url (lo genera infra/mcp-config.sh clave). */
export function verificarClave(clave: string, guardado: string): boolean {
  const [alg, n, r, p, salt, hash] = guardado.split(':');
  if (alg !== 'scrypt' || !salt || !hash) return false;
  try {
    const esperado = Buffer.from(hash, 'base64url');
    const N = Number(n), R = Number(r), P = Number(p);
    const obtenido = scryptSync(clave, Buffer.from(salt, 'base64url'), esperado.length, { N, r: R, p: P, maxmem: 128 * N * R * 2 });
    return obtenido.length === esperado.length && timingSafeEqual(obtenido, esperado);
  } catch {
    return false;
  }
}

export class Proveedor implements OAuthServerProvider {
  private pendientes = new Map<string, Pendiente>();
  private codigos = new Map<string, Codigo>();
  private enCanje = new Map<string, Codigo>(); // códigos cuya verificación PKCE está en curso: si falla, quedan quemados
  private fallosIp = new Map<string, number[]>();
  private fallosGlobal: number[] = [];
  readonly almacen: Almacen;

  constructor(private cfg: McpConfig) {
    this.almacen = new Almacen(cfg.stateDir);
  }

  get clientsStore(): OAuthRegisteredClientsStore {
    const cfg = this.cfg;
    const almacen = this.almacen;
    return {
      getClient: (id) => almacen.obtenerCliente(id),
      registerClient: (c) => {
        // Solo clientes cuyo redirect_uri sea exactamente uno de los permitidos (claude.ai / claude.com).
        const uris = (c.redirect_uris ?? []).map((u) => String(u));
        if (!uris.length || !uris.every((u) => cfg.redirectAllow.includes(u))) throw new InvalidRequestError('redirect_uri no permitido');
        const cliente = { ...c, client_id: `mcp_${nuevoToken(16)}`, client_id_issued_at: Math.floor(Date.now() / 1000) } as OAuthClientInformationFull;
        almacen.guardarCliente(cliente);
        log('cliente_registrado', { clientId: cliente.client_id, nombre: String(c.client_name ?? '').slice(0, 60) });
        return cliente;
      },
    };
  }

  private limpiar() {
    const ahora = Date.now();
    for (const [k, v] of this.pendientes) if (v.expira < ahora) this.pendientes.delete(k);
    for (const [k, v] of this.codigos) if (v.expira < ahora) this.codigos.delete(k);
    for (const [k, v] of this.enCanje) if (v.expira < ahora) this.enCanje.delete(k);
    this.fallosGlobal = this.fallosGlobal.filter((t) => t > ahora - VENTANA_GLOBAL_MS);
    for (const [k, v] of this.fallosIp) {
      const vivos = v.filter((t) => t > ahora - VENTANA_IP_MS);
      if (vivos.length) this.fallosIp.set(k, vivos);
      else this.fallosIp.delete(k);
    }
  }

  /** Segundos de bloqueo que quedan para esta IP (0 = libre). */
  private bloqueo(ip: string): number {
    const ahora = Date.now();
    const f = this.fallosIp.get(ip) ?? [];
    if (f.length >= MAX_FALLOS_IP) return Math.ceil((f[f.length - MAX_FALLOS_IP] + VENTANA_IP_MS - ahora) / 1000);
    if (this.fallosGlobal.length >= MAX_FALLOS_GLOBAL) return Math.ceil((this.fallosGlobal[this.fallosGlobal.length - MAX_FALLOS_GLOBAL] + VENTANA_GLOBAL_MS - ahora) / 1000);
    return 0;
  }
  private fallo(ip: string) {
    const t = Date.now();
    this.fallosIp.set(ip, [...(this.fallosIp.get(ip) ?? []), t]);
    this.fallosGlobal.push(t);
  }

  async authorize(client: OAuthClientInformationFull, params: AuthorizationParams, res: Response): Promise<void> {
    this.limpiar();
    if (this.pendientes.size >= 200) throw new InvalidRequestError('demasiadas solicitudes en curso');
    const id = nuevoToken(24);
    this.pendientes.set(id, {
      clientId: client.client_id,
      redirectUri: params.redirectUri,
      codeChallenge: params.codeChallenge,
      state: params.state,
      resource: params.resource?.href,
      scopes: params.scopes?.length ? params.scopes : [SCOPE],
      intentos: 0,
      expira: Date.now() + 10 * 60_000,
    });
    this.cabecerasPagina(res);
    res.status(200).type('html').send(pagina(id));
  }

  private cabecerasPagina(res: Response) {
    res.set({
      'Cache-Control': 'no-store',
      'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; form-action 'self' https://claude.ai https://claude.com; frame-ancestors 'none'; base-uri 'none'",
      'X-Frame-Options': 'DENY',
    });
  }

  /** POST de la pantalla de autorización: comprueba la clave y, si es correcta, devuelve el código al cliente. */
  async login(req: Request, res: Response, ip: string): Promise<void> {
    this.cabecerasPagina(res);
    this.limpiar();
    const espera = this.bloqueo(ip);
    if (espera > 0) {
      log('login_bloqueado', { ip, esperaS: espera });
      res.status(429).set('Retry-After', String(espera)).type('html').send(pagina('', 'Demasiados intentos. Espera unos minutos.').replace(/<form[\s\S]*<\/form>/, ''));
      return;
    }
    const id = typeof req.body?.id === 'string' ? req.body.id : '';
    const clave = typeof req.body?.clave === 'string' ? req.body.clave : '';
    const p = this.pendientes.get(id);
    if (!p) {
      res.status(400).type('text/plain').send('Solicitud vencida. Vuelve a iniciar la conexión desde Claude.');
      return;
    }
    if (!this.cfg.passwordHash) {
      log('login_sin_clave_configurada');
      res.status(503).type('text/plain').send('Acceso no configurado en el servidor.');
      return;
    }
    if (!clave || !verificarClave(clave, this.cfg.passwordHash)) {
      this.fallo(ip);
      p.intentos++;
      log('login_fallido', { ip, intentosSolicitud: p.intentos });
      if (p.intentos >= MAX_INTENTOS_POR_SOLICITUD) {
        this.pendientes.delete(id);
        res.status(400).type('text/plain').send('Demasiados intentos en esta solicitud. Vuelve a iniciar la conexión desde Claude.');
        return;
      }
      res.status(401).type('html').send(pagina(id, 'Clave incorrecta.'));
      return;
    }
    this.pendientes.delete(id); // un solo uso
    this.fallosIp.delete(ip);
    const codigo = nuevoToken(32);
    this.codigos.set(codigo, { clientId: p.clientId, redirectUri: p.redirectUri, codeChallenge: p.codeChallenge, resource: p.resource, scopes: p.scopes, expira: Date.now() + 5 * 60_000 });
    log('login_ok', { ip, clientId: p.clientId });
    const dest = new URL(p.redirectUri);
    dest.searchParams.set('code', codigo);
    if (p.state) dest.searchParams.set('state', p.state);
    res.redirect(302, dest.href);
  }

  async challengeForAuthorizationCode(_client: OAuthClientInformationFull, authorizationCode: string): Promise<string> {
    const c = this.codigos.get(authorizationCode);
    if (!c || c.expira < Date.now()) throw new InvalidGrantError('código inválido');
    // El SDK verifica PKCE justo después de esto y recién entonces canjea. Se saca el código del mapa ahora:
    // si el verifier es incorrecto nadie lo canjea y el código queda inutilizable (un solo intento).
    this.codigos.delete(authorizationCode);
    this.enCanje.set(authorizationCode, { ...c, expira: Date.now() + 60_000 });
    return c.codeChallenge;
  }

  async exchangeAuthorizationCode(client: OAuthClientInformationFull, authorizationCode: string, _v?: string, redirectUri?: string): Promise<OAuthTokens> {
    const c = this.enCanje.get(authorizationCode);
    this.enCanje.delete(authorizationCode); // un solo uso, también si falla lo demás
    if (!c || c.expira < Date.now() || c.clientId !== client.client_id) throw new InvalidGrantError('código inválido');
    if (redirectUri && redirectUri !== c.redirectUri) throw new InvalidGrantError('redirect_uri distinto');
    return this.paraCliente(client.client_id, c.scopes, c.resource);
  }

  async exchangeRefreshToken(client: OAuthClientInformationFull, refreshToken: string): Promise<OAuthTokens> {
    const r = this.almacen.consumirRefresh(refreshToken);
    if (!r || r.clientId !== client.client_id) throw new InvalidGrantError('refresh token inválido');
    return this.paraCliente(client.client_id, r.scopes, r.resource);
  }

  private paraCliente(clientId: string, scopes: string[], resource?: string): OAuthTokens {
    const t = this.almacen.emitir(clientId, scopes, resource, this.cfg.accessTtl, this.cfg.refreshTtl);
    return { access_token: t.access, token_type: 'Bearer', expires_in: t.expiresIn, refresh_token: t.refresh, scope: scopes.join(' ') };
  }

  async verifyAccessToken(token: string): Promise<AuthInfo> {
    const r = this.almacen.verificarAcceso(token);
    if (!r) throw new Error('token inválido');
    return { token, clientId: r.clientId, scopes: r.scopes, expiresAt: r.expiresAt, resource: r.resource ? new URL(r.resource) : undefined };
  }

  async revokeToken(client: OAuthClientInformationFull, request: { token: string }): Promise<void> {
    this.almacen.revocar(request.token, client.client_id);
  }
}
