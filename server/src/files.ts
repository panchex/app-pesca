// Servidor de archivos estáticos: /mapas (.pmtiles) y /updates, con rangos HTTP (206).
// Sin compresión: comprimir rompe los rangos. La raíz tiene las carpetas mapas/ y updates/.
import { join } from 'node:path';
import Fastify from 'fastify';
import fastifyStatic from '@fastify/static';

const root = process.env.FILES_ROOT;
if (!root) {
  console.error('Falta FILES_ROOT');
  process.exit(1);
}

const app = Fastify({ logger: true, trustProxy: true });

// Registro de las consultas a /updates con el User-Agent: sirve para confirmar qué versión de la app preguntó.
app.addHook('onResponse', async (req, reply) => {
  if (req.url.startsWith('/updates/')) {
    req.log.info(
      { ua: req.headers['user-agent'], status: reply.statusCode, url: req.url.split('?')[0] },
      'updates',
    );
  }
});

// Caché por carpeta. /datos: los archivos versionados son inmutables; solo index.json se revalida.
const inmutable = 'public, max-age=31536000, immutable';
const carpetas: [string, (ruta: string) => string][] = [
  ['mapas', () => 'public, max-age=3600'],
  ['updates', () => 'no-cache'],
  ['mareas', () => 'public, max-age=3600'],
  ['datos', (ruta) => (ruta.endsWith('index.json') ? 'no-cache' : inmutable)],
];
for (const [name, cacheDe] of carpetas) {
  app.register(
    async (scope) => {
      await scope.register(fastifyStatic, {
        root: join(root, name),
        prefix: `/${name}/`,
        acceptRanges: true,
        index: false,
        cacheControl: false,
        list: false,
        dotfiles: 'deny',
        setHeaders: (reply, ruta) => { reply.header('Cache-Control', cacheDe(String(ruta))); },
      });
    },
    { prefix: '' },
  );
}

const port = Number(process.env.FILES_PORT ?? 8081);
const host = process.env.FILES_HOST || '127.0.0.1';
app.listen({ port, host }).catch((e) => {
  app.log.error(e);
  process.exit(1);
});

for (const sig of ['SIGINT', 'SIGTERM'] as const) {
  process.on(sig, async () => {
    await app.close();
    process.exit(0);
  });
}
