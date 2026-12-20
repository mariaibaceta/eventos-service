import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig(({ command }) => ({
  plugins: [react()],
  // Publicado detrás del API Gateway: stage prod, rutas /app
  base: command === 'build' ? '/prod/app/' : '/',
  server: {
    port: 5173,
    strictPort: true,
    // En local, el BFF queda en el mismo origen que el frontend, igual que en el API Gateway
    proxy: { '/bff': 'http://localhost:8081' },
  },
  test: { environment: 'jsdom', globals: true },
}))
