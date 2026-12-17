// Servidor de autorización OAuth 2.1 para el conector MCP. El protocolo (PKCE, registro dinámico,
// validación de redirect_uri, límites de tasa) lo hace el SDK oficial; aquí solo está el "provider".
// La autorización NO usa clave: la pantalla muestra un código corto y espera a que el dueño lo apruebe por comando
// en el servidor (infra/mcp-config.sh aprobar). Ver aprobaciones.ts.
import { createHash } from 'node:crypto';
import type { Request, Response } from 'express';
import type { OAuthRegisteredClientsStore } from '@modelcontextprotocol/sdk/server/auth/clients.js';
import type { AuthorizationParams, OAuthServerProvider } from '@modelcontextprotocol/sdk/server/auth/provider.js';
import type { AuthInfo } from '@modelcontextprotocol/sdk/server/auth/types.js';
import type { OAuthClientInformationFull, OAuthTokens } from '@modelcontextprotocol/sdk/shared/auth.js';
import { InvalidGrantError, InvalidRequestError } from '@modelcontextprotocol/sdk/server/auth/errors.js';
import type { McpConfig } from './config.js';
import { Aprobaciones, mostrarCodigo, sanear } from './aprobaciones.js';
import { Almacen, nuevoToken } from './store.js';

export const SCOPE = 'mcp:read';

const VENTANA_IP_MS = 10 * 60_000;
const MAX_SOLICITUDES_IP = 5; // solicitudes de autorización por IP en 10 min

interface Pendiente {
  codigo: string;
  clientId: string;
  redirectUri: string;
  codeChallenge: string;
  state?: string;
  resource?: string;
  scopes: string[];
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
  // Nunca recibe tokens, códigos ni cabeceras: solo metadatos.
  console.log(JSON.stringify({ t: new Date().toISOString(), evt, ...datos }));
}

/** IP real: el borde (Cloudflare + Caddy) la deja en cf-connecting-ip; el origen solo es alcanzable desde el borde. */
export const ipDe = (req: Request) => String(req.headers['cf-connecting-ip'] ?? req.socket.remoteAddress ?? 'x').slice(0, 64);

const esc = (s: string) => s.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);

// Único script de la pantalla (CSP por hash): consulta cada 2,5 s si el dueño ya aprobó y, si sí, sigue a claude.ai.
const SCRIPT = `(function(){var f=document.getElementById('f');var m=document.getElementById('m');
function t(){fetch('/mcp/oauth/espera',{method:'POST',credentials:'omit',headers:{'Content-Type':'application/x-www-form-urlencoded','Accept':'application/json'},body:'id='+encodeURIComponent(f.elements.id.value)})
.then(function(r){return r.json()}).then(function(j){if(j.estado==='ok'){location.replace(j.redirect);return}
if(j.estado==='vencida'){m.textContent='La solicitud venció. Vuelve a conectar desde Claude.';f.style.display='none';return}setTimeout(t,2500)}).catch(function(){setTimeout(t,2500)})}
setTimeout(t,2500)})();`;
const HASH_SCRIPT = createHash('sha256').update(SCRIPT).digest('base64');

function pagina(id: string, codigo: string, mensaje = ''): string {
  return `<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>APK-pesca: acceso de solo lectura</title>
<style>body{font:16px system-ui,sans-serif;max-width:26rem;margin:12vh auto;padding:0 1rem;color:#111}.c{font:700 2.4rem ui-monospace,monospace;letter-spacing:.2em;text-align:center;margin:1.2rem 0;padding:.6rem;border:2px solid #111;border-radius:.4rem}button{font:inherit;width:100%;box-sizing:border-box;padding:.6rem;margin-top:.6rem}.m{color:#b00020}small{color:#555}</style></head>
<body><h1>APK-pesca</h1><p>Un conector de Claude pide acceso de <b>solo lectura</b> a este servidor. Para autorizarlo, aprueba este código <b>en el servidor</b> (comando <code>aprobar</code>); no hay clave que escribir aquí.</p>
<div class="c">${esc(mostrarCodigo(codigo))}</div>
<p id="m" class="m">${esc(mensaje)}</p>
<form id="f" method="post" action="/mcp/oauth/espera"><input type="hidden" name="id" value="${esc(id)}"><button type="submit">Ya lo aprobé, continuar</button></form>
<p><small>Esta pantalla avanza sola al aprobarse. La solicitud vence a los 10 minutos.</small></p>
<script>${SCRIPT}</script></body></html>`;
}
const paginaSimple = (msg: string) => `<!doctype html><html lang="es"><meta charset="utf-8"><body style="font:16px system-ui,sans-serif;max-width:26rem;margin:12vh auto;padding:0 1rem"><h1>APK-pesca</h1><p>${esc(msg)}</p></body></html>`;

export class Proveedor implements OAuthServerProvider {
  private pendientes = new Map<string, Pendiente>();
  private codigos = new Map<string, Codigo>();
  private enCanje = new Map<string, Codigo>(); // códigos cuya verificación PKCE está en curso: si falla, quedan quemados
  private porIp = new Map<string, number[]>();
  readonly almacen: Almacen;
  readonly aprobaciones: Aprobaciones;

  constructor(private cfg: McpConfig) {
    this.almacen = new Almacen(cfg.stateDir);
    this.aprobaciones = new Aprobaciones(cfg.stateDir);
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
        log('cliente_registrado', { clientId: cliente.client_id, nombre: sanear(c.client_name, 60) });
        return cliente;
      },
    };
  }

  private limpiar() {
    const ahora = Date.now();
    for (const [k, v] of this.pendientes) if (v.expira < ahora) this.pendientes.delete(k);
    for (const [k, v] of this.codigos) if (v.expira < ahora) this.codigos.delete(k);
    for (const [k, v] of this.enCanje) if (v.expira < ahora) this.enCanje.delete(k);
    for (const [k, v] of this.porIp) {
      const vivos = v.filter((t) => t > ahora - VENTANA_IP_MS);
      if (vivos.length) this.porIp.set(k, vivos);
      else this.porIp.delete(k);
    }
  }

  private cabecerasPagina(res: Response) {
    res.set({
      'Cache-Control': 'no-store',
      'Content-Security-Policy': `default-src 'none'; style-src 'unsafe-inline'; script-src 'sha256-${HASH_SCRIPT}'; connect-src 'self'; form-action 'self' https://claude.ai https://claude.com; frame-ancestors 'none'; base-uri 'none'`,
      'X-Frame-Options': 'DENY',
    });
  }

  /** El conector pide autorización: se crea una solicitud pendiente y se muestra su código. */
  async authorize(client: OAuthClientInformationFull, params: AuthorizationParams, res: Response): Promise<void> {
    this.limpiar();
    this.cabecerasPagina(res);
    const ip = ipDe(res.req);
    const recientes = this.porIp.get(ip) ?? [];
    if (recientes.length >= MAX_SOLICITUDES_IP) {
      log('solicitud_limitada', { ip });
      res.status(429).set('Retry-After', '600').type('html').send(paginaSimple('Demasiadas solicitudes. Espera unos minutos.'));
      return;
    }
    this.porIp.set(ip, [...recientes, Date.now()]);
    const meta = this.aprobaciones.crear({ cliente: client.client_name ?? '', clientId: client.client_id, ip });
    // Si Aprobaciones descartó solicitudes antiguas por exceso (máx. 3), sus pantallas quedan vencidas al consultar.
    const vigentes = new Set(this.aprobaciones.listar().map((m) => m.codigo));
    for (const [k, v] of this.pendientes) if (!vigentes.has(v.codigo)) this.pendientes.delete(k);
    const id = nuevoToken(24);
    this.pendientes.set(id, {
      codigo: meta.codigo,
      clientId: client.client_id,
      redirectUri: params.redirectUri,
      codeChallenge: params.codeChallenge,
      state: params.state,
      resource: params.resource?.href,
      scopes: params.scopes?.length ? params.scopes : [SCOPE],
      expira: meta.expira,
    });
    log('solicitud_creada', { ip, clientId: client.client_id });
    res.status(200).type('html').send(pagina(id, meta.codigo));
  }

  /** La pantalla consulta si ya se aprobó. Con aprobación: emite el código OAuth (un solo uso) y devuelve el destino. */
  async esperar(req: Request, res: Response): Promise<void> {
    this.cabecerasPagina(res);
    this.limpiar();
    const json = String(req.headers.accept ?? '').includes('application/json');
    const id = typeof req.body?.id === 'string' ? req.body.id.slice(0, 100) : '';
    const p = this.pendientes.get(id);
    const vigente = p && p.expira > Date.now() && this.aprobaciones.listar().some((m) => m.codigo === p.codigo);
    if (!p || !vigente) {
      if (p) this.pendientes.delete(id);
      if (json) res.status(200).json({ estado: 'vencida' });
      else res.status(400).type('html').send(paginaSimple('Solicitud vencida o rechazada. Vuelve a iniciar la conexión desde Claude.'));
      return;
    }
    if (!this.aprobaciones.estaAprobada(p.codigo)) {
      if (json) res.status(200).json({ estado: 'pendiente' });
      else res.status(200).type('html').send(pagina(id, p.codigo, 'Todavía no está aprobada.'));
      return;
    }
    this.pendientes.delete(id); // un solo uso
    this.aprobaciones.consumir(p.codigo);
    const codigo = nuevoToken(32);
    this.codigos.set(codigo, { clientId: p.clientId, redirectUri: p.redirectUri, codeChallenge: p.codeChallenge, resource: p.resource, scopes: p.scopes, expira: Date.now() + 5 * 60_000 });
    log('solicitud_aprobada', { clientId: p.clientId });
    const dest = new URL(p.redirectUri);
    dest.searchParams.set('code', codigo);
    if (p.state) dest.searchParams.set('state', p.state);
    if (json) res.status(200).json({ estado: 'ok', redirect: dest.href });
    else res.redirect(302, dest.href);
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

