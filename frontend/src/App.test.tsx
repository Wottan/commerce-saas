import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { App } from './App'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function mockHealth(health: () => Promise<Response>) {
  const fetch = vi.fn((url: string) => url === '/api/health'
    ? health()
    : Promise.resolve(new Response(null, { status: 401 })))
  vi.stubGlobal('fetch', fetch)
  return fetch
}

test('muestra el estado de carga y luego la disponibilidad', async () => {
  const fetch = mockHealth(async () => Response.json({ status: 'UP' }))

  render(<App />)

  expect(screen.getByRole('status').textContent).toBe('Comprobando disponibilidad…')
  await waitFor(() => expect(screen.getByRole('status').textContent).toBe('Servicio disponible'))
  expect(fetch).toHaveBeenCalledWith('/api/health', expect.any(Object))
})

test('muestra indisponibilidad cuando PostgreSQL falla y permite volver a comprobar', async () => {
  mockHealth(vi.fn()
    .mockResolvedValueOnce(Response.json({ status: 'DOWN' }, { status: 503 }))
    .mockResolvedValueOnce(Response.json({ status: 'UP' })))

  render(<App />)

  await waitFor(() => expect(screen.getByRole('status').textContent).toBe('Servicio no disponible'))
  fireEvent.click(screen.getByRole('button', { name: 'Volver a comprobar' }))
  await waitFor(() => expect(screen.getByRole('status').textContent).toBe('Servicio disponible'))
})

test('muestra indisponibilidad cuando el backend no responde', async () => {
  mockHealth(vi.fn().mockRejectedValue(new TypeError('Network error')))

  render(<App />)

  await waitFor(() => expect(screen.getByRole('status').textContent).toBe('Servicio no disponible'))
})
