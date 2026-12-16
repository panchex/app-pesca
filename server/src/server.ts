// API de Fase 2 (esqueleto). Todas las rutas van bajo /api para que el borde no recorte nada.
import Fastify from 'fastify';
import { pool } from './db.js';

const app = Fastify({ logger: true, trustProxy: true });

app.register(
  async (api) => {
    // Salud: 200 si la API y la base responden; 503 si la base no responde.
    api.get('/health', async (_req, reply) => {
      try {
        await pool.query('select 1');
        return { ok: true, db: true };
      } catch (e) {
        api.log.error(e);
        return reply.code(503).send({ ok: false, db: false });
      }
    });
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
