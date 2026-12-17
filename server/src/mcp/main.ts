// Servidor MCP (Streamable HTTP) de SOLO LECTURA para auditar el LXC desde claude.ai como conector custom.
// Proceso aparte de la API Fastify, usuario propio sin privilegios. Ver docs/mcp.md.
import express, { type NextFunction, type Request, type Response } from 'express';
import { ipKeyGenerator, rateLimit } from 'express-rate-limit';
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { StreamableHTTPServerTransport } from '@modelcontextprotocol/sdk/server/streamableHttp.js';
import { authorizationHandler } from '@modelcontextprotocol/sdk/server/auth/handlers/authorize.js';
import { tokenHandler } from '@modelcontextprotocol/sdk/server/auth/handlers/token.js';
import { clientRegistrationHandler } from '@modelcontextprotocol/sdk/server/auth/handlers/register.js';
import { revocationHandler } from '@modelcontextprotocol/sdk/server/auth/handlers/revoke.js';
import { createOAuthMetadata } from '@modelcontextprotocol/sdk/server/auth/router.js';
import { cargarConfig } from './config.js';
import { log, Proveedor, SCOPE } from './provider.js';
import { registrarHerramientas } from './tools.js';
import { registrarShell } from './shell.js';

const cfg = cargarConfig();
const pub = cfg.publicUrl;
const recurso = new URL('/mcp', pub);
const prmUrl = new URL('/.well-known/oauth-protected-resource/mcp', pub).href;
const proveedor = new Proveedor(cfg);

const app = express();
app.disable('x-powered-by');
app.set('etag', false);

// IP real: el borde (Cloudflare + Caddy) la deja en cf-connecting-ip; el origen solo es alcanzable desde el borde.
const claveIp = (req: Request) => ipKeyGenerator(String(req.headers['cf-connecting-ip'] ?? req.socket.remoteAddress ?? 'x'));
const limite = (porMinuto: number) =>
  rateLimit({ windowMs: 60_000, limit: porMinuto, standardHeaders: 'draft-7', legacyHeaders: false, keyGenerator: claveIp, validate: false, message: { error: 'too_many_requests' } });

// Cabeceras de seguridad y validación del Host (contra DNS rebinding).
app.use((req, res, next) => {
  res.set({ 'X-Content-Type-Options': 'nosniff', 'Cache-Control': 'no-store', 'Referrer-Policy': 'no-referrer' });
  if (!cfg.hostsAllow.includes(String(req.headers.host ?? '').toLowerCase())) return void res.status(403).end();
  next();
});

// Registro de cada petición HTTP: método, ruta SIN query (el code/state de OAuth viaja en la query), estado, tiempo.
app.use((req, res, next) => {
  const t0 = Date.now();
  res.on('finish', () => log('http', { m: req.method, p: req.path.slice(0, 80), s: res.statusCode, ms: Date.now() - t0 }));
  next();
});

// ---- Descubrimiento
const metadata = createOAuthMetadata({ provider: proveedor, issuerUrl: pub, scopesSupported: [SCOPE] });
// Los endpoints viven bajo /mcp/oauth/ para que el borde solo enrute /mcp* y /.well-known/oauth-*.
metadata.authorization_endpoint = new URL('/mcp/oauth/authorize', pub).href;
metadata.token_endpoint = new URL('/mcp/oauth/token', pub).href;
metadata.registration_endpoint = new URL('/mcp/oauth/register', pub).href;
metadata.revocation_endpoint = new URL('/mcp/oauth/revoke', pub).href;
const prm = { resource: recurso.href, authorization_servers: [pub.href.replace(/\/$/, '')], scopes_supported: [SCOPE], bearer_methods_supported: ['header'], resource_name: 'APK-pesca (administración)' };
const publico = (res: Response) => res.set({ 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'public, max-age=300' });
app.get('/.well-known/oauth-authorization-server', limite(60), (_req, res) => void publico(res).json(metadata));
app.get(['/.well-known/oauth-protected-resource', '/.well-known/oauth-protected-resource/mcp'], limite(60), (_req, res) => void publico(res).json(prm));

// ---- Endpoints OAuth (SDK oficial)
const oauth = express.Router();
oauth.use('/authorize', authorizationHandler({ provider: proveedor, rateLimit: { windowMs: 60_000, limit: 20, keyGenerator: claveIp, validate: false } }));
oauth.use('/token', tokenHandler({ provider: proveedor, rateLimit: { windowMs: 60_000, limit: 30, keyGenerator: claveIp, validate: false } }));
oauth.use('/register', clientRegistrationHandler({ clientsStore: proveedor.clientsStore, clientSecretExpirySeconds: 0, rateLimit: { windowMs: 3600_000, limit: 10, keyGenerator: claveIp, validate: false } }));
oauth.use('/revoke', revocationHandler({ provider: proveedor, rateLimit: { windowMs: 60_000, limit: 30, keyGenerator: claveIp, validate: false } }));
oauth.post('/espera', limite(90), express.urlencoded({ extended: false, limit: '2kb' }), (req, res) => void proveedor.esperar(req, res));
app.use('/mcp/oauth', oauth);

// ---- /mcp: exige token; sin token válido, 401 sin cuerpo ni detalle (solo la cabecera que pide el protocolo para descubrir)
const exigirToken = (req: Request, res: Response, next: NextFunction) => {
  const m = /^Bearer ([A-Za-z0-9_\-.~+/]+=*)$/.exec(String(req.headers.authorization ?? ''));
  const negar = () => void res.status(401).set('WWW-Authenticate', `Bearer resource_metadata="${prmUrl}"`).end();
  if (!m) return negar();
  proveedor.verifyAccessToken(m[1]).then(
    (info) => {
      (req as any).authInfo = info;
      next();
    },
    negar,
  );
};

app.post('/mcp', limite(120), exigirToken, express.json({ limit: '100kb' }), async (req, res) => {
  const clientId = String((req as any).authInfo?.clientId ?? '').slice(0, 40);
  const server = new McpServer({ name: 'apk-pesca-admin', version: '2.0.0' });
  registrarHerramientas(server, cfg, (tool, datos, ms, ok) => {
    // Solo se registran parámetros cortos y no sensibles (servicio, lineas, ruta, desde, bytes).
    const { servicio, lineas, ruta, desde, bytes, comando, codigo } = datos as Record<string, unknown>;
    log('tool', { tool, clientId, servicio, lineas, ruta: typeof ruta === 'string' ? ruta.slice(0, 120) : undefined, desde, bytes, comando: typeof comando === 'string' ? comando.slice(0, 300) : undefined, codigo, ms, ok });
  });
  registrarShell(server, cfg.shellSocket, clientId, (tool, datos, ms, ok) => {
    const { comando, codigo } = datos as Record<string, unknown>;
    log('tool', { tool, clientId, comando, codigo, ms, ok });
  });
  const transport = new StreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true });
  res.on('close', () => {
    void transport.close();
    void server.close();
  });
  try {
    await server.connect(transport);
    await transport.handleRequest(req, res, req.body);
  } catch (e) {
    log('error_mcp', { error: (e as Error).message.slice(0, 120) });
    if (!res.headersSent) res.status(500).json({ jsonrpc: '2.0', error: { code: -32603, message: 'Internal error' }, id: null });
  }
});
// Modo sin estado: no hay stream GET ni sesiones que cerrar.
app.all('/mcp', exigirToken, (_req, res) => void res.status(405).set('Allow', 'POST').end());

app.use((_req, res) => void res.status(404).end());
app.use((e: Error, _req: Request, res: Response, _next: NextFunction) => {
  log('error', { error: e.message.slice(0, 120) });
  if (!res.headersSent) res.status(500).end();
});

app.listen(cfg.port, cfg.host, () => log('inicio', { host: cfg.host, port: cfg.port, publico: pub.host }));
