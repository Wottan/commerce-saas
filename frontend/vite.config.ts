import { readFileSync } from 'node:fs'
import { createLogger, loadEnv } from 'vite'
import { defineConfig } from 'vitest/config'

export default defineConfig(({ command, mode }) => {
  const target = loadEnv(mode, process.cwd(), 'API_PROXY_').API_PROXY_TARGET
  if (command === 'serve' && !process.env.VITEST && !target) {
    throw new Error('Definí API_PROXY_TARGET con la URL del backend.')
  }
  const cert = process.env.APP_TLS_CERT
  const key = process.env.APP_TLS_KEY
  if (Boolean(cert) !== Boolean(key)) {
    throw new Error('Definí APP_TLS_CERT y APP_TLS_KEY juntos.')
  }
  const logger = createLogger()
  const logError = logger.error
  logger.error = (message, options) => {
    if (message.includes('/login/oauth2/code/commerce')) {
      logError('Error del proxy en el retorno OIDC.')
      return
    }
    logError(message, options)
  }

  return {
    customLogger: logger,
    plugins: [{
      name: 'commerce-csp',
      apply: 'build',
      transformIndexHtml: () => [{
        tag: 'meta',
        attrs: {
          'http-equiv': 'Content-Security-Policy',
          content: "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; " +
            "connect-src 'self'; manifest-src 'self'; worker-src 'self'; base-uri 'none'; form-action 'self'",
        },
        injectTo: 'head-prepend',
      }],
    }],
    server: {
      host: '127.0.0.1',
      port: 5173,
      strictPort: true,
      https: cert && key ? { cert: readFileSync(cert), key: readFileSync(key) } : undefined,
      proxy: target ? { '/api': { target }, '/auth': { target }, '/login': { target } } : undefined,
    },
    test: {
      environment: 'jsdom',
      include: ['src/**/*.test.tsx'],
      reporters: ['default', 'junit'],
      outputFile: { junit: 'test-results/vitest.xml' },
    },
  }
})
