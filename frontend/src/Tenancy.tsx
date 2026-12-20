import { useEffect, useRef, useState } from 'react'
import type { FormEvent, MouseEvent } from 'react'
import {
  listPage, TenantError, tenantListPath, tenantPath, tenantRequest, uuidPattern,
} from './tenantApi'
import type { Membership, ResultPage, Role, Store, TenantContext } from './tenantApi'
import { OperationalRoles } from './OperationalRoles'
import { CashRegisters } from './CashRegisters'
import { PosTerminals } from './PosTerminals'

const routePattern = new RegExp(`^/tenants/(${uuidPattern})/?$`)
const currentRoute = () => routePattern.exec(window.location.pathname)?.[1]
const pagePath = (id: string) => `/tenants/${id}`
const emptyPage = { items: [] }
const unavailable = 'No pudimos cargar los datos de la empresa.'
const selectionRejected = 'La empresa seleccionada ya no está disponible.'
const errorMessages: Record<string, string> = {
  CSRF_REJECTED: 'Actualizamos la sesión. Volvé a intentar el cambio.',
  FORBIDDEN: 'El rol vigente no permite esta operación.',
  INVALID_REQUEST: 'Revisá los datos ingresados.',
  LAST_ADMIN: 'La empresa debe conservar al menos un administrador activo.',
  NOT_FOUND: 'El recurso solicitado ya no está disponible.',
  STORE_CODE_CONFLICT: 'Ya existe una sucursal con ese código.',
  TARGET_NOT_ELIGIBLE: 'El usuario indicado no está disponible para esta asignación.',
}

type Cursor = 'tenants' | 'stores' | 'members'
type Data = {
  tenants: ResultPage<TenantContext>
  context?: TenantContext
  stores: ResultPage<Store>
  members: ResultPage<Membership>
}

export function Tenancy({ csrfToken, recheckSession }: { csrfToken: string; recheckSession: () => void }) {
  const [route, setRoute] = useState(currentRoute)
  const [operationalStore, setOperationalStore] = useState(() => new URLSearchParams(window.location.search).get('sucursal'))
  const [cashStore, setCashStore] = useState<string | null>(null)
  const [posStore, setPosStore] = useState<string | null>(null)
  const [data, setData] = useState<Data>()
  const [notice, setNotice] = useState('')
  const [checking, setChecking] = useState(true)
  const [revision, setRevision] = useState(0)
  const [cursors, setCursors] = useState<Partial<Record<Cursor, string>>>({})
  const [saving, setSaving] = useState(false)
  const pendingRead = useRef<AbortController | undefined>(undefined)
  const pendingWrite = useRef<AbortController | undefined>(undefined)
  const authorizedRoute = useRef<string | undefined>(undefined)
  const sessionCheck = useRef(recheckSession)
  sessionCheck.current = recheckSession

  function refresh(preserveDraft = false) {
    pendingRead.current?.abort()
    if (!preserveDraft) setData(undefined)
    setChecking(true)
    setRevision((value) => value + 1)
  }

  function navigate(tenant?: string, history: 'push' | 'replace' | 'keep' = 'push') {
    pendingRead.current?.abort()
    pendingWrite.current?.abort()
    pendingWrite.current = undefined
    setSaving(false)
    setData(undefined)
    setChecking(true)
    setCursors({})
    setRoute(tenant)
    setCashStore(null)
    setPosStore(null)
    setOperationalStore(history === 'keep' ? new URLSearchParams(window.location.search).get('sucursal') : null)
    setRevision((value) => value + 1)
    if (history !== 'keep') {
      window.history[history === 'replace' ? 'replaceState' : 'pushState'](
        null, '', tenant ? pagePath(tenant) : '/',
      )
    }
  }

  useEffect(() => {
    const onPop = () => navigate(currentRoute(), 'keep')
    const onFocus = () => {
      if (!pendingWrite.current) refresh(true)
    }
    window.addEventListener('popstate', onPop)
    window.addEventListener('focus', onFocus)
    return () => {
      window.removeEventListener('popstate', onPop)
      window.removeEventListener('focus', onFocus)
      pendingWrite.current?.abort()
    }
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    pendingRead.current = controller
    const { signal } = controller
    async function read() {
      try {
        const tenants = await listPage<TenantContext>(tenantListPath, signal, cursors.tenants)
        if (signal.aborted) return
        if (!route) {
          authorizedRoute.current = undefined
          setData({ tenants, stores: emptyPage, members: emptyPage })
          return
        }

        const path = tenantPath(route)
        const context = await tenantRequest<TenantContext>(`${path}/context`, signal)
        const stores = await listPage<Store>(`${path}/stores`, signal, cursors.stores)
        const members = context.role === 'ADMIN'
          ? await listPage<Membership>(`${path}/memberships`, signal, cursors.members)
          : emptyPage
        if (!signal.aborted) {
          authorizedRoute.current = route
          setData({ tenants, context, stores, members })
        }
      } catch (error: unknown) {
        if (signal.aborted) return
        setData(undefined)
        if (error instanceof TenantError && error.status === 401) {
          sessionCheck.current()
          setNotice('La sesión ya no está activa.')
        } else if (route && error instanceof TenantError && error.status === 404) {
          const previous = authorizedRoute.current
          authorizedRoute.current = undefined
          setNotice(selectionRejected)
          navigate(previous !== route ? previous : undefined, 'replace')
        } else {
          setNotice(unavailable)
        }
      } finally {
        if (!signal.aborted) setChecking(false)
      }
    }
    void read()
    return () => controller.abort()
  }, [route, revision, cursors])

  function select(event: MouseEvent<HTMLAnchorElement>, id: string) {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
    event.preventDefault()
    setNotice('')
    navigate(id)
  }

  function page(scope: Cursor, cursor?: string) {
    setCursors((previous) => ({ ...previous, [scope]: cursor }))
    refresh()
  }

  function openOperationalStore(store: string) {
    if (!route) return
    const next = operationalStore === store ? null : store
    setOperationalStore(next)
    window.history.pushState(null, '', next ? `${pagePath(route)}?sucursal=${encodeURIComponent(next)}` : pagePath(route))
  }

  async function save(path: string, method: 'POST' | 'PUT' | 'DELETE', body?: object) {
    if (pendingWrite.current || checking || !data?.context || data.context.role !== 'ADMIN') return
    pendingRead.current?.abort()
    const controller = new AbortController()
    pendingWrite.current = controller
    setSaving(true)
    setNotice('')
    try {
      await tenantRequest(path, controller.signal, { method, body, csrfToken })
      if (!controller.signal.aborted) refresh()
    } catch (error: unknown) {
      if (controller.signal.aborted) return
      if (error instanceof TenantError) {
        setNotice((error.code && errorMessages[error.code]) || unavailable)
        if (error.status === 401 || error.code === 'CSRF_REJECTED') sessionCheck.current()
        if ([401, 403, 404, 503].includes(error.status)) {
          setData(undefined)
          if (error.status !== 401) refresh()
        }
      } else {
        setNotice(unavailable)
        setData(undefined)
      }
    } finally {
      if (!controller.signal.aborted) {
        pendingWrite.current = undefined
        setSaving(false)
      }
    }
  }

  function onStore(event: FormEvent<HTMLFormElement>, store?: Store) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const code = String(values.get('code') ?? '')
    const name = String(values.get('name') ?? '').trim()
    if (!route || !name || name.length > 120 || !/^[A-Z0-9][A-Z0-9_-]{0,31}$/.test(code)) {
      setNotice(errorMessages.INVALID_REQUEST)
      return
    }
    const path = `${tenantPath(route)}/stores`
    void save(store ? `${path}/${encodeURIComponent(store.id)}` : path, store ? 'PUT' : 'POST', { code, name })
  }

  function onMembership(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const userId = String(values.get('userId') ?? '').trim()
    const role = values.get('role')
    if (!route || !new RegExp(`^${uuidPattern}$`).test(userId) || (role !== 'ADMIN' && role !== 'MEMBER')) {
      setNotice(errorMessages.INVALID_REQUEST)
      return
    }
    void save(`${tenantPath(route)}/memberships/${encodeURIComponent(userId)}`, 'PUT', { role })
  }

  return (
    <section className="tenancy" aria-labelledby="tenant-heading" aria-busy={checking}>
      <h2 id="tenant-heading">Empresas</h2>
      {notice && <p role="alert">{notice}</p>}
      {checking && <p aria-live="polite">Consultando empresas…</p>}
      {!checking && !data && <button type="button" onClick={() => refresh()}>Volver a consultar empresas</button>}
      {data && (
        <div hidden={checking}>
          {data.tenants.items.length === 0 && <p>No hay empresas disponibles.</p>}
          <nav aria-label="Empresas disponibles">
            <ul>
              {data.tenants.items.map(({ tenant }) => (
                <li key={tenant.id}>
                  <a href={pagePath(tenant.id)} aria-current={data.context?.tenant.id === tenant.id ? 'page' : undefined}
                    onClick={(event) => select(event, tenant.id)}>{tenant.name}</a>
                </li>
              ))}
            </ul>
          </nav>
          <Pager label="empresas" cursor={cursors.tenants} next={data.tenants.nextAfter}
            onPage={(next) => page('tenants', next)} disabled={saving || checking} />
          {data.context && route && (
            <article key={route} aria-label={data.context.tenant.name}>
              <p>{data.context.tenant.name} · {data.context.role}</p>
              <h3>Sucursales</h3>
              {data.stores.items.length === 0 && <p>No hay sucursales.</p>}
              <ul>
                {data.stores.items.map((store) => (
                  <li key={store.id}>
                    <span>{store.name} ({store.code})</span>
                    <button type="button" aria-expanded={operationalStore === store.id}
                      onClick={() => openOperationalStore(store.id)}>
                      Roles operativos de {store.name}
                    </button>
                    {operationalStore === store.id && data.context && (
                      <OperationalRoles key={`${route}/${store.id}/${data.context.role}`}
                        tenant={route} store={store} role={data.context.role} members={data.members.items}
                        csrfToken={csrfToken} recheckSession={recheckSession} />
                    )}
                    <button type="button" aria-expanded={cashStore === store.id}
                      onClick={() => setCashStore((current) => current === store.id ? null : store.id)}>
                      Cajas de {store.name}
                    </button>
                    {cashStore === store.id && data.context && (
                      <CashRegisters key={`${route}/${store.id}/${data.context.role}`}
                        tenant={route} store={store} csrfToken={csrfToken} recheckSession={recheckSession} />
                    )}
                    <button type="button" aria-expanded={posStore === store.id}
                      onClick={() => setPosStore((current) => current === store.id ? null : store.id)}>
                      Instalaciones POS de {store.name}
                    </button>
                    {posStore === store.id && data.context && (
                      <PosTerminals key={route + '/' + store.id + '/' + data.context.role}
                        tenant={route} store={store} csrfToken={csrfToken} recheckSession={recheckSession} />
                    )}
                    {data.context?.role === 'ADMIN' && (
                      <details>
                        <summary>Editar {store.name}</summary>
                        <StoreForm store={store} onSave={onStore} disabled={saving || checking} />
                      </details>
                    )}
                  </li>
                ))}
              </ul>
              <Pager label="sucursales" cursor={cursors.stores} next={data.stores.nextAfter}
                onPage={(next) => page('stores', next)} disabled={saving || checking} />
              {data.context.role === 'ADMIN' && (
                <>
                  <StoreForm onSave={onStore} disabled={saving || checking} />
                  <h3>Membresías</h3>
                  <ul>
                    {data.members.items.map((member) => (
                      <li key={member.userId}>
                        {member.userId} · {member.role} · {member.status === 'ACTIVE' ? 'Activa' : 'Revocada'}
                        {member.status === 'ACTIVE' && (
                          <button type="button" aria-label={`Revocar ${member.userId}`} disabled={saving || checking}
                            onClick={() => void save(
                              `${tenantPath(route)}/memberships/${encodeURIComponent(member.userId)}`, 'DELETE',
                            )}>Revocar</button>
                        )}
                      </li>
                    ))}
                  </ul>
                  <Pager label="membresías" cursor={cursors.members} next={data.members.nextAfter}
                    onPage={(next) => page('members', next)} disabled={saving || checking} />
                  <form onSubmit={onMembership}>
                    <label>UUID de usuario<input required name="userId" pattern={uuidPattern} /></label>
                    <label>Rol<select name="role"><option>MEMBER</option><option>ADMIN</option></select></label>
                    <button type="submit" disabled={saving || checking}>Asignar membresía</button>
                  </form>
                </>
              )}
            </article>
          )}
        </div>
      )}
    </section>
  )
}

function StoreForm({ store, onSave, disabled }: {
  store?: Store; onSave: (event: FormEvent<HTMLFormElement>, store?: Store) => void; disabled: boolean
}) {
  return (
    <form onSubmit={(event) => onSave(event, store)}>
      <label>{store ? `Código de ${store.name}` : 'Código de sucursal'}
        <input name="code" required maxLength={32} pattern={String.raw`[A-Z0-9][A-Z0-9_\-]*`} defaultValue={store?.code} />
      </label>
      <label>{store ? `Nombre de ${store.name}` : 'Nombre de sucursal'}
        <input name="name" required maxLength={120} defaultValue={store?.name} />
      </label>
      <button type="submit" disabled={disabled}>{store ? 'Guardar sucursal' : 'Crear sucursal'}</button>
    </form>
  )
}

function Pager({ label, cursor, next, onPage, disabled }: {
  label: string; cursor?: string; next?: string; onPage: (next?: string) => void; disabled: boolean
}) {
  return (
    <div className="tenant-pages">
      {cursor && <button type="button" onClick={() => onPage()} disabled={disabled}>Primeras filas de {label}</button>}
      {next && <button type="button" onClick={() => onPage(next)} disabled={disabled}>Más {label}</button>}
    </div>
  )
}
