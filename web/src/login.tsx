// Ingreso: Google o correo y contraseña. Por ahora en MODO DEMOSTRACIÓN (sin servidor de cuentas):
// la sesión y los datos quedan solo en este navegador. El diseño real está en docs/server-cuentas.md.
import { useState } from 'preact/hooks';
import { entrar } from './store';

const correoValido = (s: string) => /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(s);

export function Ingreso({ cerrar, alEntrar }: { cerrar: () => void; alEntrar: () => void }) {
  const [modo, setModo] = useState<'entrar' | 'crear'>('entrar');
  const [email, setEmail] = useState('');
  const [clave, setClave] = useState('');
  const [clave2, setClave2] = useState('');
  const [error, setError] = useState('');
  const [aviso, setAviso] = useState('');

  const enviar = (e: Event) => {
    e.preventDefault();
    setError('');
    if (!correoValido(email)) return setError('Revisa el correo: no parece válido.');
    if (clave.length < 8) return setError('La contraseña debe tener al menos 8 caracteres.');
    if (modo === 'crear' && clave !== clave2) return setError('Las contraseñas no coinciden.');
    if (modo === 'crear') setAviso('En la versión con servidor te llegará un correo para confirmar la cuenta.');
    entrar(email.trim().toLowerCase(), 'correo');
    alEntrar();
  };

  const google = () => {
    // Demo: en la versión real, el botón oficial de Google entrega un token que valida /api/v1/auth/google.
    entrar('demo.google@gmail.com', 'google');
    alEntrar();
  };

  return (
    <div class="velo" onClick={(e) => e.target === e.currentTarget && cerrar()}>
      <div class="hoja ingreso" role="dialog" aria-modal="true" aria-labelledby="t-ingreso">
        <button type="button" class="cerrar" onClick={cerrar} aria-label="Cerrar">×</button>
        <h2 id="t-ingreso">{modo === 'entrar' ? 'Ingresar' : 'Crear cuenta'}</h2>
        <p class="tenue">Una sola cuenta para la app y la web.</p>
        <button type="button" class="btn btn-google" onClick={google}>
          <svg viewBox="0 0 48 48" width="20" height="20" aria-hidden="true">
            <path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3.1 0 5.8 1.2 7.9 3l5.7-5.7C34 6.1 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.4-.4-3.5z" />
            <path fill="#FF3D00" d="m6.3 14.7 6.6 4.8C14.7 15.1 19 12 24 12c3.1 0 5.8 1.2 7.9 3l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z" />
            <path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2C29.2 35.1 26.7 36 24 36c-5.2 0-9.6-3.3-11.3-7.9l-6.5 5C9.5 39.6 16.2 44 24 44z" />
            <path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3c-.8 2.2-2.2 4.2-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z" />
          </svg>
          Continuar con Google
        </button>
        <div class="separador"><span>o con tu correo</span></div>
        <form onSubmit={enviar} noValidate>
          <label for="ing-email">Correo</label>
          <input id="ing-email" type="email" autocomplete="email" value={email} onInput={(e) => setEmail(e.currentTarget.value)} required />
          <label for="ing-clave">Contraseña</label>
          <input id="ing-clave" type="password" autocomplete={modo === 'crear' ? 'new-password' : 'current-password'} value={clave} onInput={(e) => setClave(e.currentTarget.value)} required />
          {modo === 'crear' && (
            <>
              <label for="ing-clave2">Repite la contraseña</label>
              <input id="ing-clave2" type="password" autocomplete="new-password" value={clave2} onInput={(e) => setClave2(e.currentTarget.value)} required />
            </>
          )}
          {error && <p class="error" role="alert">{error}</p>}
          {aviso && <p class="tenue">{aviso}</p>}
          <button type="submit" class="btn btn-primario">{modo === 'entrar' ? 'Ingresar' : 'Crear cuenta'}</button>
        </form>
        <p class="cambiar">
          {modo === 'entrar' ? '¿Primera vez? ' : '¿Ya tienes cuenta? '}
          <button type="button" class="enlace" onClick={() => { setModo(modo === 'entrar' ? 'crear' : 'entrar'); setError(''); }}>
            {modo === 'entrar' ? 'Crear cuenta' : 'Ingresar'}
          </button>
        </p>
        <p class="demo-nota">Versión de demostración: aún no hay servidor de cuentas, así que tu sesión y lo que guardes quedan solo en este navegador. No uses tu contraseña real.</p>
      </div>
    </div>
  );
}
