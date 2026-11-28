import { useEffect, useState } from 'react'
import { checkReadiness, type Readiness } from './readiness'
import { Authentication } from './Authentication'
import { Tenancy } from './Tenancy'

const statusText = {
  loading: 'Comprobando disponibilidad…',
  ready: 'Servicio disponible',
  unavailable: 'Servicio no disponible',
}

export function App() {
  const [attempt, setAttempt] = useState(0)
  const [status, setStatus] = useState<Readiness | 'loading'>('loading')

  useEffect(() => {
    const controller = new AbortController()
    void checkReadiness(controller.signal)
      .catch(() => 'unavailable' as const)
      .then((result) => {
        if (!controller.signal.aborted) setStatus(result)
      })
    return () => controller.abort()
  }, [attempt])

  function retry() {
    setStatus('loading')
    setAttempt((previous) => previous + 1)
  }

  return (
    <main>
      <h1>Commerce SaaS</h1>
      <Authentication>
        {(session, recheck) => (
          <Tenancy key={session.userId} csrfToken={session.csrfToken} recheckSession={recheck} />
        )}
      </Authentication>
      <p role="status">{statusText[status]}</p>
      <button type="button" onClick={retry} disabled={status === 'loading'}>
        Volver a comprobar
      </button>
    </main>
  )
}
