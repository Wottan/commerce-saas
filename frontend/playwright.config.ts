import { defineConfig, devices } from '@playwright/test'

const auth = process.env.AUTH_E2E === '1'
const certificate = process.env.AUTH_E2E_CERT_SPKI
const frontendPort = process.env.COMMERCE_TEST_FRONTEND_PORT ?? '5173'
if (auth && !certificate) {
  throw new Error('Falta la huella del certificado efímero de US-002.')
}
const parsedPort = Number(frontendPort)
if (!frontendPort || frontendPort.length > 5 || /[^0-9]/.test(frontendPort) || parsedPort < 1 || parsedPort > 65535) {
  throw new Error('COMMERCE_TEST_FRONTEND_PORT debe ser un puerto decimal entre 1 y 65535.')
}

export default defineConfig({
  testDir: './e2e',
  outputDir: 'test-results/playwright-artifacts',
  timeout: 120_000,
  workers: 1,
  reporter: [['list'], ['junit', { outputFile: auth ? 'test-results/e2e-auth.xml' : 'test-results/playwright.xml' }]],
  use: {
    ...devices['Desktop Chrome'],
    baseURL: `${auth ? 'https' : 'http'}://127.0.0.1:${parsedPort}`,
    launchOptions: auth ? { args: [`--ignore-certificate-errors-spki-list=${certificate}`] } : undefined,
    trace: auth ? 'off' : 'retain-on-failure',
    screenshot: 'off',
    video: 'off',
  },
})
