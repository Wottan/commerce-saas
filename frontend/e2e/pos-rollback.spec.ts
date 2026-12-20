import { expect, test, type Page } from '@playwright/test'
import { fixture, logIn } from './auth-fixture'

test.skip(process.env.AUTH_E2E !== '1' || process.env.COMMERCE_E2E_POS_ROLLBACK !== '1',
  'Requiere el verificador aislado y el binario exacto de US-004.2.')

async function request(page: Page, url: string, method = 'GET', data?: object, ifMatch?: string) {
  return page.evaluate(async ({ url, method, data, ifMatch }) => {
    const headers: Record<string, string> = {}
    if (method !== 'GET') {
      const session = await (await fetch('/api/auth/session', { cache: 'no-store' })).json()
      headers['X-CSRF-Token'] = session.csrfToken
      headers['Content-Type'] = 'application/json'
      if (ifMatch) headers['If-Match'] = ifMatch
    }
    const response = await fetch(url, { method, cache: 'no-store', headers, body: JSON.stringify(data) })
    return {
      status: response.status,
      tag: response.headers.get('ETag') ?? undefined,
      body: response.status === 204 ? null : await response.json(),
    }
  }, { url, method, data, ifMatch })
}

const storeName = 'Sucursal reversión POS'
const label = 'Instalación retenida'

test('la guardia V8 preserva una caja autorizada con el binario candidato y el anterior', async ({ page }) => {
  const tenant = fixture('TENANT_E2E_A')
  const stores = `/api/tenants/${tenant}/stores`
  await page.goto('/')
  await logIn(page, 'AUTH_E2E_USERNAME', 'AUTH_E2E_PASSWORD')
  await expect(page.getByText('Sesión iniciada')).toBeVisible()

  let store: { id: string }
  let register: { id: string }
  const rollback = process.env.COMMERCE_E2E_ROLLBACK === '1'
  if (rollback) {
    const listing = await request(page, stores)
    expect(listing.status).toBe(200)
    store = listing.body.items.find((item: { name: string }) => item.name === storeName)
    expect(store).toBeDefined()
    const registers = await request(page, `${stores}/${store.id}/cash-registers`)
    expect(registers.status).toBe(200)
    register = registers.body.items.find((item: { code: string }) => item.code === 'RETAINED')
    expect(register).toBeDefined()
  } else {
    const created = await request(page, stores, 'POST', { code: 'POS_ROLLBACK', name: storeName })
    expect(created.status).toBe(201)
    store = created.body
    const cash = await request(page, `${stores}/${store.id}/cash-registers`, 'POST',
      { code: 'RETAINED', name: 'Caja retenida' })
    expect(cash.status).toBe(201)
    register = cash.body

    await page.goto(`/tenants/${tenant}`)
    await page.getByRole('button', { name: `Instalaciones POS de ${storeName}` }).click()
    const panel = page.getByRole('region', { name: `Instalaciones POS de ${storeName}` })
    await panel.getByLabel('Nombre de instalación').fill(label)
    await panel.getByRole('button', { name: 'Registrar este navegador' }).click()
    await expect(panel.getByRole('status')).toContainText('Instalación registrada')
    await panel.getByRole('button', { name: 'Consultar cajas activas' }).click()
    await panel.getByLabel('Caja activa').selectOption(register.id)
    await panel.getByRole('button', { name: 'Autorizar en línea' }).click()
    await expect(panel.getByRole('status')).toContainText('Autorización en línea confirmada')
  }

  const registerUrl = `${stores}/${store.id}/cash-registers/${register.id}`
  const detail = await request(page, registerUrl)
  expect(detail.status).toBe(200)
  expect(detail.tag).toBeTruthy()
  const retire = await request(page, registerUrl, 'PATCH', { action: 'RETIRE', reason: 'OTHER' }, detail.tag)
  expect(retire.status).toBe(rollback ? 503 : 409)
  expect(retire.body).toEqual({ code: rollback ? 'SERVICE_UNAVAILABLE' : 'CASH_REGISTER_HAS_AUTHORIZED_TERMINALS' })
  expect((await request(page, registerUrl)).body).toEqual(detail.body)
})
