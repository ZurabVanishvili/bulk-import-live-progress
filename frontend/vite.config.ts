import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// In development the backend runs on :8082 (docker compose) or wherever BACKEND_URL points.
const backend = process.env.BACKEND_URL ?? 'http://localhost:8082'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: backend },
      '/ws': { target: backend.replace(/^http/, 'ws'), ws: true },
    },
  },
})
