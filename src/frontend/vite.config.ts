import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const proxy = { '/api': process.env.FORUM_API_PROXY || 'http://127.0.0.1:8080' }
export default defineConfig({
  plugins: [vue()],
  server: { host: 'localhost', port: 5173, strictPort: true, proxy },
  preview: { proxy },
})
