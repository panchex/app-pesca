import { defineConfig, type Plugin } from 'vite';

// CSP del sitio construido (en desarrollo no, porque Vite usa scripts en línea y websockets).
// El servidor debe mandar además la misma política como cabecera, con frame-ancestors (docs/web-propuesta.md §7).
const CSP = [
  "default-src 'self'",
  "script-src 'self'",
  "style-src 'self'",
  "img-src 'self' data: blob: https://tiles.openfreemap.org",
  "font-src 'self'",
  "connect-src 'self' https://tiles.openfreemap.org",
  "worker-src 'self' blob:",
  "child-src blob:",
  "object-src 'none'",
  "base-uri 'self'",
  "form-action 'self'",
].join('; ');

const csp = (): Plugin => ({
  name: 'csp',
  apply: 'build',
  transformIndexHtml: (html) =>
    html.replace('<meta charset="utf-8" />', `<meta charset="utf-8" />\n    <meta http-equiv="Content-Security-Policy" content="${CSP}" />`),
});

// base './': el sitio funciona servido en la raíz del dominio o bajo cualquier ruta.
export default defineConfig({
  base: './',
  plugins: [csp()],
  esbuild: { jsx: 'automatic', jsxImportSource: 'preact' },
  server: {
    // La web importa el catálogo de especies de la app (../data) como respaldo: en desarrollo hay que permitirlo.
    fs: { allow: ['..'] },
    // En desarrollo, /api y /datos van a un servidor local (o al que diga VITE_PROXY).
    proxy: {
      '/api': process.env.VITE_PROXY ?? 'http://127.0.0.1:8080',
      '/datos': process.env.VITE_PROXY ?? 'http://127.0.0.1:8081',
    },
  },
  build: { outDir: 'dist', chunkSizeWarningLimit: 1200 },
});
