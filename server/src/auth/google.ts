// Verificación del ID token de Google (RS256) con las claves públicas de Google, sin dependencias.
// Acepta varios client ID (app Android y web): GOOGLE_CLIENT_IDS separados por coma.
import { createPublicKey, createVerify, type JsonWebKey } from 'node:crypto';

const JWKS = 'https://www.googleapis.com/oauth2/v3/certs';
let cache: { claves: Record<string, JsonWebKey>; hasta: number } | null = null;

async function claves(): Promise<Record<string, JsonWebKey>> {
  if (cache && cache.hasta > Date.now()) return cache.claves;
  const r = await fetch(JWKS);
  if (!r.ok) throw new Error(`jwks ${r.status}`);
  const edad = /max-age=(\d+)/.exec(r.headers.get('cache-control') ?? '')?.[1];
  const { keys } = (await r.json()) as { keys: (JsonWebKey & { kid: string })[] };
  cache = { claves: Object.fromEntries(keys.map((k) => [k.kid, k])), hasta: Date.now() + Number(edad ?? 3600) * 1000 };
  return cache.claves;
}

export interface IdentidadGoogle { sub: string; correo: string | null; correoVerificado: boolean; nombre: string | null }

export async function verificarIdToken(idToken: string): Promise<IdentidadGoogle> {
  const partes = idToken.split('.');
  if (partes.length !== 3) throw new Error('token mal formado');
  const [h64, p64, f64] = partes as [string, string, string];
  const cab = JSON.parse(Buffer.from(h64, 'base64url').toString()) as { alg: string; kid: string };
  if (cab.alg !== 'RS256') throw new Error('alg no permitido');
  const jwk = (await claves())[cab.kid];
  if (!jwk) throw new Error('kid desconocido');
  const ok = createVerify('RSA-SHA256').update(`${h64}.${p64}`)
    .verify(createPublicKey({ key: jwk, format: 'jwk' }), Buffer.from(f64, 'base64url'));
  if (!ok) throw new Error('firma inválida');
  const c = JSON.parse(Buffer.from(p64, 'base64url').toString()) as Record<string, unknown>;
  const aud = (process.env.GOOGLE_CLIENT_IDS ?? '').split(',').map((s) => s.trim()).filter(Boolean);
  if (!aud.includes(String(c.aud))) throw new Error('aud no aceptado');
  if (c.iss !== 'accounts.google.com' && c.iss !== 'https://accounts.google.com') throw new Error('iss inválido');
  if (typeof c.exp !== 'number' || c.exp * 1000 < Date.now() - 60_000) throw new Error('token vencido');
  return {
    sub: String(c.sub),
    correo: typeof c.email === 'string' ? c.email.toLowerCase() : null,
    correoVerificado: c.email_verified === true,
    nombre: typeof c.name === 'string' ? c.name : null,
  };
}
