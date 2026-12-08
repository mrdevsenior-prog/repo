import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', 'AUDIT_');
  const proxy = { '/api': { target: env.AUDIT_BACKEND_URL || 'http://127.0.0.1:8080' } };

  return {
    plugins: [react()],
    resolve: { tsconfigPaths: true },
    server: { host: '127.0.0.1', port: 4200, proxy },
    preview: { host: '127.0.0.1', proxy },
    build: { outDir: 'dist/audit-query/browser' },
  };
});
