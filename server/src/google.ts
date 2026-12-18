// Verificación del ID token de Google (inicio de sesión con Google desde la app y la web).
// Sin dependencias: RS256 con node:crypto y las claves públicas de Google (JWKS), en caché.
import { createPublicKey, verify as verificarFirma, type JsonWebKey } from 'node:crypto';

export type IdentidadGoogle = { sub: string; email: string | null; nombre: string | null };
export type VerificadorGoogle = (idToken: string) => Promise<IdentidadGoogle>;

export class TokenInvalido extends Error {}

const EMISORES = new Set(['accounts.google.com', 'https://accounts.google.com']);
const JWKS_URL = 'https://www.googleapis.com/oauth2/v3/certs';

function b64url(s: string): Buffer {
  return Buffer.from(s.replace(/-/g, '+').replace(/_/g, '/'), 'base64');
}

/**
 * @param audiencias client IDs aceptados en `aud` (el ID de cliente web que usa la app como serverClientId).
 * @param claves devuelve las claves por `kid`; en producción, las de Google con caché.
 */
export function verificadorGoogle(
  audiencias: string[],
  claves: (kid: string) => Promise<JsonWebKey | null> = clavesGoogle(),
  ahora: () => number = () => Date.now(),
): VerificadorGoogle {
  const auds = new Set(audiencias.map((a) => a.trim()).filter(Boolean));
  return async (idToken: string) => {
    const partes = idToken.split('.');
    if (partes.length !== 3) throw new TokenInvalido('formato');
    let cab: any, datos: any;
    try {
      cab = JSON.parse(b64url(partes[0]).toString('utf8'));
      datos = JSON.parse(b64url(partes[1]).toString('utf8'));
    } catch {
      throw new TokenInvalido('formato');
    }
    if (cab.alg !== 'RS256' || typeof cab.kid !== 'string') throw new TokenInvalido('algoritmo');
    const jwk = await claves(cab.kid);
    if (!jwk) throw new TokenInvalido('clave desconocida');
    const ok = verificarFirma(
      'RSA-SHA256',
      Buffer.from(`${partes[0]}.${partes[1]}`),
      createPublicKey({ key: jwk, format: 'jwk' }),
      b64url(partes[2]),
    );
    if (!ok) throw new TokenInvalido('firma');
    if (!EMISORES.has(datos.iss)) throw new TokenInvalido('emisor');
    const aud = Array.isArray(datos.aud) ? datos.aud : [datos.aud];
    if (!aud.some((a: unknown) => typeof a === 'string' && auds.has(a))) throw new TokenInvalido('audiencia');
    const s = ahora() / 1000;
    if (typeof datos.exp !== 'number' || datos.exp < s - 60) throw new TokenInvalido('vencido');
    if (typeof datos.iat === 'number' && datos.iat > s + 300) throw new TokenInvalido('fecha futura');
    if (typeof datos.sub !== 'string' || !datos.sub) throw new TokenInvalido('sin sub');
    const email = typeof datos.email === 'string' && datos.email_verified === true ? datos.email.toLowerCase() : null;
    const nombre = typeof datos.name === 'string' ? datos.name.slice(0, 120) : null;
    return { sub: datos.sub, email, nombre };
  };
}

/** Claves públicas de Google con caché según Cache-Control (mínimo 5 min, máximo 1 día). */
export function clavesGoogle(url = JWKS_URL): (kid: string) => Promise<JsonWebKey | null> {
  let cache: { desde: number; hasta: number; claves: Map<string, JsonWebKey> } | null = null;
  const cargar = async () => {
    const r = await fetch(url, { signal: AbortSignal.timeout(5000) });
    if (!r.ok) throw new Error(`JWKS de Google: HTTP ${r.status}`);
    const j = (await r.json()) as { keys?: (JsonWebKey & { kid?: string })[] };
    const m = /max-age=(\d+)/.exec(r.headers.get('cache-control') ?? '');
    const seg = Math.min(86_400, Math.max(300, m ? Number(m[1]) : 3600));
    cache = { desde: Date.now(), hasta: Date.now() + seg * 1000, claves: new Map((j.keys ?? []).filter((k) => k.kid).map((k) => [k.kid!, k])) };
  };
  return async (kid) => {
    if (!cache || Date.now() > cache.hasta) await cargar();
    // Google rota las claves: si el kid no está, se recarga (como mucho una vez por minuto).
    if (!cache!.claves.has(kid) && Date.now() - cache!.desde > 60_000) await cargar();
    return cache!.claves.get(kid) ?? null;
  };
}
