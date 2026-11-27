import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import { expect, test, type APIResponse } from '@playwright/test'

const composeFile = fileURLToPath(new URL('../../infra/docker-compose.yml', import.meta.url))

function postgres(project: string, command: 'stop' | 'start') {
  execFileSync('docker', ['compose', '-f', composeFile, '-p', project, command, 'postgres'], {
    stdio: 'inherit',
    timeout: 25_000,
  })
}

async function expectHealth(
  response: Pick<APIResponse, 'status' | 'headers' | 'json'>,
  code: number,
  status: 'UP' | 'DOWN',
) {
  expect(response.status()).toBe(code)
  expect(response.headers()['cache-control']).toBe('no-store')
  expect(response.headers()['content-type']).toMatch(/^application\/json\b/)
  expect(await response.json()).toEqual({ status })
}

test('el proceso sigue vivo durante la caída y el servicio se recupera sin reiniciar el backend', async ({
  page,
  request,
}) => {
  const project = process.env.COMPOSE_PROJECT_NAME
  if (!project || !/^sf-commerce-saas-test-[a-z0-9][a-z0-9_-]*$/.test(project) ||
      !process.env.POSTGRES_PASSWORD) {
    throw new Error('Configurá un proyecto Compose aislado sf-commerce-saas-test-* y su POSTGRES_PASSWORD.')
  }

  await page.goto('/')
  await expectHealth(await request.get('/api/health'), 200, 'UP')
  await expectHealth(await request.get('/api/health/live'), 200, 'UP')
  await expect(page.getByRole('status')).toHaveText('Servicio disponible')

  try {
    postgres(project, 'stop')
    await expectHealth(await request.get('/api/health/live'), 200, 'UP')
    await expectHealth(await request.get('/api/health'), 503, 'DOWN')
    await page.getByRole('button', { name: 'Volver a comprobar' }).click()
    await expect(page.getByRole('status')).toHaveText('Servicio no disponible', { timeout: 12_000 })
  } finally {
    postgres(project, 'start')
  }

  await expect.poll(async () => (await request.get('/api/health')).status(), {
    timeout: 30_000,
  }).toBe(200)
  await expectHealth(await request.get('/api/health'), 200, 'UP')
  await page.getByRole('button', { name: 'Volver a comprobar' }).click()
  await expect(page.getByRole('status')).toHaveText('Servicio disponible')
})
