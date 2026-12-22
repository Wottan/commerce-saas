import { expect, test, type Page } from '@playwright/test'
import { fixture, logIn } from './auth-fixture'

test.skip(process.env.AUTH_E2E !== '1', 'Requiere HTTPS y el entorno aislado de identidad y PostgreSQL.')

async function mutate(page: Page, path: string, method: string, body: object, useTag = false) {
  return page.evaluate(async ({ path, method, body, useTag }) => {
    const session = await (await fetch('/api/auth/session')).json()
    const headers: Record<string, string> = {
      'X-CSRF-Token': session.csrfToken, 'Content-Type': 'application/json',
    }
    if (useTag) {
      const detail = await fetch(path, { cache: 'no-store' })
      const tag = detail.headers.get('ETag')
      if (!tag) throw new Error('Falta la precondición de la caja de prueba.')
      headers['If-Match'] = tag
    }
    const response = await fetch(path, { method, body: JSON.stringify(body), headers })
    return { status: response.status, body: response.status === 204 ? null : await response.json() }
  }, { path, method, body, useTag })
}

test('registra, autoriza, rota, recupera y revoca una instalación POS en el mismo perfil', async ({ page }) => {
  const tenant = fixture('TENANT_E2E_A')
  const stores = `/api/tenants/${tenant}/stores`
  const storeName = 'Puesto POS de prueba'
  const terminalName = 'Frente POS'
  await page.goto('/')
  await logIn(page, 'AUTH_E2E_USERNAME', 'AUTH_E2E_PASSWORD')
  await expect(page.getByText('Sesión iniciada')).toBeVisible()
  const store = await mutate(page, stores, 'POST', { code: 'POS_E2E', name: storeName })
  expect(store.status).toBe(201)
  const scope = `${stores}/${store.body.id}`
  const register = await mutate(page, `${scope}/cash-registers`, 'POST', { code: 'P1', name: 'Caja POS' })
  expect(register.status).toBe(201)
  const registerPath = `${scope}/cash-registers/${register.body.id}`
  const listing = `${scope}/pos-terminals`

  await page.goto(`/tenants/${tenant}`)
  const open = page.getByRole('button', { name: `Instalaciones POS de ${storeName}` })
  await open.click()
  const panel = page.getByRole('region', { name: `Instalaciones POS de ${storeName}` })
  await panel.getByLabel('Nombre de instalación').fill(terminalName)
  await panel.getByRole('button', { name: 'Registrar este navegador' }).click()
  await expect(panel.getByRole('status')).toContainText('Instalación registrada')
  const detail = await page.evaluate(async (path) => {
    const { items } = await (await fetch(path)).json()
    return `${path}/${items[0].id}`
  }, listing)
  const reads = await page.evaluate(async (path) => {
    const first = await fetch(path, { cache: 'no-store' })
    const etag = first.headers.get('ETag')
    if (!etag) throw new Error('Falta ETag POS.')
    const unchanged = await fetch(path, { cache: 'no-store', headers: { 'If-None-Match': `W/${etag}` } })
    const rejected = await fetch(path, { cache: 'no-store', headers: { 'If-Match': `W/${etag}` } })
    return { codes: [first.status, unchanged.status, rejected.status], sameTag: unchanged.headers.get('ETag') === etag }
  }, detail)
  expect(reads).toEqual({ codes: [200, 304, 412], sameTag: true })

  await panel.getByRole('button', { name: 'Consultar cajas activas' }).click()
  await panel.getByLabel('Caja activa').selectOption(register.body.id)
  await panel.getByRole('button', { name: 'Vincular caja' }).click()
  await expect(panel.getByRole('status')).toContainText('Caja vinculada')
  await panel.getByRole('button', { name: 'Autorizar en línea' }).click()
  await expect(panel.getByRole('status')).toContainText('Autorización en línea confirmada')
  await panel.getByRole('button', { name: 'Otorgar designación offline' }).click()
  await expect(panel.getByRole('status')).toContainText('Designación offline administrativa otorgada')
  await expect(panel.getByRole('button', { name: 'Retirar designación offline' })).toBeVisible()
  // The real security filter must reject a mutation without CSRF.
  const withoutCsrf = await page.evaluate(async (path) => {
    const response = await fetch(path)
    const etag = response.headers.get('ETag')
    if (!etag) throw new Error('Falta ETag POS.')
    return (await fetch(path, {
      method: 'PATCH', headers: { 'If-Match': etag, 'Content-Type': 'application/json' },
      body: JSON.stringify({ action: 'OFFLINE_WITHDRAW' }),
    })).status
  }, detail)
  expect(withoutCsrf).toBe(403)
  await panel.getByRole('button', { name: 'Retirar designación offline' }).click()
  await expect(panel.getByRole('status')).toContainText('Designación offline administrativa retirada')
  await panel.getByRole('button', { name: 'Otorgar designación offline' }).click()
  await expect(panel.getByRole('status')).toContainText('Designación offline administrativa otorgada')
  await panel.getByRole('button', { name: 'Consultar auditoría POS' }).click()
  await expect(panel.getByRole('list', { name: 'Auditoría POS' })).toContainText('Designación offline otorgada')
  await expect(panel.getByRole('list', { name: 'Auditoría POS' })).toContainText('Designación offline retirada')
  const attempt = await mutate(page, registerPath, 'PATCH', { action: 'RETIRE', reason: 'OTHER' }, true)
  expect(attempt).toEqual({ status: 409, body: { code: 'CASH_REGISTER_HAS_AUTHORIZED_TERMINALS' } })

  const check = panel.getByRole('button', { name: `Comprobar elegibilidad de ${terminalName}` })
  await check.click()
  await expect(panel.getByRole('status')).toContainText('Elegibilidad en línea acreditada')
  let committedRotation: number | undefined
  await page.route('**' + detail, async (route) => {
    if (route.request().method() !== 'PATCH' || route.request().postDataJSON().action !== 'ROTATE') {
      await route.continue()
      return
    }
    const response = await route.fetch()
    committedRotation = response.status()
    await response.dispose()
    await route.abort('connectionreset')
  })
  await panel.getByRole('button', { name: 'Rotar credencial' }).click()
  await expect(panel.getByRole('status')).toContainText('No se pudo completar la operación POS')
  expect(committedRotation).toBe(204)
  await page.unroute('**' + detail)
  await check.click()
  await expect(panel.getByRole('status')).toContainText('No se pudo acreditar elegibilidad')
  await page.reload()
  await open.click()
  await panel.getByRole('button', { name: `Ver detalle de ${terminalName}` }).click()
  await expect(panel.getByRole('button', { name: 'Rotar credencial' })).toBeVisible()
  await expect(panel.getByRole('button', { name: 'Retirar designación offline' })).toBeVisible()
  await check.click()
  await expect(panel.getByRole('status')).toContainText('Elegibilidad en línea acreditada')

  await panel.getByRole('button', { name: `Ver detalle de ${terminalName}` }).click()
  await panel.getByLabel('Motivo de revocación').selectOption('COMPROMISED')
  await panel.getByRole('button', { name: 'Revocar instalación' }).click()
  await expect(panel.getByRole('status')).toContainText('Instalación revocada')
  await expect(check).toHaveCount(0)
  await expect(panel.getByRole('button', { name: 'Retirar designación offline' })).toHaveCount(0)
  await expect(panel.getByText('Sin designación offline', { exact: true })).toBeVisible()
  expect((await mutate(page, registerPath, 'PATCH', { action: 'RETIRE', reason: 'OTHER' }, true)).status).toBe(204)
})
