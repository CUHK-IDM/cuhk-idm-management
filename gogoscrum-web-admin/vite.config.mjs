import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'url'
import UnoCSS from 'unocss/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd())

  return {
    base: '/admin/',
    plugins: [
      vue(), UnoCSS(),
      Components({ dirs: [], dts: false, resolvers: [ElementPlusResolver({ directives: false })] })
    ],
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
