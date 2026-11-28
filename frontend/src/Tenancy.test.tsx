import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { Tenancy } from './Tenancy'

const a = '10000000-0000-0000-0000-000000000001'
const b = '10000000-0000-0000-0000-000000000002'
const contextA = { tenant: { id: a, name: 'Empresa Norte' }, role: 'ADMIN' }
const contextB = { tenant: { id: b, name: 'Empresa Sur' }, role: 'MEMBER' }
const storeA = { id: a, code: 'NORTE', name: 'Sucursal Norte' }
const storeB = { id: b, code: 'SUR', name: 'Sucursal Sur' }
const base = '/api/tenants'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test('cancela datos tardíos al cambiar de empresa y limita la vista según el rol vigente', async () => {
  let completeObsolete: ((response: Response) => void) | undefined
  let obsoleteSignal: AbortSignal | undefined
  const fetch = vi.fn(async (path: string, init?: RequestInit) => {
    if (path === base) return Response.json({ items: [contextA, contextB] })
    if (path === `${base}/${a}/context`) return Response.json(contextA)
    if (path === `${base}/${a}/stores`) {
      obsoleteSignal = init?.signal ?? undefined
      return new Promise<Response>((resolve) => { completeObsolete = resolve })
    }
    if (path === `${base}/${b}/context`) return Response.json(contextB)
    if (path === `${base}/${b}/stores`) return Response.json({ items: [storeB] })
    throw new Error('Solicitud inesperada')
  })
  vi.stubGlobal('fetch', fetch)
  render(<Tenancy csrfToken="test-csrf" recheckSession={vi.fn()} />)
  await screen.findByRole('link', { name: 'Empresa Norte' })
  // A navigation into Norte already in progress is interrupted by browser Back/Forward.
  window.history.pushState(null, '', `/tenants/${a}`)
  fireEvent.popState(window)
  await vi.waitFor(() => expect(completeObsolete).toBeTypeOf('function'))
  window.history.pushState(null, '', `/tenants/${b}`)
  fireEvent.popState(window)
  await screen.findByText('Sucursal Sur (SUR)')
  expect(obsoleteSignal?.aborted).toBe(true)
  await act(async () => { completeObsolete?.(Response.json({ items: [storeA] })) })
  expect(screen.queryByText('Sucursal Norte (NORTE)')).toBeNull()
  expect(screen.queryByRole('button', { name: 'Crear sucursal' })).toBeNull()
  expect(screen.queryByRole('heading', { name: 'Membresías' })).toBeNull()
})

test('revalida la selección anterior al rechazar otra y retira sus datos cuando se revoca', async () => {
  let active = true
  vi.stubGlobal('fetch', vi.fn(async (path: string) => {
    if (path === base) return Response.json({ items: active ? [contextA, contextB] : [contextB] })
    if (path === `${base}/${a}/context` && active) return Response.json(contextA)
    if (path === `${base}/${a}/stores`) return Response.json({ items: [storeA] })
    if (path === `${base}/${a}/memberships`) return Response.json({ items: [] })
    return Response.json({ code: 'NOT_FOUND' }, { status: 404 })
  }))
  window.history.replaceState(null, '', `/tenants/${a}`)
  render(<Tenancy csrfToken="test-csrf" recheckSession={vi.fn()} />)
  await screen.findByText('Sucursal Norte (NORTE)')
  fireEvent.click(screen.getByRole('link', { name: 'Empresa Sur' }))
  await screen.findByRole('alert')
  await screen.findByText('Sucursal Norte (NORTE)')
  expect(window.location.pathname).toBe(`/tenants/${a}`)

  active = false
  fireEvent.focus(window)
  await screen.findByRole('link', { name: 'Empresa Sur' })
  expect(window.location.pathname).toBe('/')
  expect(screen.queryByText('Sucursal Norte (NORTE)')).toBeNull()
  expect(screen.queryByRole('link', { name: 'Empresa Norte' })).toBeNull()
})

test('envía código y nombre con CSRF al crear una sucursal en la ruta activa', async () => {
  let created = false
  const fetch = vi.fn(async (path: string, init?: RequestInit) => {
    if (path === base) return Response.json({ items: [contextA] })
    if (path === `${base}/${a}/context`) return Response.json(contextA)
    if (path === `${base}/${a}/memberships`) return Response.json({ items: [] })
    if (path === `${base}/${a}/stores` && init?.method === 'POST') {
      created = true
      return Response.json(storeA, { status: 201 })
    }
    if (path === `${base}/${a}/stores`) return Response.json({ items: created ? [storeA] : [] })
    throw new Error('Solicitud inesperada')
  })
  vi.stubGlobal('fetch', fetch)
  window.history.replaceState(null, '', `/tenants/${a}`)
  render(<Tenancy csrfToken="test-csrf" recheckSession={vi.fn()} />)
  await screen.findByRole('heading', { name: 'Sucursales' })
  fireEvent.change(screen.getByLabelText('Código de sucursal'), { target: { value: 'NORTE' } })
  fireEvent.change(screen.getByLabelText('Nombre de sucursal'), { target: { value: 'Sucursal Norte' } })
  fireEvent.click(screen.getByRole('button', { name: 'Crear sucursal' }))
  await screen.findByText('Sucursal Norte (NORTE)')
  const post = fetch.mock.calls.find(([, request]) => request?.method === 'POST')
  expect(post?.[0]).toBe(`${base}/${a}/stores`)
  expect(post?.[1]?.body).toBe(JSON.stringify({ code: 'NORTE', name: 'Sucursal Norte' }))
  expect(new Headers(post?.[1]?.headers).get('X-CSRF-Token')).toBe('test-csrf')
})
