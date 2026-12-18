// Cuentas (inicio de sesión con Google), roles admin/mod/user, solicitudes de ficha de especie
// y capturas subidas con foto. Rutas bajo /api/v1. Contrato: docs/server-cuentas.md.
//
// Roles:
// - user: su cuenta, sus solicitudes y sus capturas.
// - mod: además ve y resuelve todas las solicitudes de ficha y ve y borra capturas de otros.
// - admin: además cambia roles. Un correo de ADMIN_EMAILS (.env, nunca en el repo) es admin al entrar.
//
// Privacidad: las capturas no llevan coordenadas; la foto se guarda sin metadatos (EXIF/XMP)
// en un directorio privado, sin ruta pública, y solo sale por la API con sesión.
import { createHash, randomBytes } from 'node:crypto';
import { mkdir, readFile, rename, rm, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import type { FastifyInstance, FastifyReply, FastifyRequest } from 'fastify';
import type { Pool } from 'pg';
import { TokenInvalido, type VerificadorGoogle } from './google.js';

export type Rol = 'admin' | 'mod' | 'user';
export type Cuenta = { id: string; email: string | null; nombre: string | null; rol: Rol };

export type OpcionesCuentas = {
  pool: Pool;
  /** null = inicio de sesión sin configurar (falta GOOGLE_CLIENT_IDS): /auth/google responde 503. */
  verificar: VerificadorGoogle | null;
  /** ID de cliente web de Google que la app usa como serverClientId (público). */
  googleClientId?: string | null;
  fotosDir: string;
  adminEmails: string[];
  diasSesion?: number;
  /** Inicios de sesión por minuto e IP (por defecto 10). */
  authPorMinuto?: number;
};

const FOTO_MAX = 1_600_000; // bytes; la app reduce a 1600 px de lado largo antes de subir
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const PENDIENTES_MAX = 20;

const err = (reply: FastifyReply, http: number, codigo: string, mensaje: string) =>
  reply.code(http).send({ error: { codigo, mensaje } });

export const hashToken = (t: string) => createHash('sha256').update(t).digest('hex');

/**
 * Quita los segmentos de metadatos de un JPEG (APP1..APP15: EXIF, XMP, ICC, etc. y comentarios).
 * Deja APP0 (JFIF) y todo lo que hace falta para decodificar. Lanza si no es un JPEG válido.
 */
export function jpegSinMetadatos(b: Buffer): Buffer {
  if (b.length < 4 || b[0] !== 0xff || b[1] !== 0xd8) throw new Error('no es JPEG');
  const out: Buffer[] = [b.subarray(0, 2)];
  let i = 2;
  while (i < b.length) {
    if (b[i] !== 0xff) throw new Error('JPEG mal formado');
    const m = b[i + 1];
    if (m === 0xff) { i++; continue; } // relleno
    if (m === 0xd9) { out.push(b.subarray(i, i + 2)); return Buffer.concat(out); }
    if (m === 0x01 || (m >= 0xd0 && m <= 0xd7)) { out.push(b.subarray(i, i + 2)); i += 2; continue; }
    if (i + 4 > b.length) throw new Error('JPEG cortado');
    const len = b.readUInt16BE(i + 2);
    if (len < 2 || i + 2 + len > b.length) throw new Error('JPEG cortado');
    const seg = b.subarray(i, i + 2 + len);
    const quitar = (m >= 0xe1 && m <= 0xef) || m === 0xfe;
    if (!quitar) out.push(seg);
    i += 2 + len;
    if (m === 0xda) {
      // Datos de la imagen hasta el EOI final: se copian tal cual.
      out.push(b.subarray(i));
      return Buffer.concat(out);
    }
  }
  throw new Error('JPEG sin fin');
}

function texto(v: unknown, max: number): string | null {
  if (typeof v !== 'string') return null;
  const t = v.trim();
  return t ? t.slice(0, max) : null;
}

export function registrarCuentas(api: FastifyInstance, o: OpcionesCuentas) {
  const dias = o.diasSesion ?? 30;
  const admins = new Set(o.adminEmails.map((e) => e.trim().toLowerCase()).filter(Boolean));

  // Las fotos llegan como binario.
  api.addContentTypeParser(['image/jpeg'], { parseAs: 'buffer', bodyLimit: FOTO_MAX }, (_req, body, done) => done(null, body));

  async function cuentaDe(req: FastifyRequest): Promise<Cuenta | null> {
    const h = req.headers.authorization ?? '';
    const m = /^Bearer ([A-Za-z0-9_-]{20,100})$/.exec(h);
    if (!m) return null;
    const r = await o.pool.query(
      `select c.id, c.email, c.nombre, c.rol from sesiones s join cuentas c on c.id = s.cuenta_id
       where s.token_hash = $1 and s.expira_en > now()`,
      [hashToken(m[1])],
    );
    return (r.rows[0] as Cuenta) ?? null;
  }

  // Envuelve un manejador que necesita sesión (y opcionalmente un rol mínimo).
  const conSesion =
    (minimo: Rol | null, fn: (req: FastifyRequest, reply: FastifyReply, c: Cuenta) => Promise<unknown>) =>
    async (req: FastifyRequest, reply: FastifyReply) => {
      const c = await cuentaDe(req);
      if (!c) return err(reply, 401, 'sin_sesion', 'Inicia sesión de nuevo');
      const nivel = { user: 0, mod: 1, admin: 2 } as const;
      if (minimo && nivel[c.rol] < nivel[minimo]) return err(reply, 403, 'prohibido', 'No tienes permiso para esto');
      return fn(req, reply, c);
    };

  const limiteAuth = { rateLimit: { max: o.authPorMinuto ?? 10, timeWindow: '1 minute' } };
  const limiteCuenta = { rateLimit: { max: 120, timeWindow: '1 minute' } };

  api.register(
    async (v1) => {
      // La app pide aquí el ID de cliente web: así no hay que recompilar el APK para configurarlo.
      v1.get('/auth/config', async () => ({ googleClientId: o.verificar ? o.googleClientId ?? null : null }));

      v1.post('/auth/google', { config: limiteAuth }, async (req, reply) => {
        if (!o.verificar) return err(reply, 503, 'sin_configurar', 'El inicio de sesión con Google aún no está configurado en el servidor');
        const b = (req.body ?? {}) as { idToken?: unknown; dispositivo?: unknown };
        if (typeof b.idToken !== 'string' || b.idToken.length > 4096) return err(reply, 400, 'validacion', 'Falta idToken');
        let id;
        try {
          id = await o.verificar(b.idToken);
        } catch (e) {
          if (e instanceof TokenInvalido) {
            req.log.warn({ motivo: e.message }, 'token de Google rechazado');
            return err(reply, 401, 'token_invalido', 'Google no confirmó la sesión');
          }
          throw e;
        }
        const esAdmin = id.email !== null && admins.has(id.email);
        const r = await o.pool.query(
          `insert into cuentas (google_sub, email, nombre, rol) values ($1, $2, $3, $4)
           on conflict (google_sub) do update set email = excluded.email, nombre = excluded.nombre,
             ultimo_ingreso = now(), rol = case when $5 then 'admin' else cuentas.rol end
           returning id, email, nombre, rol`,
          [id.sub, id.email, id.nombre, esAdmin ? 'admin' : 'user', esAdmin],
        );
        const cuenta = r.rows[0] as Cuenta;
        const token = randomBytes(32).toString('base64url');
        const expira = new Date(Date.now() + dias * 86_400_000);
        await o.pool.query(
          'insert into sesiones (token_hash, cuenta_id, dispositivo, expira_en) values ($1, $2, $3, $4)',
          [hashToken(token), cuenta.id, texto(b.dispositivo, 80), expira],
        );
        await o.pool.query('delete from sesiones where cuenta_id = $1 and expira_en < now()', [cuenta.id]);
        return { token, expiraEn: expira.toISOString(), cuenta };
      });

      v1.post('/auth/salir', { config: limiteAuth }, async (req) => {
        const m = /^Bearer (.+)$/.exec(req.headers.authorization ?? '');
        if (m) await o.pool.query('delete from sesiones where token_hash = $1', [hashToken(m[1])]);
        return { ok: true };
      });

      v1.get('/cuenta', { config: limiteCuenta }, conSesion(null, async (_req, _reply, c) => c));

      // --- Solicitudes de ficha de especie ---
      v1.post('/fichas/solicitudes', { config: limiteCuenta }, conSesion(null, async (req, reply, c) => {
        const b = (req.body ?? {}) as Record<string, unknown>;
        const especie = texto(b.especie, 120);
        if (!especie) return err(reply, 400, 'validacion', 'Escribe el nombre de la especie');
        const n = await o.pool.query("select count(*)::int as n from solicitudes_ficha where cuenta_id = $1 and estado = 'pendiente'", [c.id]);
        if (n.rows[0].n >= PENDIENTES_MAX) return err(reply, 429, 'demasiadas', `Tienes ${PENDIENTES_MAX} solicitudes pendientes`);
        const r = await o.pool.query(
          'insert into solicitudes_ficha (cuenta_id, especie, nota) values ($1, $2, $3) returning id, especie, nota, estado, creada_en',
          [c.id, especie, texto(b.nota, 500)],
        );
        return reply.code(201).send(fila(r.rows[0]));
      }));

      v1.get('/fichas/solicitudes', { config: limiteCuenta }, conSesion(null, async (req, _reply, c) => {
        const todas = c.rol !== 'user' && (req.query as Record<string, string>).todas === '1';
        const r = await o.pool.query(
          `select s.id, s.especie, s.nota, s.estado, s.creada_en, s.resuelta_en, c.nombre as autor
           from solicitudes_ficha s join cuentas c on c.id = s.cuenta_id
           ${todas ? '' : 'where s.cuenta_id = $1'} order by (s.estado = 'pendiente') desc, s.creada_en desc limit 200`,
          todas ? [] : [c.id],
        );
        return { items: r.rows.map(fila) };
      }));

      v1.patch('/fichas/solicitudes/:id', { config: limiteCuenta }, conSesion('mod', async (req, reply, c) => {
        const { id } = req.params as { id: string };
        const estado = (req.body as Record<string, unknown> | undefined)?.estado;
        if (!UUID.test(id)) return err(reply, 404, 'no_existe', 'No existe');
        if (estado !== 'pendiente' && estado !== 'hecha' && estado !== 'descartada') return err(reply, 400, 'validacion', 'Estado inválido');
        const r = await o.pool.query(
          `update solicitudes_ficha set estado = $2,
             resuelta_en = case when $2 = 'pendiente' then null else now() end,
             resuelta_por = case when $2 = 'pendiente' then null else $3::uuid end
           where id = $1 returning id, especie, nota, estado, creada_en, resuelta_en`,
          [id, estado, c.id],
        );
        if (!r.rowCount) return err(reply, 404, 'no_existe', 'No existe');
        return fila(r.rows[0]);
      }));

      // --- Capturas subidas con foto (sin coordenadas) ---
      v1.post('/capturas', { config: limiteCuenta }, conSesion(null, async (req, reply, c) => {
        const b = (req.body ?? {}) as Record<string, unknown>;
        const id = typeof b.id === 'string' ? b.id.toLowerCase() : '';
        if (!UUID.test(id)) return err(reply, 400, 'validacion', 'id debe ser un UUID');
        const fecha = typeof b.fecha === 'string' ? new Date(b.fecha) : null;
        if (!fecha || isNaN(fecha.getTime()) || fecha.getTime() > Date.now() + 86_400_000) return err(reply, 400, 'validacion', 'Fecha inválida');
        const largo = b.largoCm == null ? null : Number(b.largoCm);
        const peso = b.pesoG == null ? null : Number(b.pesoG);
        if (largo !== null && !(largo > 0 && largo < 1000)) return err(reply, 400, 'validacion', 'Largo fuera de rango');
        if (peso !== null && !(Number.isInteger(peso) && peso > 0 && peso < 1_000_000)) return err(reply, 400, 'validacion', 'Peso fuera de rango');
        const r = await o.pool.query(
          `insert into capturas_subidas (id, cuenta_id, especie, largo_cm, peso_g, fecha, nota) values ($1, $2, $3, $4, $5, $6, $7)
           on conflict (id) do update set especie = excluded.especie, largo_cm = excluded.largo_cm, peso_g = excluded.peso_g,
             fecha = excluded.fecha, nota = excluded.nota
           where capturas_subidas.cuenta_id = excluded.cuenta_id
           returning id`,
          [id, c.id, texto(b.especie, 120), largo, peso, fecha, texto(b.nota, 500)],
        );
        if (!r.rowCount) return err(reply, 409, 'ajena', 'Ese id ya es de otra cuenta');
        return reply.code(201).send({ id });
      }));

      const rutaFoto = (cuentaId: string, id: string) => join(o.fotosDir, cuentaId, `${id}.jpg`);

      async function capturaVisible(c: Cuenta, id: string) {
        if (!UUID.test(id)) return null;
        const r = await o.pool.query('select id, cuenta_id, foto_bytes from capturas_subidas where id = $1', [id.toLowerCase()]);
        const fila = r.rows[0];
        if (!fila || (fila.cuenta_id !== c.id && c.rol === 'user')) return null;
        return fila as { id: string; cuenta_id: string; foto_bytes: number | null };
      }

      v1.put('/capturas/:id/foto', { config: limiteCuenta, bodyLimit: FOTO_MAX }, conSesion(null, async (req, reply, c) => {
        const { id } = req.params as { id: string };
        const cap = await capturaVisible(c, id);
        if (!cap || cap.cuenta_id !== c.id) return err(reply, 404, 'no_existe', 'Primero sube la captura');
        if (!Buffer.isBuffer(req.body)) return err(reply, 415, 'formato', 'La foto debe ir como image/jpeg');
        let limpia: Buffer;
        try {
          limpia = jpegSinMetadatos(req.body);
        } catch {
          return err(reply, 400, 'formato', 'El archivo no es un JPEG válido');
        }
        const ruta = rutaFoto(c.id, cap.id);
        await mkdir(join(o.fotosDir, c.id), { recursive: true });
        await writeFile(`${ruta}.tmp`, limpia);
        await rename(`${ruta}.tmp`, ruta);
        const sha = createHash('sha256').update(limpia).digest('hex');
        await o.pool.query('update capturas_subidas set foto_bytes = $2, foto_sha256 = $3 where id = $1', [cap.id, limpia.length, sha]);
        return { id: cap.id, bytes: limpia.length, sha256: sha };
      }));

      v1.get('/capturas/:id/foto', { config: limiteCuenta }, conSesion(null, async (req, reply, c) => {
        const cap = await capturaVisible(c, (req.params as { id: string }).id);
        if (!cap || !cap.foto_bytes) return err(reply, 404, 'no_existe', 'Sin foto');
        const datos = await readFile(rutaFoto(cap.cuenta_id, cap.id));
        return reply.header('content-type', 'image/jpeg').header('cache-control', 'private, max-age=86400').send(datos);
      }));

      v1.get('/capturas', { config: limiteCuenta }, conSesion(null, async (req, _reply, c) => {
        const todas = c.rol !== 'user' && (req.query as Record<string, string>).todas === '1';
        const r = await o.pool.query(
          `select k.id, k.especie, k.largo_cm, k.peso_g, k.fecha, k.nota, k.foto_bytes is not null as con_foto, k.creada_en,
                  c.nombre as autor
           from capturas_subidas k join cuentas c on c.id = k.cuenta_id
           ${todas ? '' : 'where k.cuenta_id = $1'} order by k.creada_en desc limit 200`,
          todas ? [] : [c.id],
        );
        return { items: r.rows.map(fila) };
      }));

      v1.delete('/capturas/:id', { config: limiteCuenta }, conSesion(null, async (req, reply, c) => {
        const cap = await capturaVisible(c, (req.params as { id: string }).id);
        if (!cap) return err(reply, 404, 'no_existe', 'No existe');
        await o.pool.query('delete from capturas_subidas where id = $1', [cap.id]);
        await rm(rutaFoto(cap.cuenta_id, cap.id), { force: true });
        return { ok: true };
      }));

      // --- Administración de roles ---
      v1.get('/admin/cuentas', { config: limiteCuenta }, conSesion('admin', async () => {
        const r = await o.pool.query('select id, email, nombre, rol, creada_en, ultimo_ingreso from cuentas order by ultimo_ingreso desc limit 500');
        return { items: r.rows.map(fila) };
      }));

      v1.put('/admin/cuentas/:id/rol', { config: limiteCuenta }, conSesion('admin', async (req, reply, c) => {
        const { id } = req.params as { id: string };
        const rol = (req.body as Record<string, unknown> | undefined)?.rol;
        if (!UUID.test(id)) return err(reply, 404, 'no_existe', 'No existe');
        if (rol !== 'admin' && rol !== 'mod' && rol !== 'user') return err(reply, 400, 'validacion', 'Rol inválido');
        if (id.toLowerCase() === c.id) return err(reply, 409, 'propio', 'No puedes cambiar tu propio rol');
        const r = await o.pool.query('update cuentas set rol = $2 where id = $1 returning id, email, nombre, rol', [id, rol]);
        if (!r.rowCount) return err(reply, 404, 'no_existe', 'No existe');
        return r.rows[0];
      }));
    },
    { prefix: '/v1' },
  );
}

// Columnas snake_case de la base a camelCase en JSON; numeric llega como texto.
function fila(r: Record<string, unknown>) {
  const o: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(r)) {
    const kk = k.replace(/_([a-z])/g, (_, l: string) => l.toUpperCase());
    o[kk] = k === 'largo_cm' && v != null ? Number(v) : v instanceof Date ? v.toISOString() : v;
  }
  return o;
}
