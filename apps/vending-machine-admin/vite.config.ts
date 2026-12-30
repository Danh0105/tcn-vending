import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

// The browser preview and APK use the exact same kiosk files.
const kioskDir = fileURLToPath(new URL('../android-vending/uart-readonly/assets/kiosk/', import.meta.url))
const kioskFiles = ['index.html', 'logo.png']

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), {
    name: 'kido-kiosk-preview',
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        const name = req.url?.split('?')[0].replace(/^\/kiosk\//, '')
        if (!req.url?.startsWith('/kiosk/') || !name || !kioskFiles.includes(name)) return next()
        res.setHeader('Content-Type', name.endsWith('.png') ? 'image/png' : 'text/html; charset=utf-8')
        res.end(readFileSync(kioskDir + name))
      })
    },
    generateBundle() {
      for (const name of kioskFiles) this.emitFile({ type: 'asset', fileName: 'kiosk/' + name, source: readFileSync(kioskDir + name) })
    },
  }],
})
