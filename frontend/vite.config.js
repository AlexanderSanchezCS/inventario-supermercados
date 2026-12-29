import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// En desarrollo, estas rutas equivalen a las de nginx.conf.
const nodos = Object.fromEntries([1, 2, 3, 4].map((n) => [
  `/nodos/${n}/`,
  { target: `http://127.0.0.1:${8080 + n}`, rewrite: (ruta) => ruta.replace(`/nodos/${n}/`, '/') },
]))

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      ...nodos,
      '/catalogo/': { target: 'http://127.0.0.1:8086', rewrite: (ruta) => ruta.replace('/catalogo/', '/') },
      '/inventario/': { target: 'http://127.0.0.1:8085', rewrite: (ruta) => ruta.replace('/inventario/', '/') },
      '/ws': { target: 'ws://127.0.0.1:15674', ws: true },
    },
  },
})
