// API de Fase 2. Todas las rutas van bajo /api para que el borde no recorte nada.
import Fastify from 'fastify';
import rateLimit from '@fastify/rate-limit';
import { pool } from './db.js';
import { registrarClima } from './clima.js';
import { resumen } from './datos.js';
import { avisosPendientes, leerTodos } from './jobs.js';
import { registrarMareas } from './mareas.js';
import { registrarAuth } from './auth/rutas.js';

const app = Fastify({ logger: true, trustProxy: true });

// Detrás de Cloudflare la IP real viene en CF-Connecting-IP.
await app.register(rateLimit, {
  global: false,
  keyGenerator: (req) => (req.headers['cf-connecting-ip'] as string) || req.ip,
});

app.register(
  async (api) => {
    // Salud: 200 si la API y la base responden; 503 si la base no responde.
    // Incluye la versión vigente de cada tipo de datos y el estado de los trabajos programados.
    api.get('/health', async (_req, reply) => {
      try {
        await pool.query('select 1');
      } catch (e) {
        api.log.error(e);
        return reply.code(503).send({ ok: false, db: false });
      }
      const jobs = await leerTodos();
      const datos = await resumen();
      const ultimasOk = Object.values(jobs).map((j) => j.ultimoOk).filter(Boolean).sort();
      return {
        ok: true,
        db: true,
        datos: Object.fromEntries(Object.entries(datos).map(([t, d]) => [t, { vigente: d.vigente, versiones: d.versiones }])),
        sincronizacion: {
          ultimaExitosa: ultimasOk.at(-1) ?? null,
          trabajos: Object.fromEntries(Object.entries(jobs).map(([n, j]) => [n, { ultimoOk: j.ultimoOk, fallasSeguidas: j.fallasSeguidas }])),
        },
        avisosPendientes: await avisosPendientes(),
        alertas: Object.entries(jobs).filter(([, j]) => j.fallasSeguidas >= 3).map(([n]) => n),
      };
    });
    registrarClima(api);
    registrarMareas(api);
    // Cuentas (propuesta): apagadas salvo AUTH_ENABLED=1.
    if (process.env.AUTH_ENABLED === '1') registrarAuth(api);
  },
  { prefix: '/api' },
);

const port = Number(process.env.API_PORT ?? 8080);
const host = process.env.API_HOST || '127.0.0.1';
app.listen({ port, host }).catch((e) => {
  app.log.error(e);
  process.exit(1);
});

for (const sig of ['SIGINT', 'SIGTERM'] as const) {
  process.on(sig, async () => {
    await app.close();
    await pool.end();
    process.exit(0);
  });
}
