import { expect, test, type Page } from '@playwright/test'

test.skip(process.env.AUTH_E2E !== '1', 'Requiere el entorno aislado de autenticación.')

function fixture(name: string): string {
  const value = process.env[name]
  if (!value) throw new Error(`Falta la variable de fixture ${name}.`)
  return value
}

async function logIn(page: Page, userVariable: string, passwordVariable: string) {
  const username = fixture(userVariable)
  const password = fixture(passwordVariable)
  const timeout = 15_000
  try {
    await page.getByRole('link', { name: 'Iniciar sesión', exact: true }).click({ timeout })
    await page.locator('input[name="username"]').fill(username, { timeout })
    await page.locator('input[name="password"]').fill(password, { timeout })
    await page.locator('form').filter({ has: page.locator('input[name="password"]') })
      .locator('[type="submit"]').click({ timeout })
  } catch {
    // Playwright call logs can contain credentials and the URL of the OIDC callback.
    throw new Error('No se pudo completar la navegación de login en el proveedor de pruebas.')
  }
}

test('sesión real, recarga, CSRF y logout entre pestañas', async ({ page, context }) => {
  await page.goto('/')
  await expect(page.getByText('Sesión sin iniciar')).toBeVisible()
  expect(await page.evaluate(async () => (await fetch('/api/auth/session')).status)).toBe(401)
  expect(await page.evaluate(async () => (await fetch('/api/auth/logout', { method: 'POST' })).status)).toBe(401)
  expect(await page.evaluate(async () => (await fetch('/api/health/live')).status)).toBe(200)

  await logIn(page, 'AUTH_E2E_USERNAME', 'AUTH_E2E_PASSWORD')
  await expect(page.getByText('Sesión iniciada')).toBeVisible()
  const sessionCookie = (await context.cookies()).find((cookie) => cookie.name === '__Host-commerce_session')
  expect(Boolean(sessionCookie && sessionCookie.httpOnly && sessionCookie.secure &&
    sessionCookie.sameSite === 'Lax' && sessionCookie.path === '/' && sessionCookie.domain === '127.0.0.1')).toBe(true)

  const userId = await page.evaluate(async () => {
    const response = await fetch('/api/auth/session')
    const body = await response.json()
    return Object.keys(body).sort().join(',') === 'absoluteExpiresAt,csrfToken,userId'
      ? body.userId as string : ''
  })
  expect(userId).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i)
  expect(await page.evaluate(() => [localStorage.length, sessionStorage.length])).toEqual([0, 0])
  await page.reload()
  await expect(page.getByText('Sesión iniciada')).toBeVisible()
  expect(await page.evaluate(async () => (await (await fetch('/api/auth/session')).json()).userId)).toBe(userId)

  expect(await page.evaluate(async () => (await fetch('/api/auth/logout', { method: 'POST' })).status)).toBe(403)
  expect(await page.evaluate(async () => (await fetch('/api/auth/session')).status)).toBe(200)

  const secondTab = await context.newPage()
  await secondTab.goto('/')
  await expect(secondTab.getByText('Sesión iniciada')).toBeVisible()
  await page.getByRole('button', { name: 'Cerrar sesión' }).click()
  await expect(page.getByText('Sesión sin iniciar')).toBeVisible()
  await expect(secondTab.getByText('La sesión ya no está activa.')).toBeVisible()
  expect(await secondTab.evaluate(async () => (await fetch('/api/auth/session')).status)).toBe(401)
})

test('rechaza la identidad que Keycloak confirma pero Commerce no aprovisionó', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByText('Sesión sin iniciar')).toBeVisible()

  await logIn(page, 'AUTH_E2E_UNKNOWN_USERNAME', 'AUTH_E2E_UNKNOWN_PASSWORD')
  await expect(page.getByRole('alert')).toHaveText('No pudimos iniciar la sesión. Podés volver a intentarlo.')
  await expect(page.getByRole('link', { name: 'Iniciar sesión', exact: true })).toBeVisible()
  expect(await page.evaluate(async () => (await fetch('/api/auth/session')).status)).toBe(401)
})
