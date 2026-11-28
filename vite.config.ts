import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import fs from 'fs';
import path from 'path';
import {defineConfig} from 'vite';

function createDownloadsMiddleware(baseDir: string) {
  return (req: any, res: any, next: any) => {
    if (!req.url) return next();
    const cleanPath = req.url.split('?')[0];
    const safeName = path.basename(cleanPath);
    if (!safeName || safeName === '.' || safeName === '..') return next();
    const filePath = path.join(baseDir, safeName);
    if (!fs.existsSync(filePath) || !fs.statSync(filePath).isFile()) {
      if (safeName.endsWith('.apk') || safeName.endsWith('.json')) {
        res.statusCode = 404;
        res.setHeader('Content-Type', 'application/json; charset=utf-8');
        res.end(JSON.stringify({error: 'Download artifact not found', file: safeName}));
        return;
      }
      return next();
    }
    const stat = fs.statSync(filePath);
    if (safeName.endsWith('.apk')) {
      res.setHeader('Content-Type', 'application/vnd.android.package-archive');
      res.setHeader('Content-Disposition', `attachment; filename="${safeName}"`);
    } else if (safeName.endsWith('.json')) {
      res.setHeader('Content-Type', 'application/json; charset=utf-8');
    }
    res.setHeader('Content-Length', stat.size.toString());
    res.setHeader('Cache-Control', 'no-cache');
    res.statusCode = 200;
    if (req.method === 'HEAD') {
      res.end();
      return;
    }
    fs.createReadStream(filePath).pipe(res);
  };
}

export default defineConfig(() => {
  return {
    plugins: [
      react(),
      tailwindcss(),
      {
        name: 'apk-mime-headers',
        configureServer(server) {
          server.middlewares.use(
            '/downloads',
            createDownloadsMiddleware(path.resolve(__dirname, 'public/downloads')),
          );
        },
        configurePreviewServer(server) {
          server.middlewares.use(
            '/downloads',
            createDownloadsMiddleware(path.resolve(__dirname, 'dist/downloads')),
          );
        },
      },
    ],
    resolve: {
      alias: {
        '@': path.resolve(__dirname, '.'),
      },
    },
    server: {
      // HMR is disabled in AI Studio via DISABLE_HMR env var.
      // Do not modify—file watching is disabled to prevent flickering during agent edits.
      hmr: process.env.DISABLE_HMR !== 'true',
      // Disable file watching when DISABLE_HMR is true to save CPU during agent edits.
      watch: process.env.DISABLE_HMR === 'true' ? null : {},
    },
  };
});
