import { expect, test, type Page } from '@playwright/test'
import { fixture, logIn } from './auth-fixture'

test.skip(process.env.AUTH_E2E !== '1', 'Requiere el entorno aislado de autenticación y empresas.')

async function send(page: Page, path: string, method: string, payload?: object, ifMatch?: string) {
  return page.evaluate(async ({ path, method, payload, ifMatch }) => {
    const session = await (await fetch('/api/auth/session')).json()
    const headers: Record<string, string> = { 'X-CSRF-Token': session.csrfToken }
    if (payload) headers['Content-Type'] = 'application/json'
    if (ifMatch) headers['If-Match'] = ifMatch
    const response = await fetch(path, { method, body: JSON.stringify(payload), headers })
    return { status: response.status, body: response.status === 204 ? null : await response.json() }
  }, { path, method, payload, ifMatch })
}

test('gestiona cajas con la sesión del responsable y limita operador y auditoría al permiso vigente',
  async ({ page, browser, baseURL }) => {
    const tenant = fixture('TENANT_E2E_A')
    const recipientId = fixture('TENANT_E2E_OTHER')
    const tenantUrl = `/tenants/${tenant}`
    const stores = `/api/tenants/${tenant}/stores`
    const storeName = 'Sucursal Cajas'
    const panelName = `Cajas de ${storeName}`
    await page.goto('/')
    await logIn(page, 'AUTH_E2E_USERNAME', 'AUTH_E2E_PASSWORD')
    await expect(page.getByText('Sesión iniciada')).toBeVisible()
    const store = await send(page, stores, 'POST', { code: 'CAJAS', name: storeName })
    expect(store.status).toBe(201)
    const storePath = `${stores}/${store.body.id}`
    const membership = `/api/tenants/${tenant}/memberships/${recipientId}`
    expect((await send(page, membership, 'PUT', { role: 'MEMBER' })).status).toBe(200)
    const assignment = `${storePath}/operational-assignments/${recipientId}`
    const setRole = async (role: string) => {
      const tag = await page.evaluate(async (path) => (await fetch(path)).headers.get('ETag'), assignment)
      expect(tag).toBeTruthy()
      expect((await send(page, assignment, 'PUT', { action: 'ASSIGN', role }, tag!)).status).toBe(204)
    }
    await setRole('RESPONSABLE_SUCURSAL')

    const recipientContext = await browser.newContext({ baseURL })
    try {
      const recipient = await recipientContext.newPage()
      await recipient.goto('/')
      await logIn(recipient, 'TENANT_E2E_USERNAME', 'TENANT_E2E_PASSWORD')
      await expect(recipient.getByText('Sesión iniciada')).toBeVisible()
      await recipient.goto(tenantUrl)
      await recipient.getByRole('button', { name: panelName, exact: true }).click()
      const branch = recipient.getByRole('region', { name: panelName, exact: true })
      const malformed = await recipient.evaluate(async (path) => {
        const session = await (await fetch('/api/auth/session')).json()
        const headers = { 'Content-Type': 'application/json', 'X-CSRF-Token': session.csrfToken }
        const malformedUtf8 = Uint8Array.from('{"code":"BAD","name":"Ã("}', (character) => character.charCodeAt(0))
        return Promise.all([malformedUtf8, '{"code":"BAD","name":"\\uD800"}'].map(async (body) => {
          const response = await fetch(path, { method: 'POST', headers, body })
          return { status: response.status, code: (await response.json()).code }
        }))
      }, `${storePath}/cash-registers`)
      expect(malformed).toEqual([
        { status: 400, code: 'INVALID_REQUEST' },
        { status: 400, code: 'INVALID_REQUEST' },
      ])
      await branch.getByLabel('Código de caja').fill(' x-1 ')
      await branch.getByLabel('Nombre de caja').fill('Mostrador 🧾')
      await branch.getByRole('button', { name: 'Crear caja' }).click()
      const row = branch.getByRole('button', { name: 'X-1 · Mostrador 🧾' })
      await row.click()
      const detailPath = await recipient.evaluate(async (path) => {
        const list = await (await fetch(path)).json()
        return `${path}/${list.items[0].id}`
      }, `${storePath}/cash-registers`)
      const initial = await recipient.evaluate(async (path) => {
        const response = await fetch(path)
        const tag = response.headers.get('etag') ?? ''
        const body = await response.json()
        const unchanged = await fetch(path, { cache: 'no-store', headers: { 'If-None-Match': `W/${tag}` } })
        return { tag, body, status: unchanged.status, unchangedTag: unchanged.headers.get('etag') }
      }, detailPath)
      expect(initial.tag).toMatch(/^"cr1\.[A-Za-z0-9_-]{43}"$/)
      expect(initial.body.name).toBe('Mostrador 🧾')
      expect(initial.body.createdAt).toMatch(/\.\d{6}Z$/)
      expect(initial.body.updatedAt).toBe(initial.body.createdAt)
      expect(initial.status).toBe(304)
      expect(initial.unchangedTag).toBe(initial.tag)
      await branch.getByRole('button', { name: 'Cambiar nombre' }).click()
      await branch.getByLabel('Nuevo nombre').fill('Atención rápida')
      await branch.getByRole('button', { name: 'Guardar nombre' }).click()
      await expect(branch.getByRole('heading', { name: 'X-1 · Atención rápida' })).toBeVisible()
      const changed = await recipient.evaluate(async ({ path, tag }) => {
        const response = await fetch(path, { cache: 'no-store', headers: { 'If-None-Match': tag } })
        return { status: response.status, tag: response.headers.get('etag'), body: await response.json() }
      }, { path: detailPath, tag: initial.tag })
      expect(changed.status).toBe(200)
      expect(changed.tag).not.toBe(initial.tag)
      expect(changed.body.name).toBe('Atención rápida')
      expect(changed.body.createdAt).toBe(initial.body.createdAt)
      expect(changed.body.updatedAt > initial.body.updatedAt).toBe(true)
      expect((await send(recipient, detailPath, 'PATCH', { action: 'RENAME', name: 'Obsoleta' }, initial.tag)).status)
        .toBe(412)
      await branch.getByRole('button', { name: 'Consultar historial de estado' }).click()
      await expect(branch.getByRole('heading', { name: 'Historial de estado' })).toBeVisible()
      await expect(branch.getByText('Actor', { exact: true })).toHaveCount(0)
      await expect(branch.getByRole('button', { name: 'Consultar auditoría de cajas' })).toHaveCount(0)

      await setRole('OPERADOR_CAJA')
      await branch.getByRole('button', { name: 'Volver a consultar cajas' }).click()
      await expect(branch.getByRole('button', { name: 'X-1 · Atención rápida' })).toBeVisible()
      await expect(branch.getByRole('button', { name: 'Crear caja' })).toHaveCount(0)

      await page.goto(tenantUrl)
      await page.getByRole('button', { name: panelName, exact: true }).click()
      const admin = page.getByRole('region', { name: panelName, exact: true })
      await admin.getByRole('button', { name: 'X-1 · Atención rápida' }).click()
      await admin.getByRole('button', { name: 'Dar de baja' }).click()
      await admin.getByLabel('Motivo de baja').selectOption('REPLACEMENT')
      await admin.getByRole('button', { name: 'Confirmar baja' }).click()
      const adminDetail = admin.getByRole('region', { name: 'Detalle de X-1' })
      await expect(adminDetail.getByText('Dada de baja', { exact: true })).toBeVisible()
      await admin.getByRole('button', { name: 'Consultar auditoría de cajas' }).click()
      const audit = admin.getByRole('region', { name: 'Auditoría de cajas' })
      await expect(audit.getByText('Reemplazo', { exact: true })).toBeVisible()
      await expect(audit.getByText(recipientId, { exact: true })).toHaveCount(2)
      await expect(audit.getByRole('listitem')).toHaveCount(3)

      await branch.getByRole('button', { name: 'Volver a consultar cajas' }).click()
      await expect(branch.getByText('No hay cajas disponibles.')).toBeVisible()
      expect((await send(page, `${storePath}/cash-registers`, 'POST', { code: 'x-1', name: 'Mostrador 🧾' })).status)
        .toBe(409)
    } finally {
      await recipientContext.close()
      expect((await send(page, membership, 'DELETE')).status).toBe(204)
    }
  })
