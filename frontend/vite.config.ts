import { loadEnv } from 'vite'
import { defineConfig } from 'vitest/config'

export default defineConfig(({ command, mode }) => {
  const target = loadEnv(mode, process.cwd(), 'API_PROXY_').API_PROXY_TARGET
  if (command === 'serve' && !process.env.VITEST && !target) {
    throw new Error('Definí API_PROXY_TARGET con la URL del backend.')
  }

  return {
    server: {
      host: '127.0.0.1',
      port: 5173,
      strictPort: true,
      proxy: target ? { '/api': { target } } : undefined,
    },
    test: {
      environment: 'jsdom',
      include: ['src/**/*.test.tsx'],
      reporters: ['default', 'junit'],
      outputFile: { junit: 'test-results/vitest.xml' },
    },
  }
})
