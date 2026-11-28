import { useCallback, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'

type Session = { userId: string; csrfToken: string }
type View =
  | { kind: 'checking' }
  | { kind: 'anonymous'; expired: boolean }
  | { kind: 'authenticated'; session: Session }
  | { kind: 'unavailable' }

const logoutNotice = 'No pudimos cerrar la sesión. Volvé a intentarlo.'

async function readSession(signal: AbortSignal): Promise<Session | null> {
  const response = await fetch('/api/auth/session', {
    headers: { Accept: 'application/json' },
    cache: 'no-store',
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
  })

  if (response.status === 401) return null
  if (!response.ok) throw new Error('Session unavailable')

  const body: unknown = await response.json()
  if (
    !body || typeof body !== 'object' ||
    !('userId' in body) || typeof body.userId !== 'string' ||
    !('csrfToken' in body) || typeof body.csrfToken !== 'string' || !body.csrfToken
  ) {
    throw new Error('Invalid session response')
  }
  return { userId: body.userId, csrfToken: body.csrfToken }
}

export function Authentication({ children }: {
  children?: (session: Session, recheck: () => void) => ReactNode
} = {}) {
  const [view, setView] = useState<View>({ kind: 'checking' })
  const [notice, setNotice] = useState('')
  const [ending, setEnding] = useState(false)
  const [failedLogin] = useState(() => new URLSearchParams(window.location.search).get('auth') === 'failed')
  const lastSession = useRef(false)
  const offline = useRef(!window.navigator.onLine)
  const pendingCheck = useRef<AbortController | undefined>(undefined)
  const pendingLogout = useRef<AbortController | undefined>(undefined)
  const channel = useRef<BroadcastChannel | undefined>(undefined)

  const checkSession = useCallback(async () => {
    if (pendingLogout.current) return
    if (offline.current) {
      setView({ kind: 'unavailable' })
      return
    }
    pendingCheck.current?.abort()
    const controller = new AbortController()
    pendingCheck.current = controller

    try {
      const session = await readSession(controller.signal)
      if (controller.signal.aborted) return
      setView(session
        ? { kind: 'authenticated', session }
        : { kind: 'anonymous', expired: lastSession.current })
      if (session) lastSession.current = true
    } catch {
      if (!controller.signal.aborted) setView({ kind: 'unavailable' })
    }
  }, [])

  useEffect(() => {
    const url = new URL(window.location.href)
    if (url.searchParams.has('auth')) {
      url.searchParams.delete('auth')
      window.history.replaceState(window.history.state, '', url)
    }

    const onFocus = () => void checkSession()
    const onOffline = () => {
      offline.current = true
      pendingCheck.current?.abort()
      setView({ kind: 'unavailable' })
    }
    const onOnline = () => {
      offline.current = false
      void checkSession()
    }
    window.addEventListener('focus', onFocus)
    window.addEventListener('offline', onOffline)
    window.addEventListener('online', onOnline)
    const broadcasts = typeof BroadcastChannel === 'undefined'
      ? undefined
      : new BroadcastChannel('commerce-session')
    if (broadcasts) {
      broadcasts.onmessage = onFocus
      channel.current = broadcasts
    }
    void checkSession()

    return () => {
      window.removeEventListener('focus', onFocus)
      window.removeEventListener('offline', onOffline)
      window.removeEventListener('online', onOnline)
      broadcasts?.close()
      channel.current = undefined
      pendingCheck.current?.abort()
      pendingLogout.current?.abort()
    }
  }, [checkSession])

  async function endSession() {
    if (view.kind !== 'authenticated' || pendingLogout.current) return
    pendingCheck.current?.abort()
    const controller = new AbortController()
    pendingLogout.current = controller
    setEnding(true)
    setNotice('')

    let recheck = false
    try {
      const response = await fetch('/api/auth/logout', {
        method: 'POST',
        headers: { Accept: 'application/json', 'X-CSRF-Token': view.session.csrfToken },
        cache: 'no-store',
        signal: AbortSignal.any([controller.signal, AbortSignal.timeout(10_000)]),
      })
      if (controller.signal.aborted) return
      if (response.status === 204 || response.status === 401) {
        lastSession.current = false
        setView({ kind: 'anonymous', expired: false })
        channel.current?.postMessage('logout')
      } else if (response.status === 403) {
        setNotice(logoutNotice)
        setView({ kind: 'checking' })
        recheck = true
      } else {
        setView({ kind: 'unavailable' })
        setNotice(logoutNotice)
      }
    } catch {
      if (!controller.signal.aborted) {
        setView({ kind: 'unavailable' })
        setNotice(logoutNotice)
      }
    } finally {
      pendingLogout.current = undefined
      if (!controller.signal.aborted) {
        setEnding(false)
        if (recheck) void checkSession()
      }
    }
  }

  return (
    <section aria-labelledby="session-heading">
      <h2 id="session-heading">Sesión</h2>
      <p aria-live="polite">
        {view.kind === 'checking' && 'Consultando la sesión…'}
        {view.kind === 'authenticated' && 'Sesión iniciada'}
        {view.kind === 'anonymous' && (view.expired ? 'La sesión ya no está activa.' : 'Sesión sin iniciar')}
        {view.kind === 'unavailable' && 'No pudimos comprobar la sesión.'}
      </p>
      {notice && <p role="alert">{notice}</p>}
      {view.kind === 'anonymous' && (
        <>
          {failedLogin && <p role="alert">No pudimos iniciar la sesión. Podés volver a intentarlo.</p>}
          <a href="/auth/login">Iniciar sesión</a>
        </>
      )}
      {view.kind === 'authenticated' && (
        <button type="button" onClick={() => void endSession()} disabled={ending}>
          Cerrar sesión
        </button>
      )}
      {view.kind === 'unavailable' && (
        <button type="button" onClick={() => { setNotice(''); void checkSession() }}>
          Reintentar la consulta de sesión
        </button>
      )}
      {view.kind === 'authenticated' && !ending && children?.(view.session, () => { void checkSession() })}
    </section>
  )
}
