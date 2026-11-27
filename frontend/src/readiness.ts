export type Readiness = 'ready' | 'unavailable'

export async function checkReadiness(signal: AbortSignal): Promise<Readiness> {
  const response = await fetch('/api/health', {
    headers: { Accept: 'application/json' },
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
  })
  if (response.status !== 200) return 'unavailable'

  const body: unknown = await response.json()
  if (body && typeof body === 'object' && 'status' in body && body.status === 'UP') {
    return 'ready'
  }
  return 'unavailable'
}
