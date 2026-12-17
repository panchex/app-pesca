// Todo lo que cambia entre ambientes o según decisiones del dueño, en un solo lugar.

/** Nombre del producto: aún sin elegir (ver docs/web-propuesta.md). Cambiarlo aquí lo cambia en toda la web. */
export const NOMBRE = 'App de pesca';

/**
 * Mapa en línea. OpenFreeMap es el mismo proveedor que usa la app (sin clave, datos OSM).
 * Si no responde (o la página corre donde no puede pedirlo), la web usa el mapa base propio de regiones.
 */
export const ESTILO_MAPA = 'https://tiles.openfreemap.org/styles/liberty';

/** Mapa base sin conexión (regiones de Chile, OSM), servido junto a la web. */
export const MAPA_BASE_LOCAL = 'base/chile-regiones.geojson';

/** Límites de Chile continental para encuadrar el mapa: [oeste, sur, este, norte]. */
export const CHILE: [number, number, number, number] = [-76.5, -56.2, -66.2, -17.3];

/** Repositorio público (licencia MIT). */
export const REPO = 'https://github.com/panchex/app-pesca';
