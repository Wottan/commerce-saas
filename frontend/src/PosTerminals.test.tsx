import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { PosTerminals } from './PosTerminals'
import * as identity from './posIdentity'

vi.mock('./posIdentity', () => ({
  initializePosIdentity: vi.fn(), readPosIdentity: vi.fn(), reconcilePosCredential: vi.fn(),
  replacePosIdentity: vi.fn(), signPosChallenge: vi.fn(), stagePosRotation: vi.fn(),
}))

const tenant = '10000000-0000-0000-0000-000000000001'
const store = { id: '10000000-0000-0000-0000-000000000002', name: 'Norte', code: 'NORTE' }
const scope = `/api/tenants/${tenant}/stores/${store.id}`
const collection = `${scope}/pos-terminals`
const challenges = `${scope}/pos-terminal-challenges`
const local = {
  id: '10000000-0000-0000-0000-000000000003', generation: '1',
  publicKey: 'public-key-fixture', fingerprint: 'a'.repeat(64), privateKey: {} as CryptoKey,
}
const terminal = {
  id: '10000000-0000-0000-0000-000000000004', name: 'Frente', state: 'PENDING', cashRegisterId: null,
  installationId: local.id, keySha256: local.fingerprint, credentialGeneration: '1', offlineDesignated: false,
}
const register = { id: 'register-fixture', name: 'Caja principal', code: 'C1', state: 'ACTIVE' }
const path = `${collection}/${terminal.id}`
const page = (items: object[]) => Response.json({ items, nextCursor: null })
const challenge = { challengeId: 'challenge-fixture', signingInput: 'bytes-fixture', intentId: 'intent-fixture' }
const signature = 'signature-fixture'
const tag = '"pos1.fixture"'

function show() {
  render(<PosTerminals tenant={tenant} store={store} csrfToken="fixture" recheckSession={vi.fn()} />)
}

beforeEach(() => {
  vi.mocked(identity.readPosIdentity).mockResolvedValue(local)
  vi.mocked(identity.initializePosIdentity).mockResolvedValue(local)
  vi.mocked(identity.reconcilePosCredential).mockResolvedValue(local)
  vi.mocked(identity.signPosChallenge).mockResolvedValue(signature)
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.resetAllMocks()
})

test('mantiene el alta explícita y confirma el reto con una intención y su firma', async () => {
  const fetch = vi.fn(async (url: string, request?: RequestInit) => {
    if (url === `${scope}/operational-access`) return Response.json({ effectiveRole: 'ADMIN' })
    if (url === challenges && request?.method === 'POST') {
      expect(JSON.parse(request.body as string)).toEqual({
        purpose: 'ENROLL', name: 'Frente', installationId: local.id, publicKey: local.publicKey,
      })
      return Response.json(challenge, { status: 201 })
    }
    if (url === collection && request?.method === 'POST') {
      expect(new Headers(request.headers).get('X-CSRF-Token')).toBe('fixture')
      expect(JSON.parse(request.body as string)).toEqual({
        intentId: challenge.intentId, proof: { challengeId: challenge.challengeId, signature },
      })
      return Response.json(terminal, { status: 201 })
    }
    if (url === collection) return page([terminal])
    if (url === path) return Response.json(terminal, { headers: { ETag: tag } })
    throw new Error('Unexpected request')
  })
  vi.stubGlobal('fetch', fetch)
  show()
  const enroll = await screen.findByRole('button', { name: 'Registrar este navegador' })
  await waitFor(() => expect(enroll).toHaveProperty('disabled', false))
  expect(identity.initializePosIdentity).not.toHaveBeenCalled()
  fireEvent.change(screen.getByLabelText('Nombre de instalación'), { target: { value: 'Frente' } })
  fireEvent.submit(screen.getByRole('form', { name: 'Registrar instalación de este navegador' }))
  await screen.findByText('Instalación registrada. Consultá su estado de autorización.')
  expect(identity.signPosChallenge).toHaveBeenCalledWith(local, challenge.signingInput)
})

test('operador solo prueba elegibilidad y no accede a controles de gestión', async () => {
  const fetch = vi.fn(async (url: string, request?: RequestInit) => {
    if (url === `${scope}/operational-access`) return Response.json({ effectiveRole: 'OPERADOR_CAJA' })
    if (url === collection) return page([{ id: terminal.id, name: terminal.name, cashRegisterId: register.id }])
    if (url === challenges && request?.method === 'POST') {
      expect(JSON.parse(request.body as string)).toEqual({ purpose: 'CHECK', terminalId: terminal.id })
      return Response.json(challenge, { status: 201 })
    }
    if (url === `${path}/eligibility` && request?.method === 'POST') {
      expect(JSON.parse(request.body as string)).toEqual({ challengeId: challenge.challengeId, signature })
      return new Response(null, { status: 204 })
    }
    throw new Error('Unexpected request')
  })
  vi.stubGlobal('fetch', fetch)
  show()
  const check = await screen.findByRole('button', { name: 'Comprobar elegibilidad de Frente' })
  await waitFor(() => expect(check).toHaveProperty('disabled', false))
  expect(screen.queryByRole('button', { name: 'Registrar este navegador' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Consultar auditoría POS' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Ver detalle de Frente' })).toBeNull()
  fireEvent.click(check)
  await screen.findByText('Elegibilidad en línea acreditada en esta comprobación.')
})

test('usa If-Match al emitir y no modifica una instalación si la precondición cambió', async () => {
  const fetch = vi.fn(async (url: string, request?: RequestInit) => {
    if (url === `${scope}/operational-access`) return Response.json({ effectiveRole: 'RESPONSABLE_SUCURSAL' })
    if (url === collection) return page([terminal])
    if (url === path) return Response.json(terminal, { headers: { ETag: tag } })
    if (url === `${scope}/cash-registers`) return page([register])
    if (url === challenges && request?.method === 'POST') {
      expect(new Headers(request.headers).get('If-Match')).toBe(tag)
      expect(JSON.parse(request.body as string)).toEqual({
        purpose: 'AUTHORIZE', terminalId: terminal.id, cashRegisterId: register.id,
      })
      return Response.json({ code: 'PRECONDITION_FAILED' }, { status: 412 })
    }
    throw new Error('Unexpected request')
  })
  vi.stubGlobal('fetch', fetch)
  show()
  const details = await screen.findByRole('button', { name: 'Ver detalle de Frente' })
  await waitFor(() => expect(details).toHaveProperty('disabled', false))
  fireEvent.click(details)
  const boxes = await screen.findByRole('button', { name: 'Consultar cajas activas' })
  await waitFor(() => expect(boxes).toHaveProperty('disabled', false))
  fireEvent.click(boxes)
  const activeRegister = await screen.findByLabelText('Caja activa')
  fireEvent.change(activeRegister, { target: { value: register.id } })
  const authorize = screen.getByRole('button', { name: 'Autorizar en línea' })
  await waitFor(() => expect(authorize).toHaveProperty('disabled', false))
  fireEvent.click(authorize)
  await screen.findByText('La instalación cambió. Volvé a consultar el detalle antes de confirmar.')
  expect(fetch.mock.calls.find(([, request]) => request?.method === 'PATCH')).toBeUndefined()
  expect(identity.signPosChallenge).not.toHaveBeenCalled()
})

test.each([204, 409, 412])('ADMIN designa sin prueba y refresca sin reintento (%s)', async (status) => {
  let requests = 0
  let reads = 0
  let listings = 0
  let designated = false
  const fetch = vi.fn(async (url: string, request?: RequestInit) => {
    if (url === `${scope}/operational-access`) return Response.json({ effectiveRole: 'ADMIN' })
    const current = { ...terminal, state: 'AUTHORIZED', cashRegisterId: register.id, offlineDesignated: designated }
    if (url === collection) {
      listings++
      return page([current])
    }
    if (url === path && request?.method === 'PATCH') {
      requests++
      expect(new Headers(request.headers).get('If-Match')).toBe(tag)
      expect(new Headers(request.headers).get('X-CSRF-Token')).toBe('fixture')
      expect(JSON.parse(request.body as string)).toEqual({ action: 'OFFLINE_GRANT' })
      if (status === 204 || status === 412) designated = true
      return status === 204 ? new Response(null, { status })
        : Response.json({ code: status === 409 ? 'POS_CONFLICT' : 'PRECONDITION_FAILED' }, { status })
    }
    if (url === path) {
      reads++
      return Response.json(current, { headers: { ETag: tag } })
    }
    throw new Error('Unexpected request')
  })
  vi.mocked(identity.reconcilePosCredential).mockResolvedValue(undefined)
  vi.stubGlobal('fetch', fetch)
  show()
  const detail = await screen.findByRole('button', { name: 'Ver detalle de Frente' })
  await waitFor(() => expect(detail).toHaveProperty('disabled', false))
  fireEvent.click(detail)
  const grant = await screen.findByRole('button', { name: 'Otorgar designación offline' })
  await waitFor(() => expect(grant).toHaveProperty('disabled', false))
  fireEvent.click(grant)
  await waitFor(() => expect(reads).toBe(2))
  await waitFor(() => expect(listings).toBe(2))
  await waitFor(() => expect(screen.getByRole('status').textContent).toContain(
    status === 204 ? 'otorgada' : 'estado actualizado'))
  expect(requests).toBe(1)
  expect(identity.signPosChallenge).not.toHaveBeenCalled()
  expect(screen.getByRole('button', { name: designated ? 'Retirar designación offline' : 'Otorgar designación offline' })).toBeTruthy()
})

test('responsable ve la designación sin controles de ADMIN', async () => {
  const current = { ...terminal, state: 'AUTHORIZED', cashRegisterId: register.id, offlineDesignated: true }
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url === `${scope}/operational-access`) return Response.json({ effectiveRole: 'RESPONSABLE_SUCURSAL' })
    if (url === collection) return page([current])
    if (url === path) return Response.json(current, { headers: { ETag: tag } })
    throw new Error('Unexpected request')
  }))
  show()
  const detail = await screen.findByRole('button', { name: 'Ver detalle de Frente' })
  await waitFor(() => expect(detail).toHaveProperty('disabled', false))
  fireEvent.click(detail)
  await screen.findByText('Designación offline vigente', { exact: true })
  expect(screen.queryByRole('button', { name: 'Retirar designación offline' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Otorgar designación offline' })).toBeNull()
})
