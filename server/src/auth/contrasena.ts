// Contraseñas con scrypt de node:crypto (sin dependencias). Formato: scrypt$N$r$p$sal$hash (base64url).
import { randomBytes, scrypt as scryptCb, timingSafeEqual } from 'node:crypto';
import { promisify } from 'node:util';

const scrypt = promisify(scryptCb) as (p: string, s: Buffer, len: number, o: object) => Promise<Buffer>;
const N = 2 ** 15, R = 8, P = 1, LARGO = 32;

export async function hashear(clave: string): Promise<string> {
  const sal = randomBytes(16);
  const h = await scrypt(clave.normalize('NFKC'), sal, LARGO, { N, r: R, p: P, maxmem: 64 * 1024 * 1024 });
  return ['scrypt', N, R, P, sal.toString('base64url'), h.toString('base64url')].join('$');
}

export async function verificar(clave: string, guardado: string): Promise<boolean> {
  const [alg, n, r, p, sal, hash] = guardado.split('$');
  if (alg !== 'scrypt' || !sal || !hash) return false;
  const esperado = Buffer.from(hash, 'base64url');
  const h = await scrypt(clave.normalize('NFKC'), Buffer.from(sal, 'base64url'), esperado.length, {
    N: Number(n), r: Number(r), p: Number(p), maxmem: 64 * 1024 * 1024,
  });
  return timingSafeEqual(h, esperado);
}

/** Reglas mínimas: 8 caracteres o más. Sin reglas de símbolos (NIST 800-63B). */
export function claveValida(clave: unknown): clave is string {
  return typeof clave === 'string' && clave.length >= 8 && clave.length <= 200;
}
