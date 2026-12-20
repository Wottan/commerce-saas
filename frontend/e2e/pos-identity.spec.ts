import { expect, test, type Page } from '@playwright/test'

type Credential = { installationId: string; credentialGeneration: string; keySha256: string }

function invoke(page: Page, operation: 'read' | 'initialize' | 'stage' | 'reconcile' | 'sign' | 'replace', credential?: Credential) {
  return page.evaluate(async ({ operation, credential }) => {
    const modulePath = '/src/posIdentity.ts'
    const pos = await import(modulePath) as typeof import('../src/posIdentity')
    const state = await (operation === 'initialize' ? pos.initializePosIdentity() : pos.readPosIdentity())
    if (operation === 'replace' && state) {
      const replacement = await pos.replacePosIdentity(state)
      return { installationId: replacement.id, credentialGeneration: replacement.generation, keySha256: replacement.fingerprint }
    }
    const selected = operation === 'stage' ? (await pos.stagePosRotation(credential!)).candidate
      : operation === 'reconcile' ? await pos.reconcilePosCredential(credential!) : state
    if (!selected) return null
    const projection = {
      installationId: selected.id, credentialGeneration: selected.generation, keySha256: selected.fingerprint,
    }
    if (operation !== 'sign') return projection
    const input = 'Y29tbWVyY2UtcG9zLWNhbmRpZGF0ZQ'
    const decode = (value: string) => Uint8Array.from(atob(value.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0))
    const publicKey = await crypto.subtle.importKey(
      'raw', decode(selected.publicKey), { name: 'ECDSA', namedCurve: 'P-256' }, false, ['verify'],
    )
    const signature = decode(await pos.signPosChallenge(selected, input))
    const valid = await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, publicKey, signature, decode(input))
    const exportDenied = await crypto.subtle.exportKey('pkcs8', selected.privateKey).then(() => false, () => true)
    return { ...projection, valid, exportDenied, size: signature.byteLength }
  }, { operation, credential })
}

test('persiste Web Crypto en la aplicación y reconcilia una sola candidata entre pestañas', async ({ page, context, browser, baseURL }) => {
  await page.goto('/')
  const second = await context.newPage()
  await second.goto('/')
  expect(await invoke(page, 'read')).toBeNull()
  const [first, duplicate] = await Promise.all([invoke(page, 'initialize'), invoke(second, 'initialize')])
  expect(first).toBeTruthy()
  expect(duplicate).toEqual(first)
  const origin = first!
  expect(await invoke(second, 'sign')).toEqual({ ...origin, valid: true, exportDenied: true, size: 64 })
  const [candidate, otherCandidate] = await Promise.all([
    invoke(page, 'stage', origin), invoke(second, 'stage', origin),
  ])
  expect(candidate?.credentialGeneration).toBe('2')
  expect(candidate?.installationId).toBe(origin.installationId)
  expect(candidate?.keySha256).not.toBe(origin.keySha256)
  expect(otherCandidate).toEqual(candidate)

  await page.reload()
  expect(await invoke(page, 'read')).toEqual(origin)
  expect(await invoke(page, 'reconcile', { ...candidate!, credentialGeneration: '3' })).toBeNull()
  expect(await invoke(page, 'read')).toEqual(origin)
  const confirmed = await Promise.all([
    invoke(page, 'reconcile', candidate!), invoke(second, 'reconcile', candidate!),
  ])
  expect(confirmed).toEqual([candidate, candidate])
  expect(await invoke(second, 'sign')).toEqual({ ...candidate!, valid: true, exportDenied: true, size: 64 })
  await expect(invoke(page, 'read')).resolves.toEqual(candidate)

  const unresolved = await invoke(page, 'stage', candidate!)
  const replacement = await invoke(second, 'replace')
  expect(replacement?.installationId).not.toBe(candidate?.installationId)
  expect(replacement?.credentialGeneration).toBe('1')
  expect(await invoke(page, 'reconcile', unresolved!)).toBeNull()
  expect(await invoke(page, 'read')).toEqual(replacement)
  const preserved = await page.evaluate((id) => new Promise<boolean>((resolve, reject) => {
    const opening = indexedDB.open('commerce-pos-identity-v1')
    opening.onerror = () => reject(opening.error)
    opening.onsuccess = () => {
      const db = opening.result
      const request = db.transaction('credentials').objectStore('credentials').count('pending:' + id)
      request.onerror = () => { db.close(); reject(request.error) }
      request.onsuccess = () => { db.close(); resolve(request.result === 1) }
    }
  }), candidate!.installationId)
  expect(preserved).toBe(true)

  const other = await browser.newContext({ baseURL })
  try {
    const isolated = await other.newPage()
    await isolated.goto('/')
    expect(await invoke(isolated, 'read')).toBeNull()
    expect(await invoke(isolated, 'initialize')).not.toEqual(candidate)
  } finally {
    await other.close()
  }
})
