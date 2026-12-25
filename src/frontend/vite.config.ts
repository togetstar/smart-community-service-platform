import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const backend = {
  local: 'http://127.0.0.1:8080',
  dev: 'http://124.223.208.74:8090',
}

export default defineConfig(({ mode, command }) => {
  // Playwright supplies its own backend. Only explicit dev mode uses the shared server.
  const target = process.env.FORUM_API_PROXY || (mode === 'dev' ? backend.dev : backend.local)
  const proxy = { '/api': target }
  if (command === 'serve' && mode !== 'test') {
    console.info(`[Vite] /api -> ${target}`)
  }
  return {
    plugins: [vue()],
    server: { host: '127.0.0.1', port: 5173, strictPort: true, proxy },
    preview: { proxy },
  }
})
