import tailwindcss from '@tailwindcss/vite';
import { defineConfig, loadEnv } from 'vite';
import vue from '@vitejs/plugin-vue';
import { cpSync, createReadStream, existsSync, statSync } from 'node:fs';
import { extname, join, resolve, sep } from 'node:path';
import type { Plugin } from 'vite';

function pdfjsAssets(): Plugin {
  const assets = [
    ['/pdfjs/cmaps/', 'cmaps'],
    ['/pdfjs/standard_fonts/', 'standard_fonts'],
  ] as const;
  const types: Record<string, string> = {
    '.bcmap': 'application/octet-stream',
    '.pfb': 'application/octet-stream',
    '.ttf': 'font/ttf',
  };
  let root = process.cwd();
  let outDir = 'dist';
  return {
    name: 'pdfjs-assets',
    configResolved(config) {
      root = config.root;
      outDir = config.build.outDir;
    },
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        const path = (req.url ?? '').split('?')[0];
        for (const [prefix, folder] of assets) {
          if (!path.startsWith(prefix)) continue;
          const source = resolve(root, 'node_modules/pdfjs-dist', folder);
          const file = resolve(source, decodeURIComponent(path.slice(prefix.length)));
          if (!file.startsWith(source + sep) || !existsSync(file) || !statSync(file).isFile()) return next();
          res.setHeader('Content-Type', types[extname(file)] ?? 'application/octet-stream');
          createReadStream(file).pipe(res);
          return;
        }
        next();
      });
    },
    writeBundle() {
      for (const [, folder] of assets) {
        cpSync(join(root, 'node_modules/pdfjs-dist', folder), resolve(root, outDir, 'pdfjs', folder), {
          recursive: true,
        });
      }
    },
  };
}

export default defineConfig(({ mode }) => ({
  plugins: [vue(), tailwindcss(), pdfjsAssets()],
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
