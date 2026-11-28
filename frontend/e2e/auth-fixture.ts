import type { Page } from '@playwright/test'

export function fixture(name: string): string {
  const value = process.env[name]
  if (!value) throw new Error(`Falta la variable de fixture ${name}.`)
  return value
}

export async function logIn(page: Page, userVariable: string, passwordVariable: string) {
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
    // Failed login call logs may include credentials or callback query parameters.
    throw new Error('No se pudo completar la navegación de login en el proveedor de pruebas.')
  }
}
