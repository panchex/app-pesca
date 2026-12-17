// Rutas de cuentas bajo /api/v1/auth (PROPUESTA). Solo se registran con AUTH_ENABLED=1.
// Una cuenta, varias identidades (correo y/o Google). Ver docs/server-cuentas.md §2.
import type { FastifyInstance, FastifyReply, FastifyRequest } from 'fastify';
import { pool } from '../db.js';
import { claveValida, hashear, verificar } from './contrasena.js';
import { enviar } from './correo.js';
import { verificarIdToken } from './google.js';
import { ACCESO_MIN, REFRESCO_DIAS, hashToken, nuevoCodigo, nuevoToken } from './tokens.js';

type Cuerpo = Record<string, unknown>;
const err = (reply: FastifyReply, http: number, codigo: string, mensaje: string) =>
  reply.code(http).send({ error: { codigo, mensaje } });
const correoValido = (c: unknown): c is string => typeof c === 'string' && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(c) && c.length <= 254;

async function crearSesion(cuentaId: string, dispositivo: string) {
  const acceso = nuevoToken();
  const refresco = nuevoToken();
  await pool.query(
    `insert into sesiones (cuenta_id, acceso_hash, acceso_expira_en, refresco_hash, expira_en, dispositivo)
     values ($1, $2, now() + make_interval(mins => $3), $4, now() + make_interval(days => $5), $6)`,
    [cuentaId, hashToken(acceso), ACCESO_MIN, hashToken(refresco), REFRESCO_DIAS, dispositivo],
  );
  return { accessToken: acceso, expiraEn: ACCESO_MIN * 60, refreshToken: refresco };
}

/** Cuenta de la sesión del encabezado Authorization: Bearer, o null. */
export async function cuentaDeSesion(req: FastifyRequest): Promise<string | null> {
  const m = /^Bearer (.+)$/.exec(req.headers.authorization ?? '');
  if (!m?.[1]) return null;
  const r = await pool.query(
    `select cuenta_id from sesiones where acceso_hash = $1 and acceso_expira_en > now() and revocada_en is null`,
    [hashToken(m[1])],
  );
  return r.rows[0]?.cuenta_id ?? null;
}

async function nuevaVerificacion(cuentaId: string, motivo: 'verificar' | 'restablecer', correo: string) {
  const codigo = nuevoCodigo();
  await pool.query(`update verificaciones set usada_en = now() where cuenta_id = $1 and motivo = $2 and usada_en is null`, [cuentaId, motivo]);
  await pool.query(
    `insert into verificaciones (cuenta_id, motivo, codigo_hash, expira_en) values ($1, $2, $3, now() + interval '30 minutes')`,
    [cuentaId, motivo, hashToken(codigo)],
  );
  const asunto = motivo === 'verificar' ? 'Tu código para activar la cuenta' : 'Tu código para cambiar la contraseña';
  await enviar({ para: correo, asunto, texto: `Tu código es ${codigo}. Vence en 30 minutos. Si no lo pediste, ignora este correo.` });
}

async function usarCodigo(correo: string, motivo: 'verificar' | 'restablecer', codigo: string): Promise<string | null> {
  const r = await pool.query(
    `select v.id, v.codigo_hash, v.intentos, c.id as cuenta_id from verificaciones v join cuentas c on c.id = v.cuenta_id
     where c.correo = $1 and v.motivo = $2 and v.usada_en is null and v.expira_en > now()
     order by v.creada_en desc limit 1`,
    [correo, motivo],
  );
  const v = r.rows[0];
  if (!v || v.intentos >= 5) return null;
  if (v.codigo_hash !== hashToken(codigo)) {
    await pool.query(`update verificaciones set intentos = intentos + 1 where id = $1`, [v.id]);
    return null;
  }
  await pool.query(`update verificaciones set usada_en = now() where id = $1`, [v.id]);
  return v.cuenta_id;
}

export function registrarAuth(app: FastifyInstance) {
  const limite = { config: { rateLimit: { max: 10, timeWindow: '1 minute' } } };

  app.register(async (auth) => {
    // Registro con correo: responde igual exista o no la cuenta (no revela qué correos están registrados).
    auth.post('/registro', limite, async (req, reply) => {
      const { correo: c, clave } = (req.body ?? {}) as Cuerpo;
      if (!correoValido(c) || !claveValida(clave)) return err(reply, 400, 'datos_invalidos', 'Correo o contraseña no válidos');
      const correo = c.toLowerCase();
      const existe = await pool.query(`select id from cuentas where correo = $1`, [correo]);
      if (existe.rows[0]) {
        await enviar({ para: correo, asunto: 'Ya tienes una cuenta', texto: 'Alguien intentó crear una cuenta con este correo. Si fuiste tú, entra o recupera tu contraseña.' });
        return reply.code(202).send({ ok: true });
      }
      const cl = await pool.connect();
      try {
        await cl.query('begin');
        const id = (await cl.query(`insert into cuentas (correo) values ($1) returning id`, [correo])).rows[0].id as string;
        await cl.query(`insert into identidades (cuenta_id, proveedor, sujeto, clave_hash) values ($1, 'correo', $2, $3)`, [id, correo, await hashear(clave)]);
        await cl.query('commit');
        await nuevaVerificacion(id, 'verificar', correo);
      } catch (e) {
        await cl.query('rollback');
        throw e;
      } finally {
        cl.release();
      }
      return reply.code(202).send({ ok: true });
    });

    auth.post('/verificar', limite, async (req, reply) => {
      const { correo, codigo, dispositivo } = (req.body ?? {}) as Cuerpo;
      if (!correoValido(correo) || typeof codigo !== 'string') return err(reply, 400, 'datos_invalidos', 'Faltan datos');
      const id = await usarCodigo(correo.toLowerCase(), 'verificar', codigo);
      if (!id) return err(reply, 400, 'codigo_invalido', 'Código incorrecto o vencido');
      await pool.query(`update cuentas set correo_verificado = true where id = $1`, [id]);
      return crearSesion(id, String(dispositivo ?? 'web'));
    });

    auth.post('/entrar', limite, async (req, reply) => {
      const { correo, clave, dispositivo } = (req.body ?? {}) as Cuerpo;
      if (!correoValido(correo) || typeof clave !== 'string') return err(reply, 400, 'datos_invalidos', 'Faltan datos');
      const r = await pool.query(
        `select c.id, c.correo_verificado, i.clave_hash from identidades i join cuentas c on c.id = i.cuenta_id
         where i.proveedor = 'correo' and i.sujeto = $1 and c.borrada_en is null`,
        [correo.toLowerCase()],
      );
      const f = r.rows[0];
      if (!f || !(await verificar(clave, f.clave_hash))) return err(reply, 401, 'credenciales', 'Correo o contraseña incorrectos');
      if (!f.correo_verificado) return err(reply, 403, 'correo_sin_verificar', 'Falta verificar el correo');
      return crearSesion(f.id, String(dispositivo ?? 'web'));
    });

    // Entrar con Google. Si el correo de Google ya tiene cuenta con contraseña, no se une solo:
    // la persona entra con su contraseña y vincula desde la cuenta (evita tomar cuentas ajenas).
    auth.post('/google', limite, async (req, reply) => {
      const { idToken, dispositivo } = (req.body ?? {}) as Cuerpo;
      if (typeof idToken !== 'string') return err(reply, 400, 'datos_invalidos', 'Falta idToken');
      let g;
      try { g = await verificarIdToken(idToken); } catch { return err(reply, 401, 'token_google', 'Token de Google no válido'); }
      const ya = await pool.query(`select cuenta_id from identidades where proveedor = 'google' and sujeto = $1`, [g.sub]);
      if (ya.rows[0]) return crearSesion(ya.rows[0].cuenta_id, String(dispositivo ?? 'web'));
      if (g.correo) {
        const otra = await pool.query(`select id from cuentas where correo = $1`, [g.correo]);
        if (otra.rows[0]) return err(reply, 409, 'correo_existente', 'Ese correo ya tiene cuenta: entra con tu contraseña y vincula Google desde Cuenta');
      }
      const id = (await pool.query(
        `insert into cuentas (correo, correo_verificado, nombre) values ($1, $2, $3) returning id`,
        [g.correo, g.correoVerificado, g.nombre],
      )).rows[0].id as string;
      await pool.query(`insert into identidades (cuenta_id, proveedor, sujeto) values ($1, 'google', $2)`, [id, g.sub]);
      return crearSesion(id, String(dispositivo ?? 'web'));
    });

    // Vincular Google a la cuenta actual: exige la sesión de la cuenta (Bearer) y la de Google (idToken nuevo).
    auth.post('/vincular/google', limite, async (req, reply) => {
      const cuenta = await cuentaDeSesion(req);
      if (!cuenta) return err(reply, 401, 'sin_sesion', 'Inicia sesión primero');
      const { idToken } = (req.body ?? {}) as Cuerpo;
      if (typeof idToken !== 'string') return err(reply, 400, 'datos_invalidos', 'Falta idToken');
      let g;
      try { g = await verificarIdToken(idToken); } catch { return err(reply, 401, 'token_google', 'Token de Google no válido'); }
      const ya = await pool.query(`select cuenta_id from identidades where proveedor = 'google' and sujeto = $1`, [g.sub]);
      if (ya.rows[0] && ya.rows[0].cuenta_id !== cuenta) return err(reply, 409, 'google_en_otra_cuenta', 'Ese Google ya está en otra cuenta');
      const propia = await pool.query(`select 1 from identidades where cuenta_id = $1 and proveedor = 'google'`, [cuenta]);
      if (propia.rows[0] && !ya.rows[0]) return err(reply, 409, 'ya_vinculada', 'La cuenta ya tiene otro Google vinculado');
      if (!ya.rows[0]) await pool.query(`insert into identidades (cuenta_id, proveedor, sujeto) values ($1, 'google', $2)`, [cuenta, g.sub]);
      return { ok: true };
    });

    // Refresco rotativo: cada uso entrega uno nuevo; si se reusa uno viejo, se revoca esa sesión.
    auth.post('/refrescar', limite, async (req, reply) => {
      const { refreshToken } = (req.body ?? {}) as Cuerpo;
      if (typeof refreshToken !== 'string') return err(reply, 400, 'datos_invalidos', 'Falta refreshToken');
      const acceso = nuevoToken();
      const refresco = nuevoToken();
      const r = await pool.query(
        `update sesiones set acceso_hash = $2, acceso_expira_en = now() + make_interval(mins => $3), refresco_hash = $4
         where refresco_hash = $1 and expira_en > now() and revocada_en is null returning id`,
        [hashToken(refreshToken), hashToken(acceso), ACCESO_MIN, hashToken(refresco)],
      );
      if (!r.rows[0]) return err(reply, 401, 'refresco_invalido', 'Sesión vencida');
      return { accessToken: acceso, expiraEn: ACCESO_MIN * 60, refreshToken: refresco };
    });

    auth.post('/salir', async (req) => {
      const m = /^Bearer (.+)$/.exec(req.headers.authorization ?? '');
      if (m?.[1]) await pool.query(`update sesiones set revocada_en = now() where acceso_hash = $1`, [hashToken(m[1])]);
      return { ok: true };
    });

    auth.post('/olvide', limite, async (req) => {
      const { correo } = (req.body ?? {}) as Cuerpo;
      if (correoValido(correo)) {
        const r = await pool.query(`select c.id from cuentas c join identidades i on i.cuenta_id = c.id and i.proveedor = 'correo' where c.correo = $1`, [correo.toLowerCase()]);
        if (r.rows[0]) await nuevaVerificacion(r.rows[0].id, 'restablecer', correo.toLowerCase());
      }
      return { ok: true }; // misma respuesta siempre
    });

    auth.post('/restablecer', limite, async (req, reply) => {
      const { correo, codigo, clave } = (req.body ?? {}) as Cuerpo;
      if (!correoValido(correo) || typeof codigo !== 'string' || !claveValida(clave)) return err(reply, 400, 'datos_invalidos', 'Datos no válidos');
      const id = await usarCodigo(correo.toLowerCase(), 'restablecer', codigo);
      if (!id) return err(reply, 400, 'codigo_invalido', 'Código incorrecto o vencido');
      await pool.query(`update identidades set clave_hash = $2 where cuenta_id = $1 and proveedor = 'correo'`, [id, await hashear(clave)]);
      await pool.query(`update sesiones set revocada_en = now() where cuenta_id = $1 and revocada_en is null`, [id]);
      await pool.query(`update cuentas set correo_verificado = true where id = $1`, [id]);
      return { ok: true };
    });
  }, { prefix: '/v1/auth' });
}
