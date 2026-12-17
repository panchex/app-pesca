// Servidor de autorización OAuth 2.1 para el conector MCP. El protocolo (PKCE, registro dinámico,
// validación de redirect_uri, límites de tasa) lo hace el SDK oficial; aquí solo está el "provider":
// el inicio de sesión se delega en Google (google-auth-library) y solo entra la cuenta fijada en la config.
import { randomBytes } from 'node:crypto';
import { chmodSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import type { Request, Response } from 'express';
import { CodeChallengeMethod, OAuth2Client } from 'google-auth-library';
import type { OAuthRegisteredClientsStore } from '@modelcontextprotocol/sdk/server/auth/clients.js';
import type { AuthorizationParams, OAuthServerProvider } from '@modelcontextprotocol/sdk/server/auth/provider.js';
import type { AuthInfo } from '@modelcontextprotocol/sdk/server/auth/types.js';
import type { OAuthClientInformationFull, OAuthTokens } from '@modelcontextprotocol/sdk/shared/auth.js';
import { InvalidGrantError, InvalidRequestError } from '@modelcontextprotocol/sdk/server/auth/errors.js';
import type { McpConfig } from './config.js';
import { Almacen, nuevoToken } from './store.js';

export const SCOPE = 'mcp:read';

interface Pendiente {
  clientId: string;
  redirectUri: string;
  codeChallenge: string;
  state?: string;
  resource?: string;
  scopes: string[];
  nonce: string;
  googleVerifier: string;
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

export class Proveedor implements OAuthServerProvider {
  private pendientes = new Map<string, Pendiente>();
  private codigos = new Map<string, Codigo>();
  private google: OAuth2Client;
  readonly almacen: Almacen;

  constructor(private cfg: McpConfig) {
    this.almacen = new Almacen(cfg.stateDir);
    this.google = new OAuth2Client({
      clientId: cfg.googleClientId,
      clientSecret: cfg.googleClientSecret,
      redirectUri: new URL('/mcp/oauth/google/callback', cfg.publicUrl).href,
    });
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
  }

  async authorize(client: OAuthClientInformationFull, params: AuthorizationParams, res: Response): Promise<void> {
    this.limpiar();
    if (this.pendientes.size >= 200) throw new InvalidRequestError('demasiadas solicitudes en curso');
    const id = nuevoToken(24);
    const nonce = nuevoToken(16);
    const { codeVerifier, codeChallenge } = await this.google.generateCodeVerifierAsync();
    this.pendientes.set(id, {
      clientId: client.client_id,
      redirectUri: params.redirectUri,
      codeChallenge: params.codeChallenge,
      state: params.state,
      resource: params.resource?.href,
      scopes: params.scopes?.length ? params.scopes : [SCOPE],
      nonce,
      googleVerifier: codeVerifier,
      expira: Date.now() + 10 * 60_000,
    });
    const url = new URL(
      this.google.generateAuthUrl({
        scope: ['openid', 'email'],
        state: id,
        code_challenge: codeChallenge,
        code_challenge_method: CodeChallengeMethod.S256,
        prompt: 'select_account',
        login_hint: this.cfg.allowedEmail,
      }),
    );
    url.searchParams.set('nonce', nonce);
    res.redirect(302, url.href);
  }

  /** Vuelta desde Google: valida el ID token y que sea exactamente la cuenta autorizada. */
  async callbackGoogle(req: Request, res: Response): Promise<void> {
    res.set('Cache-Control', 'no-store');
    const denegar = (motivo: string, extra: Record<string, unknown> = {}) => {
      log('login_denegado', { motivo, ...extra });
      res.status(403).type('text/plain').send('No autorizado');
    };
    this.limpiar();
    const state = typeof req.query.state === 'string' ? req.query.state : '';
    const code = typeof req.query.code === 'string' ? req.query.code : '';
    const p = this.pendientes.get(state);
    if (!p || !code) return denegar('estado_invalido');
    this.pendientes.delete(state); // un solo uso
    try {
      const { tokens } = await this.google.getToken({ code, codeVerifier: p.googleVerifier });
      if (!tokens.id_token) return denegar('sin_id_token');
      const ticket = await this.google.verifyIdToken({ idToken: tokens.id_token, audience: this.cfg.googleClientId });
      const d = ticket.getPayload();
      if (!d || d.nonce !== p.nonce) return denegar('nonce');
      if (d.email_verified !== true) return denegar('email_no_verificado');
      const email = (d.email ?? '').toLowerCase();
      if (!this.cfg.allowedSub) {
        // Modo de fijación: no se acepta a nadie. Se anota el sub para que el dueño lo verifique y lo fije en la config.
        writeFileSync(join(this.cfg.stateDir, 'ultimo-intento.json'), JSON.stringify({ sub: d.sub, email, verificado: true, t: new Date().toISOString() }), { mode: 0o600 });
        chmodSync(join(this.cfg.stateDir, 'ultimo-intento.json'), 0o600);
        return denegar('sub_sin_fijar', { sub: d.sub });
      }
      if (d.sub !== this.cfg.allowedSub || email !== this.cfg.allowedEmail) return denegar('cuenta_no_autorizada');
      const codigo = nuevoToken(32);
      this.codigos.set(codigo, { clientId: p.clientId, redirectUri: p.redirectUri, codeChallenge: p.codeChallenge, resource: p.resource, scopes: p.scopes, expira: Date.now() + 5 * 60_000 });
      log('login_ok', { clientId: p.clientId });
      const dest = new URL(p.redirectUri);
      dest.searchParams.set('code', codigo);
      if (p.state) dest.searchParams.set('state', p.state);
      res.redirect(302, dest.href);
    } catch (e) {
      denegar('error_google', { error: (e as Error).message.slice(0, 120) });
    }
  }

  async challengeForAuthorizationCode(_client: OAuthClientInformationFull, authorizationCode: string): Promise<string> {
    const c = this.codigos.get(authorizationCode);
    if (!c || c.expira < Date.now()) throw new InvalidGrantError('código inválido');
    return c.codeChallenge;
  }

  async exchangeAuthorizationCode(client: OAuthClientInformationFull, authorizationCode: string, _v?: string, redirectUri?: string): Promise<OAuthTokens> {
    const c = this.codigos.get(authorizationCode);
    this.codigos.delete(authorizationCode); // un solo uso, también si falla lo demás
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

export const aleatorio = (n: number) => randomBytes(n).toString('hex');
