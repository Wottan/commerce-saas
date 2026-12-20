export type PosIdentity = {
  id: string
  generation: string
  fingerprint: string
  publicKey: string
  privateKey: CryptoKey
}

export type PosCredential = {
  installationId: string
  credentialGeneration: string
  keySha256: string
}

type Rotation = { predecessor: PosIdentity; candidate: PosIdentity }

const databaseName = 'commerce-pos-identity-v1'
const storeName = 'credentials'

function result<T>(request: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    request.onsuccess = () => resolve(request.result)
    request.onerror = () => reject(request.error)
  })
}

async function transaction<T>(mode: IDBTransactionMode, operation: (store: IDBObjectStore) => Promise<T>): Promise<T> {
  if (!globalThis.isSecureContext || !globalThis.indexedDB || !globalThis.crypto?.subtle) {
    throw new Error('El almacenamiento seguro de POS requiere HTTPS y Web Crypto.')
  }
  const request = indexedDB.open(databaseName, 1)
  request.onupgradeneeded = () => request.result.createObjectStore(storeName)
  const database = await new Promise<IDBDatabase>((resolve, reject) => {
    let blocked = false
    request.onblocked = () => {
      blocked = true
      reject(new Error('Otra pestaña bloquea el almacenamiento POS.'))
    }
    request.onsuccess = () => {
      if (blocked) request.result.close()
      else resolve(request.result)
    }
    request.onerror = () => reject(request.error)
  })
  database.onversionchange = () => database.close()
  try {
    const tx = database.transaction(storeName, mode)
    const done = new Promise<void>((resolve, reject) => {
      tx.oncomplete = () => resolve()
      tx.onabort = () => reject(tx.error ?? new Error('Transacción local cancelada.'))
    })
    const value = operation(tx.objectStore(storeName))
    const [answer] = await Promise.all([value, done])
    return answer
  } finally {
    database.close()
  }
}

export function encodeBase64Url(bytes: Uint8Array<ArrayBuffer>) {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

function fromBase64Url(value: string) {
  if (value.length > 10_000 || !/^[A-Za-z0-9_-]+$/.test(value)) throw new Error('Desafío inválido.')
  const bytes = Uint8Array.from(atob(value.replace(/-/g, '+').replace(/_/g, '/')), (part) => part.charCodeAt(0))
  if (encodeBase64Url(bytes) !== value) throw new Error('Desafío inválido.')
  return bytes
}

async function generate(id: string, generation: string): Promise<PosIdentity> {
  const keys = await crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, false, ['sign', 'verify'])
  const publicKey = new Uint8Array(await crypto.subtle.exportKey('raw', keys.publicKey))
  const fingerprint = await fingerprintOf(publicKey)
  return {
    id, generation, privateKey: keys.privateKey, publicKey: encodeBase64Url(publicKey),
    fingerprint,
  }
}

async function fingerprintOf(publicKey: Uint8Array<ArrayBuffer>) {
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', publicKey))
  return Array.from(digest, (byte) => byte.toString(16).padStart(2, '0')).join('')
}

async function verifyPersisted(identity: PosIdentity) {
  const publicBytes = fromBase64Url(identity.publicKey)
  if (identity.privateKey.extractable || await fingerprintOf(publicBytes) !== identity.fingerprint) {
    throw new Error('La credencial POS local no coincide con la clave persistida.')
  }
  const publicKey = await crypto.subtle.importKey(
    'raw', publicBytes, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['verify'],
  )
  const message = crypto.getRandomValues(new Uint8Array(32))
  const algorithm = { name: 'ECDSA', hash: 'SHA-256' }
  const signature = await crypto.subtle.sign(algorithm, identity.privateKey, message)
  if (!await crypto.subtle.verify(algorithm, publicKey, signature, message)) {
    throw new Error('La credencial POS local no puede acreditar la posesión.')
  }
  return identity
}

function same(left: PosIdentity | undefined, right: PosIdentity | undefined) {
  return left?.id === right?.id && left?.generation === right?.generation && left?.fingerprint === right?.fingerprint
}

function matches(identity: PosIdentity | undefined, server: PosCredential) {
  return identity?.id === server.installationId && identity.generation === server.credentialGeneration
    && identity.fingerprint === server.keySha256
}

const active = (store: IDBObjectStore) => result<PosIdentity | undefined>(store.get('active'))
const rotationSlot = (installationId: string) => 'pending:' + installationId
const pending = (store: IDBObjectStore, installationId: string) =>
  result<Rotation | undefined>(store.get(rotationSlot(installationId)))

export function readPosIdentity() {
  return transaction('readonly', active)
}

export async function initializePosIdentity() {
  const saved = await readPosIdentity()
  if (saved) return verifyPersisted(saved)
  const generated = await generate(crypto.randomUUID(), '1')
  await transaction('readwrite', async (store) => {
    if (!await active(store)) await result(store.add(generated, 'active'))
  })
  const persisted = await readPosIdentity()
  if (!persisted) throw new Error('La instalación no se pudo persistir.')
  return verifyPersisted(persisted)
}

export async function replacePosIdentity(expected: PosIdentity) {
  const generated = await generate(crypto.randomUUID(), '1')
  await transaction('readwrite', async (store) => {
    if (!same(await active(store), expected)) throw new Error('La instalación cambió en otra pestaña.')
    // A pending candidate belongs to the old UUID and is preserved even when explicitly replacing the installation.
    await result(store.put(generated, 'active'))
  })
  return generated
}

export async function reconcilePosCredential(server: PosCredential) {
  return transaction('readwrite', async (store) => {
    const current = await active(store)
    if (matches(current, server)) return current
    if (!current || current.id !== server.installationId) return undefined
    const rotation = await pending(store, current.id)
    if (!rotation || !same(current, rotation.predecessor) || !matches(rotation.candidate, server)
        || BigInt(rotation.candidate.generation) !== BigInt(rotation.predecessor.generation) + 1n) return undefined
    await result(store.put(rotation.candidate, 'active'))
    await result(store.delete(rotationSlot(current.id)))
    return rotation.candidate
  })
}

export async function stagePosRotation(server: PosCredential): Promise<Rotation> {
  const predecessor = await reconcilePosCredential(server)
  if (!predecessor) throw new Error('Este navegador no posee la credencial vigente de la instalación.')
  const staged = await transaction('readonly', (store) => pending(store, predecessor.id))
  if (staged && same(staged.predecessor, predecessor)) return staged
  const candidate = await generate(predecessor.id, (BigInt(predecessor.generation) + 1n).toString())
  return transaction('readwrite', async (store) => {
    if (!same(await active(store), predecessor)) throw new Error('La credencial cambió en otra pestaña.')
    const existing = await pending(store, predecessor.id)
    if (existing) {
      if (!same(existing.predecessor, predecessor)) throw new Error('La rotación local no es consistente.')
      return existing
    }
    const rotation = { predecessor, candidate }
    await result(store.add(rotation, rotationSlot(predecessor.id)))
    return rotation
  })
}

export async function signPosChallenge(identity: PosIdentity, signingInput: string) {
  const bytes = fromBase64Url(signingInput)
  const signature = await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, identity.privateKey, bytes)
  if (signature.byteLength !== 64) throw new Error('El navegador no produjo una firma P-256 válida.')
  return encodeBase64Url(new Uint8Array(signature))
}
