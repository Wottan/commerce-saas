import { expect, test, type Page } from '@playwright/test'
import { fixture, logIn } from './auth-fixture'

test.skip(process.env.AUTH_E2E !== '1', 'Requiere el entorno aislado de autenticación y empresas.')

async function call(page: Page, path: string, method = 'GET', payload?: object, csrf = true) {
  return page.evaluate(async ({ path, method, payload, csrf }) => {
    const headers: Record<string, string> = { Accept: 'application/json' }
    if (csrf && method !== 'GET') {
      const session = await (await fetch('/api/auth/session')).json()
      headers['X-CSRF-Token'] = session.csrfToken
    }
    if (payload) headers['Content-Type'] = 'application/json'
    const response = await fetch(path, { method, body: payload ? JSON.stringify(payload) : undefined, headers })
    return { status: response.status, body: response.status === 204 ? null : await response.json() }
  }, { path, method, payload, csrf })
}

test('separa el contexto por pestaña y aplica los permisos y el aislamiento de sucursales', async ({ page, context }) => {
  const a = fixture('TENANT_E2E_A')
  const b = fixture('TENANT_E2E_B')
  const c = fixture('TENANT_E2E_C')
  const storeB = fixture('TENANT_E2E_STORE_B')
  await page.goto('/')
  const input = { name: 'Sucursal Norte', code: 'NORTE' }
  expect((await call(page, `/api/tenants/${a}/stores`, 'POST', input, false)).status).toBe(401)
  await logIn(page, 'AUTH_E2E_USERNAME', 'AUTH_E2E_PASSWORD')
  await expect(page.getByText('Sesión iniciada')).toBeVisible()
  await page.getByRole('link', { name: 'Empresa Norte', exact: true }).click()
  await expect(page).toHaveURL(new RegExp(`/tenants/${a}$`))
  await expect(page.getByRole('heading', { name: 'Sucursales' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Empresa Reservada' })).toHaveCount(0)
  await page.getByLabel('Código de sucursal', { exact: true }).fill(input.code)
  await page.getByLabel('Nombre de sucursal', { exact: true }).fill(input.name)
  await page.getByRole('button', { name: 'Crear sucursal', exact: true }).click()
  await expect(page.getByRole('listitem').filter({ hasText: `${input.name} (${input.code})` })).toBeVisible()

  const otherTab = await context.newPage()
  await otherTab.goto(`/tenants/${b}`)
  await expect(otherTab.getByText('Sucursal Sur (SUR)', { exact: true })).toBeVisible()
  await expect(otherTab.getByRole('button', { name: 'Crear sucursal', exact: true })).toHaveCount(0)
  await expect(page).toHaveURL(new RegExp(`/tenants/${a}$`))
  const denied = await call(page, `/api/tenants/${c}/context`)
  expect(denied).toEqual({ status: 404, body: { code: 'NOT_FOUND' } })
  expect(await call(page, '/api/tenants/00000000-0000-0000-0000-000000000000/context')).toEqual(denied)
  const listed = await call(page, '/api/tenants')
  expect(listed.status).toBe(200)
  expect(listed.body.items.map((item: { tenant: { id: string } }) => item.tenant.id).sort()).toEqual([a, b].sort())
  const foreignStore = `/api/tenants/${a}/stores/${storeB}`
  expect(await call(page, foreignStore)).toEqual(denied)
  expect(await call(page, foreignStore, 'PUT', input)).toEqual(denied)
  expect((await call(page, `/api/tenants/${a}/stores`)).body.items.map(
    (store: { id: string }) => store.id)).not.toContain(storeB)
  expect(await call(page, `/api/tenants/${b}/stores`, 'POST', input)).toEqual({
    status: 403, body: { code: 'FORBIDDEN' },
  })
  for (const tenant of [a, b, c]) {
    expect(await call(page, `/api/tenants/${tenant}/stores`, 'POST', input, false)).toEqual({
      status: 403, body: { code: 'CSRF_REJECTED' },
    })
  }
  await otherTab.reload()
  await expect(otherTab.getByText('Sucursal Sur (SUR)', { exact: true })).toBeVisible()
})

test('asigna, cambia y revoca una membresía en una sesión ya iniciada', async ({ page, browser }) => {
  const a = fixture('TENANT_E2E_A')
  const b = fixture('TENANT_E2E_B')
  const target = fixture('TENANT_E2E_OTHER')
  await page.goto('/')
  await logIn(page, 'AUTH_E2E_USERNAME', 'AUTH_E2E_PASSWORD')
  await expect(page.getByText('Sesión iniciada')).toBeVisible()
  const membership = `/api/tenants/${a}/memberships/${target}`
  const recipientContext = await browser.newContext({ baseURL: 'https://127.0.0.1:5173' })
  try {
    const recipient = await recipientContext.newPage()
    await recipient.goto('/')
    await logIn(recipient, 'TENANT_E2E_USERNAME', 'TENANT_E2E_PASSWORD')
    await expect(recipient.getByText('Sesión iniciada')).toBeVisible()
    const context = `/api/tenants/${a}/context`
    expect((await call(recipient, context)).status).toBe(404)
    expect(await call(page, membership, 'PUT', { role: 'MEMBER' })).toMatchObject({
      status: 200, body: { userId: target, role: 'MEMBER', status: 'ACTIVE' },
    })
    expect(await call(recipient, context)).toMatchObject({ status: 200, body: { role: 'MEMBER' } })
    expect(await call(page, membership, 'PUT', { role: 'ADMIN' })).toMatchObject({
      status: 200, body: { userId: target, role: 'ADMIN', status: 'ACTIVE' },
    })
    expect(await call(recipient, context)).toMatchObject({ status: 200, body: { role: 'ADMIN' } })
    expect((await call(page, membership, 'DELETE')).status).toBe(204)
    expect((await call(page, membership, 'DELETE')).status).toBe(204)
    expect((await call(recipient, context)).status).toBe(404)
    expect((await call(recipient, '/api/auth/session')).status).toBe(200)
    expect(await call(recipient, `/api/tenants/${b}/context`)).toMatchObject({ status: 200, body: { role: 'ADMIN' } })
    expect((await call(page, `/api/tenants/${b}/memberships`)).status).toBe(403)
    expect((await call(page, `/api/tenants/${b}/memberships/${target}`, 'DELETE')).status).toBe(403)
    const ownId = (await call(page, '/api/auth/session')).body.userId
    expect(await call(page, `/api/tenants/${a}/memberships/${ownId}`, 'DELETE')).toEqual({
      status: 409, body: { code: 'LAST_ADMIN' },
    })
  } finally {
    await recipientContext.close()
  }
})
