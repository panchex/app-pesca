// Sesión y datos del panel en MODO DEMOSTRACIÓN: todo queda en este navegador (localStorage).
// Cuando exista la API de cuentas (docs/server-cuentas.md), este módulo se reemplaza por llamadas a
// /api/v1/auth/* y /api/v1/sync/*, con las mismas funciones hacia la interfaz.
import { signal, type Signal } from './signal';
import type { Catch, Lure, Spot } from './types';

export interface Sesion {
  email: string;
  nombre: string;
  /** cómo inició sesión: correo y contraseña, o Google */
  metodo: 'correo' | 'google';
  /** cuenta de Google vinculada (si entró con correo y después vinculó) */
  googleVinculado: string | null;
  demo: true;
}

const K_SESION = 'pesca.sesion';
const leer = <T>(k: string, d: T): T => {
  try {
    const v = localStorage.getItem(k);
    return v ? (JSON.parse(v) as T) : d;
  } catch {
    return d;
  }
};
const guardar = (k: string, v: unknown) => {
  try {
    if (v === null) localStorage.removeItem(k);
    else localStorage.setItem(k, JSON.stringify(v));
  } catch {
    /* sin almacenamiento: la demo funciona igual mientras la página esté abierta */
  }
};

export const sesion: Signal<Sesion | null> = signal(leer<Sesion | null>(K_SESION, null));
sesion.subscribe((s) => guardar(K_SESION, s));

export function entrar(email: string, metodo: Sesion['metodo']) {
  const nombre = email.split('@')[0];
  sesion.set({ email, nombre, metodo, googleVinculado: metodo === 'google' ? email : null, demo: true });
  cargarDatos();
}
export function salir() {
  sesion.set(null);
}
export function vincularGoogle(cuentaGoogle: string) {
  const s = sesion.get();
  if (s) sesion.set({ ...s, googleVinculado: cuentaGoogle });
}

// ---- datos del usuario (por correo, para que dos cuentas de prueba no se mezclen) ----
interface Datos {
  spots: Spot[];
  capturas: Catch[];
  equipo: Lure[];
}
const vacio = (): Datos => ({ spots: [], capturas: [], equipo: [] });
export const datos: Signal<Datos> = signal(vacio());

const kDatos = () => `pesca.datos.${sesion.get()?.email ?? '-'}`;
function cargarDatos() {
  datos.set(sesion.get() ? leer<Datos>(kDatos(), vacio()) : vacio());
}
cargarDatos();
datos.subscribe((d) => sesion.get() && guardar(kDatos(), d));

export const nuevoId = () =>
  (crypto.randomUUID?.() ?? `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`);

type Coleccion = keyof Datos;
export function upsert<C extends Coleccion>(c: C, item: Datos[C][number]) {
  const d = datos.get();
  const lista = d[c] as Datos[C][number][];
  const i = lista.findIndex((x) => x.id === item.id);
  const nueva = i >= 0 ? lista.map((x, j) => (j === i ? item : x)) : [...lista, item];
  datos.set({ ...d, [c]: nueva });
}
export function borrar(c: Coleccion, id: string) {
  const d = datos.get();
  const next: Datos = { ...d, [c]: (d[c] as { id: string }[]).filter((x) => x.id !== id) } as Datos;
  // Igual que la app: borrar un spot deja sus capturas sin spot; borrar equipo no borra capturas.
  if (c === 'spots') next.capturas = next.capturas.map((x) => (x.spotId === id ? { ...x, spotId: null } : x));
  datos.set(next);
}

/** Carga datos de muestra (marcados EJEMPLO) para ver el panel con contenido. */
export function cargarEjemplo() {
  const t = Date.now();
  const s1: Spot = { id: nuevoId(), name: 'EJEMPLO: playa del lago', lat: -41.31, lon: -72.95, waterType: 'lago', fishingType: 'lago_playa', notes: 'Dato de ejemplo', origin: 'propio', createdAt: t, updatedAt: t };
  const s2: Spot = { id: nuevoId(), name: 'EJEMPLO: roca del muelle', lat: -41.49, lon: -72.97, waterType: 'mar', fishingType: 'mar_roca', origin: 'propio', createdAt: t, updatedAt: t };
  const e1: Lure = { id: nuevoId(), name: 'Cuchara plateada 10 g', kind: 'senuelo', type: 'Cuchara', color: 'Plata', weightG: 10, createdAt: t };
  const e2: Lure = { id: nuevoId(), name: 'Caña spinning 2,1 m', kind: 'cana', spec: 'Acción media', createdAt: t };
  const e3: Lure = { id: nuevoId(), name: 'Conjunto lago', kind: 'conjunto', favorite: true, fishingTypes: ['lago_playa', 'lago_roca'], createdAt: t };
  const c1: Catch = { id: nuevoId(), spotId: s1.id, time: t - 86400000 * 3, timeSource: 'manual', speciesId: 'trucha-arcoiris', lengthCm: 42, weightKg: 1.1, setId: e3.id, lure: e1.name, notes: 'Dato de ejemplo', createdAt: t };
  datos.set({ spots: [s1, s2], capturas: [c1], equipo: [e1, e2, e3] });
}
