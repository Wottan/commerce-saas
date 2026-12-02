import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { CashRegisters } from './CashRegisters'
import { Tenancy } from './Tenancy'

const tenant = '10000000-0000-0000-0000-000000000001'
const store = { id: '10000000-0000-0000-0000-000000000002', name: 'Norte', code: 'NORTE' }
const otherStore = { id: '10000000-0000-0000-0000-000000000003', name: 'Sur', code: 'SUR' }
const scope = `/api/tenants/${tenant}/stores/${store.id}`
const path = `${scope}/cash-registers`
const time = '2026-12-02T01:00:00.123456Z'
const register = {
  id: '10000000-0000-0000-0000-000000000004', code: 'A1', name: 'Principal',
  state: 'ACTIVE', createdAt: time, updatedAt: time,
}
const detail = `${path}/${register.id}`
const page = (items: object[]) => Response.json({ items, nextCursor: null })

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test.each([
  ['ADMIN', true, true], ['RESPONSABLE_SUCURSAL', true, false], ['OPERADOR_CAJA', false, false],
] as const)('muestra los controles autorizados para %s', async (effectiveRole, manage, audit) => {
  const fetch = vi.fn(async (url: string) => {
    if (url === `${scope}/operational-access`) return Response.json({ effectiveRole })
    if (url === path) return page([register])
    if (url === detail) return Response.json(register, { headers: manage ? { ETag: '"fixture"' } : {} })
    if (url === `${detail}/history`) {
      return page([{ occurredAt: time, action: 'CREATED', previousState: null, newState: 'ACTIVE' }])
    }
    throw new Error('Unexpected request')
  })
  vi.stubGlobal('fetch', fetch)
  render(<CashRegisters tenant={tenant} store={store} csrfToken="fixture" recheckSession={vi.fn()} />)
  fireEvent.click(await screen.findByRole('button', { name: 'A1 · Principal' }))
  await screen.findByRole('heading', { name: 'A1 · Principal' })
  expect(Boolean(screen.queryByRole('button', { name: 'Crear caja' }))).toBe(manage)
  expect(Boolean(screen.queryByRole('button', { name: 'Dar de baja' }))).toBe(manage)
  expect(Boolean(screen.queryByRole('button', { name: 'Consultar auditoría de cajas' }))).toBe(audit)
  const history = screen.queryByRole('button', { name: 'Consultar historial de estado' })
  expect(Boolean(history)).toBe(manage)
  if (history) {
    fireEvent.click(history)
    await screen.findByRole('heading', { name: 'Historial de estado' })
    expect(screen.queryByText('Actor')).toBeNull()
    expect(screen.queryByText('Motivo')).toBeNull()
  }
})

test('relee el detalle tras 412 y exige confirmar con la etiqueta vigente', async () => {
  let current = register
  let tag = '"fixture-before"'
  const fetch = vi.fn(async (url: string, request?: RequestInit) => {
    if (url === `${scope}/operational-access`) return Response.json({ effectiveRole: 'ADMIN' })
    if (url === path) return page([current])
    if (url === detail && request?.method === 'PATCH') {
      current = { ...register, name: 'Nombre concurrente' }
      tag = '"fixture-current"'
      return Response.json({ code: 'PRECONDITION_FAILED' }, { status: 412 })
    }
    if (url === detail) return Response.json(current, { headers: { ETag: tag } })
    throw new Error('Unexpected request')
  })
  vi.stubGlobal('fetch', fetch)
  render(<CashRegisters tenant={tenant} store={store} csrfToken="fixture" recheckSession={vi.fn()} />)
  fireEvent.click(await screen.findByRole('button', { name: 'A1 · Principal' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Cambiar nombre' }))
  fireEvent.change(await screen.findByLabelText('Nuevo nombre'), { target: { value: 'Mi nombre' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar nombre' }))
  expect((await screen.findByRole('alert')).textContent).toContain('confirmá nuevamente')
  await screen.findByRole('heading', { name: 'A1 · Nombre concurrente' })
  expect(screen.queryByLabelText('Nuevo nombre')).toBeNull()
  const writes = fetch.mock.calls.filter(([, request]) => request?.method === 'PATCH')
  expect(writes).toHaveLength(1)
  expect(new Headers(writes[0][1]?.headers).get('If-Match')).toBe('"fixture-before"')
  expect(new Headers(writes[0][1]?.headers).get('X-CSRF-Token')).toBe('fixture')
  fireEvent.click(screen.getByRole('button', { name: 'Cambiar nombre' }))
  expect((await screen.findByLabelText<HTMLInputElement>('Nuevo nombre')).value).toBe('Nombre concurrente')
})

test('descarta una auditoría tardía al cambiar de sucursal aunque la solicitud ignore la cancelación', async () => {
  let resolveAudit: ((response: Response) => void) | undefined
  let auditSignal: AbortSignal | null | undefined
  const context = { tenant: { id: tenant, name: 'Empresa' }, role: 'ADMIN' }
  vi.stubGlobal('fetch', vi.fn(async (url: string, request?: RequestInit) => {
    if (url.endsWith('/operational-access')) return Response.json({ effectiveRole: 'ADMIN' })
    if (url.endsWith('/cash-registers')) return page([])
    if (url === `${scope}/cash-register-audit`) {
      auditSignal = request?.signal
      return new Promise<Response>((resolve) => { resolveAudit = resolve })
    }
    if (url === '/api/tenants') return Response.json({ items: [context] })
    if (url.endsWith('/context')) return Response.json(context)
    if (url.endsWith('/stores')) return Response.json({ items: [store, otherStore] })
    if (url.endsWith('/memberships')) return Response.json({ items: [] })
    throw new Error('Unexpected request')
  }))
  window.history.replaceState(null, '', `/tenants/${tenant}`)
  render(<Tenancy csrfToken="fixture" recheckSession={vi.fn()} />)
  fireEvent.click(await screen.findByRole('button', { name: 'Cajas de Norte' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Consultar auditoría de cajas' }))
  await vi.waitFor(() => expect(resolveAudit).toBeTypeOf('function'))
  fireEvent.click(screen.getByRole('button', { name: 'Cajas de Sur' }))
  const panel = await screen.findByRole('region', { name: 'Cajas de Sur' })
  await within(panel).findByText('No hay cajas disponibles.')
  expect(auditSignal?.aborted).toBe(true)
  await act(async () => {
    resolveAudit?.(page([{
      id: 'event', occurredAt: time, action: 'CREATED', newState: 'ACTIVE',
      registerId: register.id, actorUserId: 'actor-obsoleto', newName: register.name,
    }]))
  })
  expect(screen.queryByRole('region', { name: 'Cajas de Norte' })).toBeNull()
  expect(screen.queryByText('actor-obsoleto')).toBeNull()
  expect(screen.queryByRole('region', { name: 'Auditoría de cajas' })).toBeNull()
})
