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

test('asigna, cambia y revoca una membresía en una sesión ya iniciada', async ({ page, browser, baseURL }) => {
  const a = fixture('TENANT_E2E_A')
  const b = fixture('TENANT_E2E_B')
  const target = fixture('TENANT_E2E_OTHER')
  await page.goto('/')
  await logIn(page, 'AUTH_E2E_USERNAME', 'AUTH_E2E_PASSWORD')
  await expect(page.getByText('Sesión iniciada')).toBeVisible()
  const membership = `/api/tenants/${a}/memberships/${target}`
  const recipientContext = await browser.newContext({ baseURL })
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

test('aplica roles por sucursal y rechaza una edición obsoleta', async ({ page, browser, baseURL }) => {
  const tenant = fixture('TENANT_E2E_A')
  const target = fixture('TENANT_E2E_OTHER')
  const membership = `/api/tenants/${tenant}/memberships/${target}`
  await page.goto(`/tenants/${tenant}`)
  await logIn(page, 'AUTH_E2E_USERNAME', 'AUTH_E2E_PASSWORD')
  await expect(page.getByText('Sesión iniciada')).toBeVisible()
  await page.goto(`/tenants/${tenant}`)
  expect((await call(page, membership, 'PUT', { role: 'MEMBER' })).status).toBe(200)
  for (const [code, name] of [['OPERATIVA', 'Sucursal Operativa'], ['SEGUNDA', 'Sucursal Segunda']]) {
    expect((await call(page, `/api/tenants/${tenant}/stores`, 'POST', { code, name })).status).toBe(201)
  }
  const stores: Array<{ id: string; code: string }> = (await call(page, `/api/tenants/${tenant}/stores`)).body.items
  const branch = (code: string) => `/api/tenants/${tenant}/stores/${stores.find((store) => store.code === code)!.id}`
  const first = branch('OPERATIVA')
  const second = branch('SEGUNDA')
  const assignment = `${first}/operational-assignments/${target}`
  const stale = await page.evaluate(async (path) => {
    const response = await fetch(path)
    return { tag: response.headers.get('ETag'), state: (await response.json()).state }
  }, assignment)
  expect(stale).toMatchObject({ tag: expect.any(String), state: 'ABSENT' })
  await page.reload()
  await page.getByRole('button', { name: 'Roles operativos de Sucursal Operativa', exact: true }).click()
  const panel = page.getByRole('region', { name: 'Roles operativos de Sucursal Operativa' })
  await panel.getByLabel('Usuario de la asignación').selectOption(target)
  await panel.getByRole('button', { name: 'Consultar asignación' }).click()
  await panel.getByRole('button', { name: 'Guardar rol operativo' }).click()
  await expect(panel.getByText('Cambio confirmado.')).toBeVisible()
  const replay = await page.evaluate(async ({ path, tag }) => {
    const session = await (await fetch('/api/auth/session')).json()
    const response = await fetch(path, { method: 'PUT', headers: {
      'Content-Type': 'application/json', 'X-CSRF-Token': session.csrfToken, 'If-Match': tag!,
    }, body: JSON.stringify({ action: 'ASSIGN', role: 'RESPONSABLE_SUCURSAL' }) })
    return response.status
  }, { path: assignment, tag: stale.tag })
  expect(replay).toBe(412)

  const recipientContext = await browser.newContext({ baseURL })
  try {
    const recipient = await recipientContext.newPage()
    await recipient.goto('/')
    await logIn(recipient, 'TENANT_E2E_USERNAME', 'TENANT_E2E_PASSWORD')
    expect(await call(recipient, `${first}/operational-access`)).toMatchObject({
      status: 200, body: { effectiveRole: 'OPERADOR_CAJA' },
    })
    expect((await call(recipient, `${second}/operational-access`)).status).toBe(404)
    expect((await call(recipient, `${first}/operational-audit`)).status).toBe(403)
    expect((await call(page, membership, 'DELETE')).status).toBe(204)
    expect((await call(recipient, `${first}/operational-access`)).status).toBe(404)
    const history = await call(page, `${first}/operational-audit`)
    expect(history.body.items.map((item: { action: string }) => item.action)).toEqual(['REVOKED', 'GRANTED'])
  } finally {
    await recipientContext.close()
  }
})
