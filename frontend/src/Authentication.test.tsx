import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { Authentication } from './Authentication'

const userId = '7d745884-f100-4ca1-8bfc-afc3fa9a0fcb'
const session = (csrfToken: string) => Response.json({ userId, csrfToken })

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test('muestra un fallo genérico de login y permite volver a intentarlo', async () => {
  window.history.replaceState(null, '', '/?auth=failed')
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))

  render(<Authentication />)

  expect((await screen.findByRole('alert')).textContent).toContain('No pudimos iniciar la sesión')
  expect(screen.getByRole('link', { name: 'Iniciar sesión' }).getAttribute('href')).toBe('/auth/login')
  expect(window.location.search).toBe('')
})

test('reconsulta CSRF tras un rechazo de logout y permite reintentar', async () => {
  const fetch = vi.fn()
    .mockResolvedValueOnce(session('old-csrf'))
    .mockResolvedValueOnce(new Response(null, { status: 403 }))
    .mockResolvedValueOnce(session('fresh-csrf'))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
  vi.stubGlobal('fetch', fetch)

  render(<Authentication />)
  fireEvent.click(await screen.findByRole('button', { name: 'Cerrar sesión' }))
  expect((await screen.findByRole('alert')).textContent).toContain('No pudimos cerrar la sesión')
  fireEvent.click(await screen.findByRole('button', { name: 'Cerrar sesión' }))

  await screen.findByText('Sesión sin iniciar')
  expect(fetch).toHaveBeenNthCalledWith(4, '/api/auth/logout', expect.objectContaining({
    method: 'POST',
    headers: expect.objectContaining({ 'X-CSRF-Token': 'fresh-csrf' }),
  }))
})

test('descarta la sesión previa si el servidor informa vencimiento', async () => {
  vi.stubGlobal('fetch', vi.fn()
    .mockResolvedValueOnce(session('csrf'))
    .mockResolvedValueOnce(new Response(null, { status: 401 })))

  render(<Authentication />)
  await screen.findByText('Sesión iniciada')
  fireEvent.focus(window)

  await screen.findByText('La sesión ya no está activa.')
  expect(screen.queryByRole('button', { name: 'Cerrar sesión' })).toBeNull()
})

test('permite reconsultar una sesión cuando la dependencia no está disponible', async () => {
  vi.stubGlobal('fetch', vi.fn()
    .mockResolvedValueOnce(new Response(null, { status: 503 }))
    .mockResolvedValueOnce(new Response(null, { status: 401 })))

  render(<Authentication />)
  fireEvent.click(await screen.findByRole('button', { name: 'Reintentar la consulta de sesión' }))

  await screen.findByRole('link', { name: 'Iniciar sesión' })
})

test('retira el estado autenticado al desconectarse y lo revalida al volver', async () => {
  const fetch = vi.fn().mockResolvedValueOnce(session('csrf'))
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
  vi.stubGlobal('fetch', fetch)

  render(<Authentication />)
  await screen.findByText('Sesión iniciada')
  fireEvent(window, new Event('offline'))
  await screen.findByText('No pudimos comprobar la sesión.')
  expect(screen.queryByRole('button', { name: 'Cerrar sesión' })).toBeNull()
  fireEvent.focus(window)
  expect(fetch).toHaveBeenCalledTimes(1)
  fireEvent(window, new Event('online'))
  await screen.findByText('La sesión ya no está activa.')
  expect(fetch).toHaveBeenCalledTimes(2)
})
