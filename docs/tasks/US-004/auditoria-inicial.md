# Auditoría inicial de US-004

## Repositorio y Factory V2

- Workspace independiente `C:\Users\DELL\dev\products\commerce-saas`, remoto `Wottan/commerce-saas`. `main`, la referencia local `origin/main` y la rama `main` consultada por el conector de GitHub coinciden en `18c7f945ebb53c65ecb684bae45ba80fa890639d`, integración de US-003 por el PR #4. La consulta directa de Git por HTTPS falló por conectividad. El conector devolvió el SHA de la rama.
- El índice y los archivos versionados estaban limpios al inicio. El único cambio previo visible era `.harness-map.md`, sin seguimiento, con huella Git `26b73d673d72019a690694747e1d67537921b496`.
- La adopción de [Software Factory V2](../../maintenance/factory-v2.md) está integrada en `e874d6f`. La configuración local habilita `multi_agent_v2` con tres hilos por sesión. `codex-cli 0.172.0` informó `multi_agent_v2 stable true`. La sesión inició y recibió el resultado de un único subagente `product_analyst`, dentro del máximo de dos subagentes del producto.
- Se revisaron `README.md`, `AGENTS.md`, el [workflow enhance-product](../../../factory/workflows/enhance-product.md), las políticas de orquestación, seguridad, estándares y Definition of Done, la skill `idea-to-prd` y la plantilla de checkpoint.

## Capacidades disponibles

| Área | Evidencia integrada | Implicación para US-004 |
| --- | --- | --- |
| Identidad humana | `identity` mantiene UUID global, OIDC y sesión BFF. `IdentitySessionFilter` revalida identidad y aplica controles de origen y CSRF para mutaciones de navegador. [ADR 0003](../../adr/0003-oidc-y-sesiones-bff.md) y [ADR 0004](../../adr/0004-identidad-global-y-aprovisionamiento.md). | Reutilizar la persona autenticada para las acciones administrativas. Cada terminal necesita identidad propia de dispositivo. |
| Membresías | `TenancyModels` y V4 limitan el rol de empresa a `ADMIN` o `MEMBER`, con estado `ACTIVE` o `REVOKED`. Ambos consultan su contexto y sucursales. `ADMIN` administra sucursales y membresías. | Mantener los dos roles y sus permisos existentes. Las asignaciones operativas por sucursal requieren una definición nueva. |
| Sucursales y selección | `TenancyController` y el [OpenAPI de US-003](../../architecture/openapi-us-003.yaml) exponen listado de empresas propias, contexto, listado, alta, consulta y edición de sucursales, y listado, asignación y revocación de membresías. El tenant se resuelve por ruta y permiso vigente. La sucursal usa clave de empresa y UUID, con código único por empresa. | Conservar el tenant validado y verificar también la sucursal para cada recurso operativo. El contrato actual carece de baja de sucursal y asignaciones operativas. |
| Persistencia y carreras | V4 crea `tenant`, `store`, `tenant_membership` y `tenant_access_audit`. V5 aplica RLS obligatoria, separación de roles y funciones acotadas. `TenancyService` revalida tras el bloqueo de escrituras. La administración de membresías protege al último ADMIN elegible. | Extender el aislamiento por empresa a las entidades futuras y comprobar las reglas de sucursal y concurrencia además de RLS. |
| Auditoría | V5 registra aprovisionamiento, cambios de membresía y alta y edición de sucursales. La API de US-003 carece de consulta administrativa de auditoría. | Definir eventos para roles operativos, cajas y terminales con la misma exigencia de atomicidad. |
| Interfaz | `Tenancy.tsx` y `tenantApi.ts` implementan selección por ruta, listado de sucursales y formularios de ADMIN para sucursales y membresías. La UI restringe los controles visibles y el backend decide el acceso efectivo. | Reutilizar el contexto de empresa y mantener la validación de permisos en el servidor. |
| Cobertura | El baseline contiene `TenantIsolationIT`, `Tenancy.test.tsx`, pruebas E2E y evidencia previa en los [gates de US-003](../US-003/quality-gates.md). | La futura implementación deberá volver a ejecutar la regresión aplicable de US-001 a US-003 sobre su candidato. |

La [definición de US-003](../US-003.md), su [checkpoint de aprobación](../US-003/checkpoint.md), el [diseño](../../architecture/us-003.md), el [modelo](../../architecture/us-003-data.md) y los [ADR 0005](../../adr/0005-aislamiento-multiempresa.md) y [0006](../../adr/0006-resolucion-tenant.md) fijan las dependencias. El checkpoint acredita la aprobación humana aunque los documentos de diseño conservan encabezados de propuesta. El código y el contrato integrados todavía carecen de roles operativos por sucursal, cajas, terminales, credenciales de dispositivo y autorización offline.

La revisión fue documental y estática. Las suites de aplicación quedan registradas como `NOT RUN` para este incremento documental.
