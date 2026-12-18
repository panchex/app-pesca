// Pruebas de cuentas, roles, solicitudes de ficha y capturas con foto.
// Sin base (DATABASE_URL vacío) prueba solo el verificador de Google y la limpieza de JPEG.
// Con base: usar una VACÍA y desechable; aplica 003_cuentas.sql y borra sus tablas al terminar.
//   DATABASE_URL=postgres://postgres@127.0.0.1:55432/postgres node test/cuentas.mjs
import assert from 'node:assert/strict';
import { generateKeyPairSync, randomUUID, sign } from 'node:crypto';
import { mkdtemp, readFile, readdir } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import Fastify from 'fastify';
import rateLimit from '@fastify/rate-limit';
import pg from 'pg';
import { verificadorGoogle, TokenInvalido } from '../dist/google.js';
import { registrarCuentas, jpegSinMetadatos } from '../dist/cuentas.js';

let fallas = 0;
async function prueba(nombre, fn) {
  try { await fn(); console.log('ok  ', nombre); } catch (e) { fallas++; console.error('FALLA', nombre, '\n', e); }
}

// --- Verificador de ID token de Google con una clave propia ---
const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'k1', alg: 'RS256' };
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
const AUD = 'web-client.apps.googleusercontent.com';
const ahora = 1_800_000_000_000;
function idToken(datos, { kid = 'k1', alg = 'RS256', clave = privateKey } = {}) {
  const cab = b64({ alg, kid, typ: 'JWT' });
  const cuerpo = b64({ iss: 'https://accounts.google.com', aud: AUD, sub: '111', email: 'Pesca@Example.com', email_verified: true,
    name: 'Pescador', iat: ahora / 1000 - 10, exp: ahora / 1000 + 3600, ...datos });
  return `${cab}.${cuerpo}.${sign('RSA-SHA256', Buffer.from(`${cab}.${cuerpo}`), clave).toString('base64url')}`;
}
const verificar = verificadorGoogle([AUD], async (kid) => (kid === 'k1' ? jwk : null), () => ahora);
const rechaza = async (t, motivo) => assert.rejects(verificar(t), (e) => e instanceof TokenInvalido && e.message === motivo);

await prueba('token valido entrega sub, correo en minusculas y nombre', async () => {
  assert.deepEqual(await verificar(idToken({})), { sub: '111', email: 'pesca@example.com', nombre: 'Pescador' });
});
await prueba('correo sin verificar no se usa', async () => {
  assert.equal((await verificar(idToken({ email_verified: false }))).email, null);
});
await prueba('rechaza otra audiencia, emisor, vencido, firma ajena, kid ajeno y alg none', async () => {
  await rechaza(idToken({ aud: 'otra-app' }), 'audiencia');
  await rechaza(idToken({ iss: 'https://evil.example' }), 'emisor');
  await rechaza(idToken({ exp: ahora / 1000 - 3600 }), 'vencido');
  await rechaza(idToken({}, { clave: generateKeyPairSync('rsa', { modulusLength: 2048 }).privateKey }), 'firma');
  await rechaza(idToken({}, { kid: 'k2' }), 'clave desconocida');
  await rechaza(`${b64({ alg: 'none', kid: 'k1' })}.${b64({ sub: '1' })}.`, 'algoritmo');
  await rechaza('basura', 'formato');
});

// --- JPEG sin metadatos ---
const seg = (m, datos) => { const b = Buffer.alloc(4 + datos.length); b[0] = 0xff; b[1] = m; b.writeUInt16BE(datos.length + 2, 2); datos.copy(b, 4); return b; };
const exif = seg(0xe1, Buffer.from('Exif\0\0GPS-LAT-41.47'));
const jfif = seg(0xe0, Buffer.from('JFIF\0\x01\x01'));
const dqt = seg(0xdb, Buffer.alloc(65, 1));
const sos = Buffer.concat([seg(0xda, Buffer.from([1, 1, 0, 0, 63, 0])), Buffer.from([0x12, 0x34, 0xff, 0x00, 0x56]), Buffer.from([0xff, 0xd9])]);
const jpeg = Buffer.concat([Buffer.from([0xff, 0xd8]), jfif, exif, seg(0xfe, Buffer.from('comentario')), dqt, sos]);

await prueba('jpeg sin metadatos quita EXIF y comentario y deja lo demas', async () => {
  const l = jpegSinMetadatos(jpeg);
  assert.ok(!l.includes(Buffer.from('GPS-LAT')));
  assert.ok(!l.includes(Buffer.from('comentario')));
  assert.deepEqual(l, Buffer.concat([Buffer.from([0xff, 0xd8]), jfif, dqt, sos]));
  assert.throws(() => jpegSinMetadatos(Buffer.from('PNG....')));
  assert.throws(() => jpegSinMetadatos(jpeg.subarray(0, 30)));
});

// --- API con base de datos real ---
if (!process.env.DATABASE_URL) {
  console.log('sin DATABASE_URL: se omiten las pruebas de la API con base');
} else {
  const pool = new pg.Pool({ connectionString: process.env.DATABASE_URL });
  await pool.query('drop table if exists capturas_subidas, solicitudes_ficha, sesiones, cuentas cascade');
  await pool.query(await readFile(new URL('../migrations/003_cuentas.sql', import.meta.url), 'utf8'));
  const fotosDir = await mkdtemp(join(tmpdir(), 'fotos-'));
  const app = Fastify();
  await app.register(rateLimit, { global: false });
  // Verificador falso: el "token" es el sub, y el correo sale de él.
  const falso = async (t) => {
    if (t === 'malo') throw new TokenInvalido('firma');
    return { sub: t, email: `${t}@example.com`, nombre: t.toUpperCase() };
  };
  await app.register(async (api) => registrarCuentas(api, { pool, verificar: falso, fotosDir, adminEmails: ['Jefe@example.com'], authPorMinuto: 1000, googleClientId: 'web.apps' }), { prefix: '/api' });
  const pedir = (method, url, token, body, headers = {}) =>
    app.inject({ method, url: `/api/v1${url}`, headers: { ...(token ? { authorization: `Bearer ${token}` } : {}), ...headers }, ...(Buffer.isBuffer(body) ? { payload: body } : body !== undefined ? { payload: body } : {}) });
  const entrar = async (sub) => (await pedir('POST', '/auth/google', null, { idToken: sub })).json();

  await prueba('auth/config entrega el ID de cliente web', async () => {
    assert.deepEqual((await pedir('GET', '/auth/config')).json(), { googleClientId: 'web.apps' });
  });

  await prueba('login crea cuenta user; correo de ADMIN_EMAILS entra como admin', async () => {
    const u = await entrar('ana');
    assert.equal(u.cuenta.rol, 'user');
    assert.equal(u.cuenta.email, 'ana@example.com');
    assert.ok(u.token.length >= 40);
    const a = await entrar('jefe');
    assert.equal(a.cuenta.rol, 'admin');
    const r = await pedir('GET', '/cuenta', u.token);
    assert.equal(r.statusCode, 200);
    assert.equal(r.json().id, u.cuenta.id);
    const fila = await pool.query('select token_hash from sesiones limit 1');
    assert.notEqual(fila.rows[0].token_hash, u.token);
  });

  await prueba('sin token, token falso o token de Google invalido: 401', async () => {
    assert.equal((await pedir('GET', '/cuenta')).statusCode, 401);
    assert.equal((await pedir('GET', '/cuenta', 'x'.repeat(43))).statusCode, 401);
    assert.equal((await pedir('POST', '/auth/google', null, { idToken: 'malo' })).statusCode, 401);
    assert.equal((await pedir('POST', '/auth/google', null, {})).statusCode, 400);
  });

  await prueba('salir anula la sesion', async () => {
    const u = await entrar('beto');
    assert.equal((await pedir('POST', '/auth/salir', u.token)).statusCode, 200);
    assert.equal((await pedir('GET', '/cuenta', u.token)).statusCode, 401);
  });

  await prueba('solicitudes de ficha: el user ve las suyas, el mod todas y las resuelve', async () => {
    const ana = await entrar('ana');
    const beto = await entrar('beto');
    const r = await pedir('POST', '/fichas/solicitudes', ana.token, { especie: '  Rollizo ', nota: 'desde roca' });
    assert.equal(r.statusCode, 201);
    assert.equal(r.json().especie, 'Rollizo');
    assert.equal(r.json().estado, 'pendiente');
    assert.equal((await pedir('POST', '/fichas/solicitudes', ana.token, { especie: '' })).statusCode, 400);
    await pedir('POST', '/fichas/solicitudes', beto.token, { especie: 'Pejerrey de mar' });
    assert.equal((await pedir('GET', '/fichas/solicitudes', ana.token)).json().items.length, 1);
    assert.equal((await pedir('GET', '/fichas/solicitudes?todas=1', ana.token)).json().items.length, 1, 'user no ve todas');
    assert.equal((await pedir('PATCH', `/fichas/solicitudes/${r.json().id}`, ana.token, { estado: 'hecha' })).statusCode, 403);
    const jefe = await entrar('jefe');
    assert.equal((await pedir('PUT', `/admin/cuentas/${beto.cuenta.id}/rol`, jefe.token, { rol: 'mod' })).statusCode, 200);
    assert.equal((await pedir('GET', '/fichas/solicitudes?todas=1', beto.token)).json().items.length, 2);
    const h = await pedir('PATCH', `/fichas/solicitudes/${r.json().id}`, beto.token, { estado: 'hecha' });
    assert.equal(h.statusCode, 200);
    assert.equal(h.json().estado, 'hecha');
    assert.ok(h.json().resueltaEn);
  });

  await prueba('roles: solo admin cambia roles, nunca el propio, y valores validos', async () => {
    const ana = await entrar('ana');
    const jefe = await entrar('jefe');
    assert.equal((await pedir('GET', '/admin/cuentas', ana.token)).statusCode, 403);
    assert.equal((await pedir('PUT', `/admin/cuentas/${jefe.cuenta.id}/rol`, ana.token, { rol: 'user' })).statusCode, 403);
    assert.equal((await pedir('PUT', `/admin/cuentas/${jefe.cuenta.id}/rol`, jefe.token, { rol: 'user' })).statusCode, 409);
    assert.equal((await pedir('PUT', `/admin/cuentas/${ana.cuenta.id}/rol`, jefe.token, { rol: 'dios' })).statusCode, 400);
    assert.ok((await pedir('GET', '/admin/cuentas', jefe.token)).json().items.length >= 3);
    // Un mod que vuelve a entrar sigue siendo mod (el login no pisa el rol).
    assert.equal((await entrar('beto')).cuenta.rol, 'mod');
  });

  await prueba('captura con foto: sin EXIF en disco, aislada entre cuentas, mod la ve, idempotente', async () => {
    const ana = await entrar('ana');
    const otro = await entrar('carla');
    const beto = await entrar('beto'); // mod
    const id = randomUUID();
    const cap = { id, especie: 'Rollizo', largoCm: 32.5, pesoG: 410, fecha: '2026-12-18T12:00:00Z', nota: 'prueba' };
    assert.equal((await pedir('POST', '/capturas', ana.token, cap)).statusCode, 201);
    assert.equal((await pedir('POST', '/capturas', ana.token, cap)).statusCode, 201, 'reintento idempotente');
    assert.equal((await pedir('POST', '/capturas', otro.token, cap)).statusCode, 409, 'id de otra cuenta');
    assert.equal((await pedir('POST', '/capturas', ana.token, { ...cap, id: 'x' })).statusCode, 400);
    assert.equal((await pedir('POST', '/capturas', ana.token, { ...cap, id: randomUUID(), largoCm: -3 })).statusCode, 400);
    const f = await pedir('PUT', `/capturas/${id}/foto`, ana.token, jpeg, { 'content-type': 'image/jpeg' });
    assert.equal(f.statusCode, 200, f.body);
    const enDisco = await readFile(join(fotosDir, ana.cuenta.id, `${id}.jpg`));
    assert.ok(!enDisco.includes(Buffer.from('GPS-LAT')));
    assert.equal((await pedir('PUT', `/capturas/${id}/foto`, ana.token, Buffer.from('no jpeg'), { 'content-type': 'image/jpeg' })).statusCode, 400);
    assert.equal((await pedir('PUT', `/capturas/${id}/foto`, otro.token, jpeg, { 'content-type': 'image/jpeg' })).statusCode, 404);
    assert.equal((await pedir('PUT', `/capturas/${id}/foto`, ana.token, Buffer.alloc(1_700_000, 0xff), { 'content-type': 'image/jpeg' })).statusCode, 413);
    assert.equal((await pedir('GET', `/capturas/${id}/foto`, otro.token)).statusCode, 404, 'otra cuenta no ve la foto');
    const v = await pedir('GET', `/capturas/${id}/foto`, beto.token);
    assert.equal(v.statusCode, 200);
    assert.equal(v.headers['content-type'], 'image/jpeg');
    const lista = (await pedir('GET', '/capturas', ana.token)).json().items;
    assert.equal(lista.length, 1);
    assert.equal(lista[0].largoCm, 32.5);
    assert.equal(lista[0].conFoto, true);
    assert.equal((await pedir('GET', '/capturas', otro.token)).json().items.length, 0);
    assert.equal((await pedir('GET', '/capturas?todas=1', beto.token)).json().items.length, 1);
    assert.equal((await pedir('DELETE', `/capturas/${id}`, otro.token)).statusCode, 404);
    assert.equal((await pedir('DELETE', `/capturas/${id}`, ana.token)).statusCode, 200);
    assert.deepEqual(await readdir(join(fotosDir, ana.cuenta.id)), []);
  });

  await prueba('limite de inicios de sesion por minuto', async () => {
    const a3 = Fastify();
    await a3.register(rateLimit, { global: false });
    await a3.register(async (api) => registrarCuentas(api, { pool, verificar: falso, fotosDir, adminEmails: [] }), { prefix: '/api' });
    const codigos = [];
    for (let i = 0; i < 11; i++) codigos.push((await a3.inject({ method: 'POST', url: '/api/v1/auth/google', payload: { idToken: 'dora' } })).statusCode);
    assert.equal(codigos.filter((c) => c === 200).length, 10);
    assert.equal(codigos.at(-1), 429);
    await a3.close();
  });

  await prueba('sin GOOGLE_CLIENT_IDS el login responde 503', async () => {
    const a2 = Fastify();
    await a2.register(rateLimit, { global: false });
    await a2.register(async (api) => registrarCuentas(api, { pool, verificar: null, fotosDir, adminEmails: [] }), { prefix: '/api' });
    const r = await a2.inject({ method: 'POST', url: '/api/v1/auth/google', payload: { idToken: 'x' } });
    assert.equal(r.statusCode, 503);
    assert.equal(r.json().error.codigo, 'sin_configurar');
    assert.deepEqual((await a2.inject({ method: 'GET', url: '/api/v1/auth/config' })).json(), { googleClientId: null });
    await a2.close();
  });

  await app.close();
  await pool.query('drop table if exists capturas_subidas, solicitudes_ficha, sesiones, cuentas cascade');
  await pool.end();
}

if (fallas) { console.error(`${fallas} prueba(s) fallaron`); process.exit(1); }
console.log('OK: cuentas');
