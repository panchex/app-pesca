// Sirve la web (web/dist) en la raíz del dominio desde la API, porque el borde ya manda a :8080 todo lo que
// no es /mapas, /updates, /datos, /mareas ni /mcp. Las rutas /api siguen igual: son más específicas.
// Si web/dist no existe (aún no se construyó), no registra nada y la API funciona como antes.
import { existsSync } from 'node:fs';
import { join, resolve } from 'node:path';
import type { FastifyInstance } from 'fastify';
import fastifyStatic from '@fastify/static';

// La misma política que web/vite.config.ts, más frame-ancestors (que en <meta> no sirve).
const CSP = [
  "default-src 'self'",
  "script-src 'self'",
  "style-src 'self'",
  "img-src 'self' data: blob: https://tiles.openfreemap.org",
  "font-src 'self'",
  "connect-src 'self' https://tiles.openfreemap.org",
  "worker-src 'self' blob:",
  "child-src blob:",
  "object-src 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "frame-ancestors 'none'",
].join('; ');

export async function registrarWeb(app: FastifyInstance) {
  const dist = resolve(process.env.WEB_DIST ?? join(process.cwd(), '..', 'web', 'dist'));
  if (!existsSync(join(dist, 'index.html'))) {
    app.log.warn(`web: no hay ${dist}/index.html, no se sirve la web`);
    return;
  }
  await app.register(async (web) => {
    web.addHook('onSend', async (req, reply) => {
      reply.header('Content-Security-Policy', CSP);
      reply.header('X-Content-Type-Options', 'nosniff');
      reply.header('Permissions-Policy', 'camera=(), microphone=(), geolocation=()');
      reply.header('Cache-Control', req.url.startsWith('/assets/') ? 'public, max-age=31536000, immutable' : 'no-cache');
    });
    await web.register(fastifyStatic, {
      root: dist,
      prefix: '/',
      wildcard: false, // registra solo los archivos que existen: no tapa /api ni el 404 de la API
      index: 'index.html',
      cacheControl: false,
      list: false,
      dotfiles: 'deny',
    });
  });
  app.log.info(`web: sirviendo ${dist}`);
}
