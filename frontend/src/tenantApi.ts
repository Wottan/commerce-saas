export type Role = 'ADMIN' | 'MEMBER'
export type TenantContext = { tenant: { id: string; name: string }; role: Role }
export type Store = { id: string; code: string; name: string }
export type Membership = { userId: string; role: Role; status: 'ACTIVE' | 'REVOKED' }
export type ResultPage<T> = { items: T[]; nextAfter?: string }

export const tenantListPath = '/api/tenants'
export const tenantPath = (id: string) => `${tenantListPath}/${encodeURIComponent(id)}`
export const uuidPattern = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}'

export class TenantError extends Error {
  constructor(readonly status: number, readonly code?: string) {
    super('Tenant request failed')
  }
}

type Mutation = {
  method: 'POST' | 'PUT' | 'PATCH' | 'DELETE'; csrfToken: string; body?: object; ifMatch?: string
}

export async function tenantResponse(path: string, signal: AbortSignal, mutation?: Mutation): Promise<Response> {
  const headers = new Headers({ Accept: 'application/json' })
  if (mutation) headers.set('X-CSRF-Token', mutation.csrfToken)
  if (mutation?.body) headers.set('Content-Type', 'application/json')
  if (mutation?.ifMatch) headers.set('If-Match', mutation.ifMatch)
  const response = await fetch(path, {
    headers,
    cache: 'no-store',
    method: mutation?.method,
    body: mutation?.body ? JSON.stringify(mutation.body) : undefined,
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
  })
  if (!response.ok) {
    const error: unknown = await response.json().catch(() => null)
    const code = error && typeof error === 'object' && 'code' in error && typeof error.code === 'string'
      ? error.code
      : undefined
    throw new TenantError(response.status, code)
  }
  return response
}

export async function tenantRequest<T>(path: string, signal: AbortSignal, mutation?: Mutation): Promise<T> {
  const response = await tenantResponse(path, signal, mutation)
  return (response.status === 204 ? undefined : await response.json()) as T
}

export function listPage<T>(path: string, signal: AbortSignal, after?: string) {
  return tenantRequest<ResultPage<T>>(after ? `${path}?after=${encodeURIComponent(after)}` : path, signal)
}
