// Esqueleto de la API de Fase 2. Sin rutas de datos todavía.
import Fastify from 'fastify';

const app = Fastify({ logger: true });

app.get('/salud', async () => ({ ok: true }));

const port = Number(process.env.API_PORT ?? 8080);
app.listen({ port, host: process.env.API_HOST ?? '127.0.0.1' }).catch((e) => {
  app.log.error(e);
  process.exit(1);
});
