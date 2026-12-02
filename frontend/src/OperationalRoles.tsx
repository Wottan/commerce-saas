import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { tenantPath, tenantRequest, tenantResponse, TenantError } from './tenantApi'
import type { Membership, Role, Store } from './tenantApi'

type OperationalRole = 'RESPONSABLE_SUCURSAL' | 'OPERADOR_CAJA'
type Access = { effectiveRole: 'ADMIN' | OperationalRole }
type Assignment = { userId: string; role: OperationalRole }
type AssignmentState = { state: 'ABSENT' | 'ACTIVE' | 'REVOKED'; role: OperationalRole | null }
type Audit = {
  id: string; occurredAt: string; actorUserId: string | null; targetUserId: string;
  action: 'GRANTED' | 'CHANGED' | 'REVOKED'; previousRole: OperationalRole | null;
  newRole: OperationalRole | null; reason: string | null
}
type Page<T> = { items: T[]; nextCursor: string | null }
type Editor = { userId: string; state: AssignmentState; tag: string }

const roleLabel: Record<OperationalRole | 'ADMIN', string> = {
  ADMIN: 'Administración de empresa',
  RESPONSABLE_SUCURSAL: 'Responsable de sucursal',
  OPERADOR_CAJA: 'Operador de caja',
}
const actionLabel = { GRANTED: 'Otorgamiento', CHANGED: 'Cambio', REVOKED: 'Retiro' }
const reasonLabel: Record<string, string> = {
  CHANGE_OF_DUTIES: 'Cambio de funciones', ACCESS_REVIEW: 'Revisión de acceso',
  SECURITY: 'Seguridad', MEMBERSHIP_REVOKED: 'Membresía revocada',
  PROMOTED_TO_ADMIN: 'Promoción a administrador', GLOBAL_SUSPENSION: 'Suspensión global',
}

export function OperationalRoles({ tenant, store, role, members, csrfToken, recheckSession }: {
  tenant: string; store: Store; role: Role; members: Membership[];
  csrfToken: string; recheckSession: () => void
}) {
  const path = `${tenantPath(tenant)}/stores/${encodeURIComponent(store.id)}`
  const [access, setAccess] = useState<Access>()
  const [assignments, setAssignments] = useState<Page<Assignment>>()
  const [audit, setAudit] = useState<Page<Audit>>()
  const [editor, setEditor] = useState<Editor>()
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(true)
  const pending = useRef<AbortController | undefined>(undefined)
  const sessionCheck = useRef(recheckSession)
  sessionCheck.current = recheckSession

  function handle(error: unknown) {
    setEditor(undefined)
    if (error instanceof TenantError) {
      if (error.status === 401 || error.code === 'CSRF_REJECTED') sessionCheck.current()
      if ([401, 403, 404].includes(error.status)) {
        setAccess(undefined)
        setAssignments(undefined)
        setAudit(undefined)
      }
      if (error.status === 412) {
        setNotice('La asignación cambió. Consultá el estado y confirmá nuevamente.')
        return
      }
      if (error.status === 409) {
        setNotice('El cambio ya no está disponible para esta asignación. Consultá el estado vigente.')
        return
      }
    }
    setNotice('No se pudo confirmar el resultado. Consultá el estado vigente antes de volver a intentar.')
  }

  async function load(signal: AbortSignal) {
    const current = await tenantRequest<Access>(`${path}/operational-access`, signal)
    if (signal.aborted) return
    setAccess(current)
    if (current.effectiveRole !== 'ADMIN') {
      setAssignments(undefined)
      setAudit(undefined)
      setEditor(undefined)
      return
    }
    const [roles, history] = await Promise.all([
      tenantRequest<Page<Assignment>>(`${path}/operational-assignments`, signal),
      tenantRequest<Page<Audit>>(`${path}/operational-audit`, signal),
    ])
    if (!signal.aborted) {
      setAssignments(roles)
      setAudit(history)
    }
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

  useEffect(() => {
    run(load)
    return () => {
      pending.current?.abort()
      pending.current = undefined
    }
  }, [path, role])

  function inspect(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const userId = String(new FormData(event.currentTarget).get('userId'))
    setEditor(undefined)
    run(async (signal) => {
      const response = await tenantResponse(`${path}/operational-assignments/${encodeURIComponent(userId)}`, signal)
      const state = await response.json() as AssignmentState
      const tag = response.headers.get('ETag')
      if (!tag) throw new Error('Falta versión de la asignación')
      if (!signal.aborted) setEditor({ userId, state, tag })
    })
  }

  function save(event: FormEvent<HTMLFormElement>, action: 'ASSIGN' | 'REVOKE') {
    event.preventDefault()
    if (!editor) return
    const values = new FormData(event.currentTarget)
    const body = action === 'ASSIGN' ? { action, role: values.get('role') } : { action, reason: values.get('reason') }
    const { userId, tag } = editor
    setEditor(undefined)
    run(async (signal) => {
      await tenantResponse(`${path}/operational-assignments/${encodeURIComponent(userId)}`, signal, {
        method: 'PUT', csrfToken, body, ifMatch: tag,
      })
      await load(signal)
      if (!signal.aborted) setNotice('Cambio confirmado.')
    })
  }

  function next(kind: 'assignments' | 'audit', cursor: string) {
    run(async (signal) => {
      const query = `?after=${encodeURIComponent(cursor)}`
      if (kind === 'assignments') {
        const result = await tenantRequest<Page<Assignment>>(`${path}/operational-assignments${query}`, signal)
        if (!signal.aborted) setAssignments(result)
      } else {
        const result = await tenantRequest<Page<Audit>>(`${path}/operational-audit${query}`, signal)
        if (!signal.aborted) setAudit(result)
      }
    })
  }

  return (
    <section aria-label={`Roles operativos de ${store.name}`} aria-busy={busy}>
      {notice && <p role="status">{notice}</p>}
      {access && <p>Acceso operativo: {roleLabel[access.effectiveRole]}</p>}
      <button type="button" disabled={busy} onClick={() => { setEditor(undefined); run(load) }}>
        Actualizar acceso operativo
      </button>
      {role === 'ADMIN' && access?.effectiveRole === 'ADMIN' && (
        <>
          <h4>Asignaciones vigentes</h4>
          <ul>{assignments?.items.map(({ userId, role }) => <li key={userId}>{userId} · {roleLabel[role]}</li>)}</ul>
          {assignments?.nextCursor && <button type="button" disabled={busy}
            onClick={() => next('assignments', assignments.nextCursor!)}>Más asignaciones</button>}
          {members.length > 0 && <form onSubmit={inspect}>
            <label>Usuario de la asignación<select name="userId" required>
              {members.map((member) => <option key={member.userId}>{member.userId}</option>)}
            </select></label>
            <button type="submit" disabled={busy}>Consultar asignación</button>
          </form>}
          {editor && <div key={editor.userId}>
            <p>{editor.userId} · {editor.state.role ? roleLabel[editor.state.role] : 'Sin rol vigente'}</p>
            <form onSubmit={(event) => save(event, 'ASSIGN')}>
              <label>Rol operativo<select name="role" defaultValue={editor.state.role ?? 'OPERADOR_CAJA'}>
                <option value="OPERADOR_CAJA">{roleLabel.OPERADOR_CAJA}</option>
                <option value="RESPONSABLE_SUCURSAL">{roleLabel.RESPONSABLE_SUCURSAL}</option>
              </select></label>
              <button type="submit" disabled={busy}>Guardar rol operativo</button>
            </form>
            {editor.state.state === 'ACTIVE' && <form onSubmit={(event) => save(event, 'REVOKE')}>
              <label>Motivo del retiro<select name="reason" required defaultValue="">
                <option value="" disabled>Seleccioná un motivo</option>
                {['CHANGE_OF_DUTIES', 'ACCESS_REVIEW', 'SECURITY'].map((reason) => (
                  <option key={reason} value={reason}>{reasonLabel[reason]}</option>
                ))}
              </select></label>
              <button type="submit" disabled={busy}>Retirar rol operativo</button>
            </form>}
          </div>}
          <h4>Auditoría de roles</h4>
          <ul>{audit?.items.map((event) => <li key={event.id}>
            <time dateTime={event.occurredAt}>{new Date(event.occurredAt).toLocaleString()}</time>
            {' · '}{actionLabel[event.action]} · {event.targetUserId} · {event.actorUserId ?? 'Operador'}
            {event.previousRole && ` · ${roleLabel[event.previousRole]}`}
            {event.newRole && ` → ${roleLabel[event.newRole]}`}
            {event.reason && ` · ${reasonLabel[event.reason]}`}
          </li>)}</ul>
          {audit?.nextCursor && <button type="button" disabled={busy}
            onClick={() => next('audit', audit.nextCursor!)}>Más eventos</button>}
        </>
      )}
    </section>
  )
}
