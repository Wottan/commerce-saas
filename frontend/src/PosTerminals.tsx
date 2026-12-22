import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { TenantError, tenantPath, tenantRequest, tenantResponse } from './tenantApi'
import type { Store } from './tenantApi'
import { initializePosIdentity, readPosIdentity, reconcilePosCredential, replacePosIdentity,
  signPosChallenge, stagePosRotation } from './posIdentity'
import type { PosCredential, PosIdentity } from './posIdentity'

type Role = 'ADMIN' | 'RESPONSABLE_SUCURSAL' | 'OPERADOR_CAJA'
type State = 'PENDING' | 'AUTHORIZED' | 'REVOKED'
type Page<T> = { items: T[]; nextCursor: string | null }
type Terminal = { id: string; name: string; cashRegisterId: string | null }
type ManagedTerminal = Terminal & PosCredential & { state: State; offlineDesignated: boolean }
type Register = { id: string; code: string; name: string; state: 'ACTIVE' | 'RETIRED' }
type History = { occurredAt: string; state: State }
type Audit = { id: string; occurredAt: string; action: string; name: string; actorUserId: string; reason: Reason | null }
type Challenge = { challengeId: string; intentId?: string; signingInput: string }
type Proof = { challengeId: string; signature: string }
type Reason = 'LOST' | 'RETIRED' | 'COMPROMISED' | 'TRANSFER' | 'CREDENTIAL_REPLACEMENT' | 'OTHER'
type Change = { action: 'LINK'; cashRegisterId: string }
  | { action: 'AUTHORIZE'; cashRegisterId: string; proof: Proof }
  | { action: 'ROTATE'; proof: Proof; candidateSignature: string }
  | { action: 'REVOKE'; reason: Reason }
  | { action: 'OFFLINE_GRANT' | 'OFFLINE_WITHDRAW' }
type ChallengeCommand = { purpose: 'ENROLL'; name: string; installationId: string; publicKey: string }
  | { purpose: 'ENROLL'; intentId: string }
  | { purpose: 'AUTHORIZE'; terminalId: string; cashRegisterId: string }
  | { purpose: 'ROTATE'; terminalId: string; candidatePublicKey: string }
  | { purpose: 'CHECK'; terminalId: string }
type Detail = { terminal: ManagedTerminal; tag: string; hasCredential: boolean }
type PendingEnrollment = { intentId: string; name: string; fingerprint: string; installationId: string }

const stateLabel = { PENDING: 'Pendiente de autorización', AUTHORIZED: 'Autorización configurada', REVOKED: 'Revocada' }
const reasonLabel: Record<Reason, string> = {
  LOST: 'Pérdida', RETIRED: 'Retiro', COMPROMISED: 'Compromiso', TRANSFER: 'Traslado',
  CREDENTIAL_REPLACEMENT: 'Reemplazo de credencial', OTHER: 'Otro',
}
const auditLabel: Record<string, string> = {
  ENROLLED: 'Registro', LINKED: 'Vínculo', RELINKED: 'Cambio de caja',
  AUTHORIZED: 'Autorización', REVOKED: 'Revocación', ROTATED: 'Rotación de credencial',
  OFFLINE_GRANTED: 'Designación offline otorgada', OFFLINE_WITHDRAWN: 'Designación offline retirada',
}
const formatTime = new Intl.DateTimeFormat('es-AR', { dateStyle: 'short', timeStyle: 'short' })

function page<T>(path: string, signal: AbortSignal, cursor?: string | null) {
  return tenantRequest<Page<T>>(cursor ? `${path}?after=${encodeURIComponent(cursor)}` : path, signal)
}

function reason(value: FormDataEntryValue | null): Reason {
  if (typeof value === 'string' && Object.hasOwn(reasonLabel, value)) return value as Reason
  throw new Error('Seleccioná un motivo de revocación.')
}

export function PosTerminals({ tenant, store, csrfToken, recheckSession }: {
  tenant: string; store: Store; csrfToken: string; recheckSession: () => void
}) {
  const scope = `${tenantPath(tenant)}/stores/${encodeURIComponent(store.id)}`
  const path = `${scope}/pos-terminals`
  const auditPath = `${scope}/pos-terminal-audit`
  const detailPath = (id: string) => `${path}/${encodeURIComponent(id)}`
  const [role, setRole] = useState<Role>()
  const [terminals, setTerminals] = useState<Page<Terminal | ManagedTerminal>>()
  const [registers, setRegisters] = useState<Page<Register>>()
  const [detail, setDetail] = useState<Detail>()
  const [history, setHistory] = useState<Page<History>>()
  const [audit, setAudit] = useState<Page<Audit>>()
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [storageReady, setStorageReady] = useState(true)
  const [local, setLocal] = useState<PosIdentity>()
  const pending = useRef<AbortController | undefined>(undefined)
  const enrolling = useRef<PendingEnrollment | undefined>(undefined)
  const sessionCheck = useRef(recheckSession)
  sessionCheck.current = recheckSession
  const manage = role === 'ADMIN' || role === 'RESPONSABLE_SUCURSAL'

  function handle(error: unknown) {
    if (error instanceof TenantError) {
      if (error.status === 401 || error.code === 'CSRF_REJECTED') sessionCheck.current()
      if ([401, 403, 404].includes(error.status)) {
        setRole(undefined)
        setTerminals(undefined)
        setRegisters(undefined)
        setDetail(undefined)
        setHistory(undefined)
        setAudit(undefined)
        setNotice('Volvé a consultar los permisos de esta sucursal.')
        return
      }
      if (error.status === 412 || error.status === 428) {
        setDetail(undefined)
        setHistory(undefined)
        setNotice('La instalación cambió. Volvé a consultar el detalle antes de confirmar.')
        return
      }
      if (error.status === 409) {
        setNotice('No se pudo confirmar la operación. Revisá el estado y la credencial de la instalación.')
        return
      }
      if (error.status === 429) {
        setNotice('Se alcanzó el límite de intentos. Esperá antes de volver a consultar.')
        return
      }
    }
    setNotice('No se pudo completar la operación POS. Volvé a consultar el estado antes de reintentar.')
  }

  function run(action: (signal: AbortSignal) => Promise<void>) {
    if (pending.current) return
    const controller = new AbortController()
    pending.current = controller
    setBusy(true)
    setNotice('')
    void action(controller.signal).catch((error: unknown) => {
      if (!controller.signal.aborted) handle(error)
    }).finally(() => {
      if (pending.current === controller) {
        pending.current = undefined
        setBusy(false)
      }
    })
  }

  async function load(signal: AbortSignal) {
    const access = await tenantRequest<{ effectiveRole: Role }>(`${scope}/operational-access`, signal)
    const result = await page<Terminal | ManagedTerminal>(path, signal)
    if (signal.aborted) return
    setRole(access.effectiveRole)
    setTerminals(result)
    setDetail(undefined)
    setHistory(undefined)
    setAudit(undefined)
    setRegisters(undefined)
    try {
      const identity = await readPosIdentity()
      if (!signal.aborted) {
        setLocal(identity)
        setStorageReady(true)
      }
    } catch {
      if (!signal.aborted) setStorageReady(false)
    }
  }

  useEffect(() => {
    run(load)
    return () => {
      pending.current?.abort()
      pending.current = undefined
      enrolling.current = undefined
    }
  }, [scope])

  async function inspect(id: string, signal: AbortSignal) {
    const response = await tenantResponse(detailPath(id), signal)
    const terminal = await response.json() as ManagedTerminal
    const tag = response.headers.get('ETag')
    if (!tag) throw new Error('El detalle POS carece de precondición.')
    const credential = terminal.state !== 'REVOKED'
      ? await reconcilePosCredential(terminal).catch(() => undefined)
      : undefined
    if (signal.aborted) return
    if (credential) setLocal(credential)
    const value = { terminal, tag, hasCredential: Boolean(credential) }
    setDetail(value)
    return value
  }

  function post<T>(url: string, signal: AbortSignal, body: object, ifMatch?: string) {
    return tenantRequest<T>(url, signal, { method: 'POST', csrfToken, body, ifMatch })
  }

  function challenge(signal: AbortSignal, body: ChallengeCommand, ifMatch?: string) {
    return post<Challenge>(`${scope}/pos-terminal-challenges`, signal, body, ifMatch)
  }

  async function proof(identity: PosIdentity, issued: Challenge): Promise<Proof> {
    return { challengeId: issued.challengeId, signature: await signPosChallenge(identity, issued.signingInput) }
  }

  function enroll(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const name = String(new FormData(event.currentTarget).get('name') ?? '')
    if ([...name].length > 120 || !name.trim() || /[\u0000-\u001f\u007f-\u009f\ud800-\udfff]/u.test(name)) {
      setNotice('Ingresá un nombre válido para la instalación.')
      return
    }
    run(async (signal) => {
      const identity = await initializePosIdentity()
      if (signal.aborted) return
      setLocal(identity)
      const retry = enrolling.current
      const previous = retry?.name === name && retry.fingerprint === identity.fingerprint
        && retry.installationId === identity.id ? retry : undefined
      const first: ChallengeCommand = { purpose: 'ENROLL', name, installationId: identity.id, publicKey: identity.publicKey }
      const issued = previous
        ? await challenge(signal, { purpose: 'ENROLL', intentId: previous.intentId }).catch((error: unknown) => {
          if (error instanceof TenantError && [404, 409].includes(error.status)) return challenge(signal, first)
          throw error
        })
        : await challenge(signal, first)
      if (!issued.intentId) throw new Error('Falta la intención de registro.')
      enrolling.current = { intentId: issued.intentId, name, fingerprint: identity.fingerprint, installationId: identity.id }
      const created = await post<{ id: string }>(path, signal, { intentId: issued.intentId, proof: await proof(identity, issued) })
      enrolling.current = undefined
      setHistory(undefined)
      await inspect(created.id, signal)
      const results = await page<Terminal | ManagedTerminal>(path, signal)
      if (signal.aborted) return
      setTerminals(results)
      setNotice('Instalación registrada. Consultá su estado de autorización.')
    })
  }

  async function refreshAfterChange(signal: AbortSignal, target: Detail) {
    const fresh = await inspect(target.terminal.id, signal)
    const listing = await page<Terminal | ManagedTerminal>(path, signal)
    if (!signal.aborted) {
      setTerminals(listing)
      setHistory(undefined)
      setAudit(undefined)
    }
    return fresh
  }

  async function patch(signal: AbortSignal, target: Detail, body: Change) {
    await tenantRequest<void>(detailPath(target.terminal.id), signal, {
      method: 'PATCH', csrfToken, ifMatch: target.tag, body,
    })
    return refreshAfterChange(signal, target)
  }

  function designate(target: Detail, action: 'OFFLINE_GRANT' | 'OFFLINE_WITHDRAW') {
    if (role !== 'ADMIN') return
    run(async (signal) => {
      try {
        await patch(signal, target, { action })
        if (!signal.aborted) setNotice(action === 'OFFLINE_GRANT'
          ? 'Designación offline administrativa otorgada.'
          : 'Designación offline administrativa retirada.')
      } catch (error) {
        if (error instanceof TenantError && ![409, 412, 503].includes(error.status)) throw error
        if (signal.aborted) return
        setDetail(undefined)
        setTerminals(undefined)
        setHistory(undefined)
        setAudit(undefined)
        await refreshAfterChange(signal, target)
        if (!signal.aborted) setNotice(error instanceof TenantError && error.status === 412
          ? 'La instalación cambió. Revisá el estado actualizado antes de confirmar otra vez.'
          : 'La designación no pudo confirmarse. Revisá el estado actualizado.')
      }
    })
  }

  function configure(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!detail) return
    const submitter = (event.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null
    const action = submitter?.value
    const cashRegisterId = String(new FormData(event.currentTarget).get('register') ?? '')
    if (!cashRegisterId || (action !== 'LINK' && action !== 'AUTHORIZE')) return
    const target = detail
    run(async (signal) => {
      if (action === 'LINK') await patch(signal, target, { action, cashRegisterId })
      else {
        const identity = await reconcilePosCredential(target.terminal)
        if (!identity) {
          setNotice('Para autorizar, usá el navegador que posee la credencial de esta instalación.')
          return
        }
        const issued = await challenge(signal, {
          purpose: 'AUTHORIZE', terminalId: target.terminal.id, cashRegisterId,
        }, target.tag)
        await patch(signal, target, { action, cashRegisterId, proof: await proof(identity, issued) })
      }
      if (!signal.aborted) setNotice(action === 'LINK' ? 'Caja vinculada.' : 'Autorización en línea confirmada.')
    })
  }

  function rotate(target: Detail) {
    run(async (signal) => {
      const rotation = await stagePosRotation(target.terminal)
      const issued = await challenge(signal, {
        purpose: 'ROTATE', terminalId: target.terminal.id, candidatePublicKey: rotation.candidate.publicKey,
      }, target.tag)
      const signatures = await Promise.all([
        proof(rotation.predecessor, issued), signPosChallenge(rotation.candidate, issued.signingInput),
      ])
      const changed = await patch(signal, target, {
        action: 'ROTATE', proof: signatures[0], candidateSignature: signatures[1],
      })
      if (!signal.aborted) setNotice(changed?.hasCredential
        ? 'Credencial rotada y recuperada en este navegador.'
        : 'Volvé a consultar el detalle para recuperar la credencial.')
    })
  }

  function revoke(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!detail) return
    const target = detail
    const values = new FormData(event.currentTarget)
    if (!values.get('reason')) return
    run(async (signal) => {
      await patch(signal, target, { action: 'REVOKE', reason: reason(values.get('reason')) })
      if (!signal.aborted) setNotice('Instalación revocada.')
    })
  }

  function eligibility(terminal: Terminal) {
    run(async (signal) => {
      const identity = await readPosIdentity()
      if (!identity) {
        setNotice('Este navegador no tiene una identidad POS registrada.')
        return
      }
      try {
        const issued = await challenge(signal, { purpose: 'CHECK', terminalId: terminal.id })
        await post<void>(`${detailPath(terminal.id)}/eligibility`, signal, await proof(identity, issued))
        if (!signal.aborted) setNotice('Elegibilidad en línea acreditada en esta comprobación.')
      } catch (error) {
        if (!(error instanceof TenantError) || error.status !== 404) throw error
        setNotice('No se pudo acreditar elegibilidad para esta instalación.')
      }
    })
  }

  function moreTerminals() {
    if (!terminals?.nextCursor) return
    const previous = terminals
    run(async (signal) => {
      const next = await page<Terminal | ManagedTerminal>(path, signal, previous.nextCursor)
      if (!signal.aborted) setTerminals({ items: [...previous.items, ...next.items], nextCursor: next.nextCursor })
    })
  }

  function loadRegisters() {
    run(async (signal) => {
      const next = await page<Register>(`${scope}/cash-registers`, signal, registers?.nextCursor)
      if (!signal.aborted) setRegisters({ items: [...(registers?.items ?? []), ...next.items], nextCursor: next.nextCursor })
    })
  }

  function loadHistory(id: string) {
    run(async (signal) => {
      const next = await page<History>(`${detailPath(id)}/history`, signal, history?.nextCursor)
      if (!signal.aborted) setHistory({ items: [...(history?.items ?? []), ...next.items], nextCursor: next.nextCursor })
    })
  }

  function loadAudit() {
    run(async (signal) => {
      const next = await page<Audit>(auditPath, signal, audit?.nextCursor)
      if (!signal.aborted) setAudit({ items: [...(audit?.items ?? []), ...next.items], nextCursor: next.nextCursor })
    })
  }

  return (
    <section aria-label={`Instalaciones POS de ${store.name}`} aria-busy={busy}>
      <h4>Instalaciones POS</h4>
      <p role="status">{notice}</p>
      <button type="button" onClick={() => run(load)} disabled={busy}>Consultar instalaciones</button>
      {!storageReady && role && <p>Este navegador no tiene disponible el almacenamiento seguro de POS.</p>}
      {manage && storageReady && (
        <>
          <form aria-label="Registrar instalación de este navegador" onSubmit={enroll}>
            <label>Nombre de instalación <input name="name" required maxLength={240} /></label>
            <button type="submit" disabled={busy}>Registrar este navegador</button>
          </form>
          {local && (
            <details>
              <summary>Reemplazar identidad local</summary>
              <p>Creá una identidad nueva solo si corresponde reemplazar este navegador. La autorización de la identidad anterior deberá revocarse en su sucursal.</p>
              <button type="button" disabled={busy} onClick={() => run(async (signal) => {
                const replacement = await replacePosIdentity(local)
                if (!signal.aborted) {
                  enrolling.current = undefined
                  setLocal(replacement)
                  setDetail(undefined)
                  setNotice('Identidad nueva creada. Registrala y autorizala antes de operar.')
                }
              })}>Confirmar reemplazo local</button>
            </details>
          )}
        </>
      )}
      {terminals?.items.length === 0 && <p>No hay instalaciones disponibles.</p>}
      {terminals && (
        <ul>
          {terminals.items.map((item) => (
            <li key={item.id}>
              {item.name}{'state' in item ? ` · ${stateLabel[item.state]} · ${item.offlineDesignated ? 'Designación offline vigente' : 'Sin designación offline'}` : ''}
              {manage && <button type="button" disabled={busy} onClick={() => {
                setDetail(undefined)
                setHistory(undefined)
                setRegisters(undefined)
                run(async (signal) => { await inspect(item.id, signal) })
              }}>Ver detalle de {item.name}</button>}
              {storageReady && (!('state' in item) || item.state === 'AUTHORIZED') &&
                <button type="button" disabled={busy} onClick={() => eligibility(item)}>Comprobar elegibilidad de {item.name}</button>}
            </li>
          ))}
        </ul>
      )}
      {terminals?.nextCursor && <button type="button" disabled={busy} onClick={moreTerminals}>Más instalaciones</button>}
      {manage && detail && (
        <section aria-label={`Configuración de ${detail.terminal.name}`}>
          <h5>{detail.terminal.name}</h5>
          <p>{stateLabel[detail.terminal.state]}</p>
          <p>{detail.terminal.offlineDesignated ? 'Designación offline vigente' : 'Sin designación offline'}</p>
          <p>La designación es administrativa; no habilita la operación sin conexión.</p>
          {role === 'ADMIN' && detail.terminal.state === 'AUTHORIZED' && (
            <button type="button" disabled={busy} onClick={() => designate(detail,
              detail.terminal.offlineDesignated ? 'OFFLINE_WITHDRAW' : 'OFFLINE_GRANT')}>
              {detail.terminal.offlineDesignated ? 'Retirar designación offline' : 'Otorgar designación offline'}
            </button>
          )}
          {detail.terminal.state !== 'REVOKED' && (
            <>
              <button type="button" disabled={busy || Boolean(registers && !registers.nextCursor)}
                onClick={loadRegisters}>{registers ? 'Más cajas' : 'Consultar cajas activas'}</button>
              {registers && (
                <form aria-label="Configurar caja de la instalación" onSubmit={configure} key={detail.tag}>
                  <label>Caja activa
                    <select name="register" required defaultValue={detail.terminal.cashRegisterId ?? ''}>
                      <option value="">Seleccioná una caja</option>
                      {registers.items.filter((entry) => entry.state === 'ACTIVE').map((entry) => (
                        <option key={entry.id} value={entry.id}>{entry.name} ({entry.code})</option>
                      ))}
                    </select>
                  </label>
                  {detail.terminal.state === 'PENDING' &&
                    <button type="submit" value="LINK" disabled={busy}>Vincular caja</button>}
                  {detail.terminal.offlineDesignated && <p>Retirá la designación antes de cambiar de caja.</p>}
                  <button type="submit" value="AUTHORIZE" disabled={busy || !detail.hasCredential}>
                    {detail.terminal.state === 'PENDING' ? 'Autorizar en línea' : 'Reasignar caja'}
                  </button>
                </form>
              )}
              {detail.hasCredential && <button type="button" disabled={busy} onClick={() => rotate(detail)}>Rotar credencial</button>}
              <form aria-label="Revocar instalación" onSubmit={revoke}>
                <label>Motivo de revocación
                  <select name="reason" required defaultValue="">
                    <option value="">Seleccioná un motivo</option>
                    {Object.entries(reasonLabel).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
                  </select>
                </label>
                <button type="submit" disabled={busy}>Revocar instalación</button>
              </form>
            </>
          )}
          {(!history || history.nextCursor) && <button type="button" disabled={busy}
            onClick={() => loadHistory(detail.terminal.id)}>{history ? 'Más historial' : 'Consultar historial'}</button>}
          {history?.items.length === 0 && <p>No hay historial disponible.</p>}
          {history && <ol>{history.items.map((entry, index) => (
            <li key={index}>{formatTime.format(new Date(entry.occurredAt))} · {stateLabel[entry.state]}</li>
          ))}</ol>}
        </section>
      )}
      {role === 'ADMIN' && (!audit || audit.nextCursor) && (
        <button type="button" disabled={busy} onClick={loadAudit}>{audit ? 'Más eventos' : 'Consultar auditoría POS'}</button>
      )}
      {audit?.items.length === 0 && <p>No hay eventos de auditoría.</p>}
      {audit && <ol aria-label="Auditoría POS">{audit.items.map((entry) => (
        <li key={entry.id}>{formatTime.format(new Date(entry.occurredAt))} · {auditLabel[entry.action]} · {entry.name}
          {' · '}{entry.actorUserId}{entry.reason ? ` · ${reasonLabel[entry.reason]}` : ''}</li>
      ))}</ol>}
    </section>
  )
}
