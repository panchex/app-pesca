/** Botón "ir al spot" (RF-10.4): abre Waze o Google Maps. Es una acción explícita del usuario. */
export function wazeUrl(lat: number, lon: number): string {
  return `https://waze.com/ul?ll=${lat.toFixed(6)},${lon.toFixed(6)}&navigate=yes`;
}
export function googleMapsUrl(lat: number, lon: number): string {
  return `https://www.google.com/maps/dir/?api=1&destination=${lat.toFixed(6)},${lon.toFixed(6)}`;
}
