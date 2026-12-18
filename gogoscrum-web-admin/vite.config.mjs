import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'url'
import UnoCSS from 'unocss/vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd())

  return {
    base: '/admin/',
    plugins: [vue(), UnoCSS()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url))
      }
    },
    server: {
      https: false,
      port: 18082,
      host: '127.0.0.1',
      strictPort: true,
      proxy: {
        '/lfs': { target: 'http://127.0.0.1:' + (process.env.LOCAL_API_PORT || 18080) },
        '/api': {
          target: 'http://127.0.0.1:' + (process.env.LOCAL_API_PORT || 18080),
          changeOrigin: true,
          secure: false,
          rewrite: (path) => path.replace(/^\/api/, '')
        }
      }
    },
    build: {
      target: 'es2015',
      cssTarget: 'chrome78'
    }
  }
})
