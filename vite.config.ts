import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import path from 'path';
import {defineConfig} from 'vite';

export default defineConfig(() => {
  return {
    plugins: [
      react(),
      tailwindcss(),
      {
        name: 'apk-mime-headers',
        configureServer(server) {
          server.middlewares.use('/downloads', (req, res, next) => {
            if (req.url) {
              const cleanPath = req.url.split('?')[0];
              if (cleanPath.endsWith('.apk')) {
                const filename = path.basename(cleanPath);
                res.setHeader('Content-Type', 'application/vnd.android.package-archive');
                res.setHeader('Content-Disposition', `attachment; filename="${filename}"`);
              }
            }
            next();
          });
        },
        configurePreviewServer(server) {
          server.middlewares.use('/downloads', (req, res, next) => {
            if (req.url) {
              const cleanPath = req.url.split('?')[0];
              if (cleanPath.endsWith('.apk')) {
                const filename = path.basename(cleanPath);
                res.setHeader('Content-Type', 'application/vnd.android.package-archive');
                res.setHeader('Content-Disposition', `attachment; filename="${filename}"`);
              }
            }
            next();
          });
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
