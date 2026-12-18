// API de Fase 2. Todas las rutas van bajo /api para que el borde no recorte nada.
import { join } from 'node:path';
import Fastify from 'fastify';
import rateLimit from '@fastify/rate-limit';
import { pool } from './db.js';
import { registrarClima } from './clima.js';
import { resumen } from './datos.js';
import { avisosPendientes, leerTodos } from './jobs.js';
import { registrarMareas } from './mareas.js';
import { registrarWeb } from './web.js';
import { registrarCuentas } from './cuentas.js';
import { verificadorGoogle } from './google.js';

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
    // Cuentas: GOOGLE_CLIENT_IDS (ID de cliente web, separados por coma) y ADMIN_EMAILS van en .env.
    // Las fotos van al StateDirectory de systemd (privado, sin ruta pública) o a FOTOS_DIR.
    const ids = (process.env.GOOGLE_CLIENT_IDS ?? '').split(',').map((s) => s.trim()).filter(Boolean);
    registrarCuentas(api, {
      pool,
      verificar: ids.length ? verificadorGoogle(ids) : null,
      googleClientId: ids[0] ?? null,
      fotosDir: process.env.FOTOS_DIR || join(process.env.STATE_DIRECTORY?.split(':')[0] || '/var/lib/app-pesca', 'capturas'),
      adminEmails: (process.env.ADMIN_EMAILS ?? '').split(','),
    });
  },
  { prefix: '/api' },
);

// La web en la raíz (si está construida). Va después de /api para no taparla.
await registrarWeb(app);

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
