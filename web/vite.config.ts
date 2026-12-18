import tailwindcss from '@tailwindcss/vite';
import { defineConfig, loadEnv } from 'vite';
import vue from '@vitejs/plugin-vue';
export default defineConfig(({ mode }) => ({
  plugins: [vue(), tailwindcss()],
  optimizeDeps: { include: ['pdfjs-dist/legacy/build/pdf.mjs'] },
  worker: { format: 'es' },
  server: {
    proxy: {
      '/api': {
        target: loadEnv(mode, '.', 'VITE_').VITE_API_TARGET || 'http://127.0.0.1:8080',
        changeOrigin: true,
        configure(proxy) {
          proxy.on('proxyReq', (upstream, request) => {
            if (request.headers.origin === `http://${request.headers.host}`
              && /^(127\.0\.0\.1|localhost):\d+$/.test(request.headers.host ?? '')) {
              upstream.removeHeader('origin');
            }
          });
        },
      },
    },
  },
}));
