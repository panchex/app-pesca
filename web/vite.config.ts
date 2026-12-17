import { defineConfig } from 'vite';

// base './': el sitio funciona servido en la raíz del dominio o bajo cualquier ruta.
export default defineConfig({
  base: './',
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
