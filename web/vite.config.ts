import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// In development the app calls /api on its own origin and Vite forwards it to the Spring Boot backend.
// A production build calls VITE_API_URL instead (see .env.example).
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': { target: 'http://localhost:8081', changeOrigin: true },
    },
  },
})
