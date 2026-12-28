import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'url'
import UnoCSS from 'unocss/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

import { writeFileSync } from 'fs'
import { resolve } from 'path'

function formatVersion(date = new Date()) {
  const pad = (n) => String(n).padStart(2, '0')
  return (
    date.getFullYear() + pad(date.getMonth() + 1) + pad(date.getDate()) + pad(date.getHours()) + pad(date.getMinutes())
  )
}

const APP_VERSION = process.env.APP_VERSION || formatVersion()

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd())

  return {
    define: {
      __APP_VERSION__: JSON.stringify(APP_VERSION)
    },
    plugins: [
      vue(),
      UnoCSS(),
      Components({ dirs: [], dts: false, resolvers: [ElementPlusResolver({ directives: false })] }),

      {
        name: 'generate-version-json',
        apply: 'build',
        closeBundle() {
          const content = JSON.stringify({
            version: APP_VERSION,
            buildTime: new Date().toISOString()
          })
          writeFileSync(resolve(__dirname, 'dist/version.json'), content, 'utf-8')
        }
      }
    ],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url))
      }
    },
    server: {
      https: false,
      port: 18081,
      host: '127.0.0.1',
      strictPort: true,

      proxy: {
        '/lfs': { target: 'http://127.0.0.1:' + (process.env.LOCAL_API_PORT || 18080) },
        '/api': {
          target: 'http://127.0.0.1:' + (process.env.LOCAL_API_PORT || 18080),
          changeOrigin: true,
          secure: false,
          rewrite: (path) => path.replace(/^\/api/, '')
        },
        '/ws': {
          ws: true,
          target: 'ws://127.0.0.1:' + (process.env.LOCAL_API_PORT || 18080),
          changeOrigin: true,
          secure: false,
          rewrite: (path) => path.replace(/^\/ws/, '/websocket')
        }
      }
    },
    build: {
      target: 'es2015',
      cssTarget: 'chrome78',
      rollupOptions: {
        output: {
          manualChunks: {
            framework: ['vue', 'vue-router', 'vue-i18n', 'axios', 'dayjs', 'qs']
          }
        }
      }
    }
  }
})
