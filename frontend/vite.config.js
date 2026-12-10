import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const backend = process.env.API_PROXY || 'http://localhost:8090'
export default defineConfig({
  plugins: [vue()],
  server: {
    proxy: {
      '/api': backend,
      '^/images/(bouquet|field|vase|jewelry|banner)\\.jpg$': {
        target: backend,
        rewrite: path => path.replace('/images/', '/api/photos/'),
      },
    },
  },
})
