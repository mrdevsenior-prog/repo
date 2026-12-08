import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

const proxy = { '/api': { target: 'http://127.0.0.1:8080' } };

export default defineConfig({
  plugins: [react()],
  server: { host: '127.0.0.1', port: 4200, proxy },
  preview: { host: '127.0.0.1', proxy },
  build: { outDir: 'dist/audit-query/browser' },
});
