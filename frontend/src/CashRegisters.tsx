import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { TenantError, tenantPath, tenantRequest, tenantResponse } from './tenantApi'
import type { Store } from './tenantApi'

type Role = 'ADMIN' | 'RESPONSABLE_SUCURSAL' | 'OPERADOR_CAJA'
type RegisterState = 'ACTIVE' | 'RETIRED'
type Register = {
  id: string; code: string; name: string; state: RegisterState; createdAt: string; updatedAt: string
}
type History = {
  occurredAt: string; action: 'CREATED' | 'RETIRED'; previousState: 'ACTIVE' | null; newState: RegisterState
}
type Reason = 'REPLACEMENT' | 'STORE_REORGANIZATION' | 'OTHER'
type Audit = Omit<History, 'action'> & {
  id: string; registerId: string; actorUserId: string; action: History['action'] | 'RENAMED';
  result: 'CONFIRMED'; previousName: string | null; newName: string | null; reason: Reason | null
}
type Page<T> = { items: T[]; nextCursor: string | null }
type Detail = { register: Register; tag: string | null }
type Change = { action: 'RENAME'; name: string } | { action: 'RETIRE'; reason: Reason }

const actions = { CREATED: 'Alta', RENAMED: 'Cambio de nombre', RETIRED: 'Baja' }
const states = { ACTIVE: 'Activa', RETIRED: 'Dada de baja' }
const reasons = { REPLACEMENT: 'Reemplazo', STORE_REORGANIZATION: 'Reorganización de sucursal', OTHER: 'Otro' }
const timeFormat = new Intl.DateTimeFormat('es-AR', { dateStyle: 'short', timeStyle: 'short' })
const asciiTrim = (value: string) => value.replace(/^ +| +$/g, '')

function validName(value: string) {
  const name = asciiTrim(value)
  const length = [...name].length
  return [...value].length <= 256 && length >= 1 && length <= 120
    && !/[\u0000-\u001f\u007f-\u009f\ud800-\udfff]/u.test(name)
}

function pageRequest<T>(path: string, signal: AbortSignal, cursor?: string) {
  return tenantRequest<Page<T>>(cursor ? `${path}?after=${encodeURIComponent(cursor)}` : path, signal)
}

export function CashRegisters({ tenant, store, csrfToken, recheckSession }: {
  tenant: string; store: Store; csrfToken: string; recheckSession: () => void
}) {
  const scope = `${tenantPath(tenant)}/stores/${encodeURIComponent(store.id)}`
  const path = `${scope}/cash-registers`
  const [role, setRole] = useState<Role>()
  const [registers, setRegisters] = useState<Page<Register>>()
  const [detail, setDetail] = useState<Detail>()
  const [history, setHistory] = useState<Page<History>>()
  const [audit, setAudit] = useState<Page<Audit>>()
  const [editor, setEditor] = useState<Change['action']>()
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(true)
  const pending = useRef<AbortController | undefined>(undefined)
  const sessionCheck = useRef(recheckSession)
  sessionCheck.current = recheckSession
  const canManage = role === 'ADMIN' || role === 'RESPONSABLE_SUCURSAL'
  const registerPath = (id: string) => `${path}/${encodeURIComponent(id)}`

  function clearDetail() {
    setEditor(undefined)
    setDetail(undefined)
    setHistory(undefined)
  }

  function handle(error: unknown) {
    if (error instanceof TenantError) {
      if (error.status === 401 || error.code === 'CSRF_REJECTED') sessionCheck.current()
      if ([401, 403, 404].includes(error.status)) {
        setRole(undefined)
        setRegisters(undefined)
        setAudit(undefined)
        clearDetail()
        setNotice('Las cajas ya no están disponibles en esta sucursal.')
        return
      }
      if (error.code === 'CASH_REGISTER_CODE_UNAVAILABLE') {
        setNotice('El código ya está ocupado o reservado en esta sucursal.')
        return
      }
      if (error.status === 400) {
        setNotice('Revisá los datos ingresados.')
        return
      }
    }
    setNotice('No se pudo completar la consulta. Volvé a consultar las cajas.')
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
    if (signal.aborted) return
    const page = await pageRequest<Register>(path, signal)
    if (signal.aborted) return
    setRole(access.effectiveRole)
    setRegisters(page)
    setAudit(undefined)
    clearDetail()
  }

  useEffect(() => {
    run(load)
    return () => {
      pending.current?.abort()
      pending.current = undefined
    }
  }, [scope])

  async function readDetail(id: string, signal: AbortSignal) {
    const response = await tenantResponse(registerPath(id), signal)
    const register = await response.json() as Register
    const tag = response.headers.get('ETag')
    if (signal.aborted) return
    const result = { register, tag }
    setDetail(result)
    return result
  }

  function inspect(id: string) {
    clearDetail()
    run(async (signal) => { await readDetail(id, signal) })
  }

  function openEditor(action: Change['action']) {
    if (!detail) return
    const { id } = detail.register
    setEditor(undefined)
    run(async (signal) => {
      const fresh = await readDetail(id, signal)
      if (!fresh) return
      if (fresh.tag && fresh.register.state === 'ACTIVE') setEditor(action)
      else setNotice('La caja ya no se puede editar.')
    })
  }

  function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const values = new FormData(form)
    const code = String(values.get('code'))
    const name = String(values.get('name'))
    if (code.length > 128 || !/^ *[A-Za-z0-9][A-Za-z0-9_-]{0,31} *$/.test(code) || !validName(name)) {
      setNotice('Ingresá un código y un nombre válidos.')
      return
    }
    run(async (signal) => {
      await tenantRequest<Register>(path, signal, { method: 'POST', csrfToken, body: { code, name } })
      if (signal.aborted) return
      form.reset()
      await load(signal)
    })
  }

  function change(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!detail?.tag || !editor) return
    const { register: { id }, tag } = detail
    const values = new FormData(event.currentTarget)
    const name = String(values.get('name') ?? '')
    const reason = String(values.get('reason') ?? '')
    if (editor === 'RENAME' && !validName(name)) {
      setNotice('Ingresá un nombre válido.')
      return
    }
    if (editor === 'RETIRE' && !Object.hasOwn(reasons, reason)) {
      setNotice('Elegí un motivo de baja.')
      return
    }
    const body: Change = editor === 'RENAME' ? { action: editor, name } : { action: editor, reason: reason as Reason }
    run(async (signal) => {
      let message = ''
      setEditor(undefined)
      try {
        await tenantResponse(registerPath(id), signal, { method: 'PATCH', csrfToken, body, ifMatch: tag })
      } catch (error: unknown) {
        if (signal.aborted) return
        if (error instanceof TenantError && ![409, 412, 428, 503].includes(error.status)) throw error
        message = error instanceof TenantError && error.status === 412
          ? 'La caja cambió. Revisá el estado vigente y confirmá nuevamente.'
          : 'Revisá el estado vigente antes de volver a confirmar el cambio.'
      }
      if (signal.aborted) return
      clearDetail()
      setAudit(undefined)
      setRegisters(undefined)
      await load(signal)
      if (signal.aborted) return
      await readDetail(id, signal)
      if (signal.aborted) return
      setNotice(message)
    })
  }

  function auditPage(cursor?: string) {
    run(async (signal) => {
      const page = await pageRequest<Audit>(`${scope}/cash-register-audit`, signal, cursor)
      if (!signal.aborted) setAudit(page)
    })
  }

  function historyPage(id: string, cursor?: string) {
    run(async (signal) => {
      const page = await pageRequest<History>(`${registerPath(id)}/history`, signal, cursor)
      if (!signal.aborted) setHistory(page)
    })
  }

  return (
    <section aria-label={`Cajas de ${store.name}`} aria-busy={busy}>
      <h4>Cajas</h4>
      {notice && <p role="alert">{notice}</p>}
      {busy && <p role="status">Consultando cajas…</p>}
      <button type="button" disabled={busy} onClick={() => run(load)}>Volver a consultar cajas</button>
      {registers && (
        <>
          {!registers.items.length && <p>No hay cajas disponibles.</p>}
          <ul>
            {registers.items.map((register) => (
              <li key={register.id}>
                <button type="button" disabled={busy} onClick={() => inspect(register.id)}>
                  {register.code} · {register.name}
                </button> {states[register.state]}
              </li>
            ))}
          </ul>
          {registers.nextCursor && <button type="button" disabled={busy} onClick={() => {
            clearDetail()
            run(async (signal) => {
              const page = await pageRequest<Register>(path, signal, registers.nextCursor ?? undefined)
              if (!signal.aborted) setRegisters(page)
            })
          }}>Más cajas</button>}
        </>
      )}
      {canManage && (
        <form onSubmit={create}>
          <label>Código de caja<input name="code" maxLength={128} required /></label>
          <label>Nombre de caja<input name="name" maxLength={512} required /></label>
          <button type="submit" disabled={busy}>Crear caja</button>
        </form>
      )}
      {detail && (
        <section aria-label={`Detalle de ${detail.register.code}`}>
          <h5>{detail.register.code} · {detail.register.name}</h5>
          <p>{states[detail.register.state]}</p>
          <dl>
            <dt>Creación</dt><dd><DateValue value={detail.register.createdAt} /></dd>
            <dt>Última actualización</dt><dd><DateValue value={detail.register.updatedAt} /></dd>
          </dl>
          {canManage && detail.tag && detail.register.state === 'ACTIVE' && (
            <>
              <button type="button" disabled={busy} onClick={() => openEditor('RENAME')}>Cambiar nombre</button>
              <button type="button" disabled={busy} onClick={() => openEditor('RETIRE')}>Dar de baja</button>
            </>
          )}
          {editor && (
            <form onSubmit={change}>
              {editor === 'RENAME' ? (
                <label>Nuevo nombre<input name="name" maxLength={512} required defaultValue={detail.register.name} /></label>
              ) : (
                <>
                  <p>La baja es definitiva y el código queda reservado.</p>
                  <label>Motivo de baja<select name="reason" required defaultValue="">
                    <option value="">Elegí un motivo</option>
                    {Object.entries(reasons).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                  </select></label>
                </>
              )}
              <button type="submit" disabled={busy}>{editor === 'RENAME' ? 'Guardar nombre' : 'Confirmar baja'}</button>
              <button type="button" disabled={busy} onClick={() => setEditor(undefined)}>Cancelar</button>
            </form>
          )}
          {canManage && <button type="button" disabled={busy}
            onClick={() => historyPage(detail.register.id)}>Consultar historial de estado</button>}
          {canManage && history && (
            <>
              <h6>Historial de estado</h6>
              {!history.items.length && <p>No hay cambios de estado.</p>}
              <ul>{history.items.map((event) => (
                <li key={event.action}>{actions[event.action]} · <DateValue value={event.occurredAt} />
                  {' · '}{event.previousState && `${states[event.previousState]} → `}{states[event.newState]}</li>
              ))}</ul>
              {history.nextCursor && <button type="button" disabled={busy}
                onClick={() => historyPage(detail.register.id, history.nextCursor ?? undefined)}>Más cambios de estado</button>}
            </>
          )}
        </section>
      )}
      {role === 'ADMIN' && <button type="button" disabled={busy}
        onClick={() => auditPage()}>Consultar auditoría de cajas</button>}
      {role === 'ADMIN' && audit && (
        <section aria-label="Auditoría de cajas">
          <h5>Auditoría de cajas</h5>
          {!audit.items.length && <p>No hay cambios de cajas registrados.</p>}
          <ul>{audit.items.map((event) => (
            <li key={event.id}>
              {actions[event.action]} · Confirmado · <DateValue value={event.occurredAt} />
              <dl>
                <dt>Caja</dt><dd>{event.registerId}</dd>
                <dt>Actor</dt><dd>{event.actorUserId}</dd>
                <dt>Estado</dt><dd>{event.previousState && `${states[event.previousState]} → `}{states[event.newState]}</dd>
                <dt>Nombre</dt><dd>{event.previousName && `${event.previousName} → `}{event.newName}</dd>
                {event.reason && <><dt>Motivo</dt><dd>{reasons[event.reason]}</dd></>}
              </dl>
            </li>
          ))}</ul>
          {audit.nextCursor && <button type="button" disabled={busy}
            onClick={() => auditPage(audit.nextCursor ?? undefined)}>Más eventos de cajas</button>}
        </section>
      )}
    </section>
  )
}

function DateValue({ value }: { value: string }) {
  return <time dateTime={value}>{timeFormat.format(new Date(value))}</time>
}
