import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => ({
  plugins: [react()],
  server: {
    // Standalone Vite asks Windows for a free port; the launcher passes its checked port.
    port: 0,
    proxy: {
      '/api': 'http://127.0.0.1:' + (loadEnv(mode, '.', 'VITE_').VITE_WEBTEST_BACKEND_PORT || '9000')
    }
  }
}));
