// Tokens opacos. En la base solo se guarda su HMAC con SESSION_PEPPER (variable de entorno, nunca en el repo).
import { createHmac, randomBytes, randomInt } from 'node:crypto';

export const ACCESO_MIN = 15;
export const REFRESCO_DIAS = 90;

export function nuevoToken(): string {
  return randomBytes(32).toString('base64url');
}

export function hashToken(token: string): string {
  const pepper = process.env.SESSION_PEPPER;
  if (!pepper) throw new Error('falta SESSION_PEPPER');
  return createHmac('sha256', pepper).update(token).digest('base64url');
}

/** Código de 6 dígitos para verificar correo o restablecer contraseña. */
export function nuevoCodigo(): string {
  return String(randomInt(0, 1_000_000)).padStart(6, '0');
}
