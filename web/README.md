# web/

Página web de la app de pesca: portada día/noche, campanita de avisos públicos, mapa de spots públicos y panel.
Propuesta completa y decisiones abiertas: [`docs/web-propuesta.md`](../docs/web-propuesta.md).

## Uso

```sh
cd web
npm ci
npm run dev       # http://localhost:5173; /api y /datos van a 127.0.0.1:8080/8081 (o a VITE_PROXY)
npm run build     # deja el sitio estático en web/dist
npm run preview
```

`VITE_PROXY=https://<dominio> npm run dev` usa los datos del servidor real.

## Datos

- Spots públicos: `/datos/spots-web` (solo los públicos, con `nombreWeb`; se valida todo). Sin versión vigente, usa `public/ejemplos/spots-publicos.json` (EJEMPLO, NO REAL).
- Avisos: `/datos/avisos-publicos`. Sin datos, usa `public/ejemplos/avisos.json` (EJEMPLO).
- Especies: `/datos/especies` o, si no responde, `data/species/catalog.json`.
- Mapa base de respaldo: `npm run zonas -- <chile-zonas.json>` regenera `public/base/chile-regiones.geojson`.

## Modo demostración

Todavía no hay cuentas en el servidor. Ingresar y el panel guardan solo en `localStorage` de ese navegador.
