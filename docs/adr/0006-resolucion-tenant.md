# ADR 0006 — Resolución del tenant por ruta

**Estado propuesto.** [Diseño US-003](../architecture/us-003.md) · [Contrato](../architecture/openapi-us-003.yaml)

## Decisión

El usuario selecciona una empresa por pestaña y React la representa en su ruta. Cada solicitud tenant-scoped incluye el UUID en la ruta de la API. `GET /api/tenants/{tenantId}/context` verifica y devuelve el contexto vigente sin modificar la sesión. Las funciones de listado y selección proceden de la identidad UUID autenticada por US-002. Una preferencia o una respuesta anterior solo ayuda a la navegación.

El backend comprueba la membresía activa y el rol para cada operación. Headers, cuerpo y claims OIDC quedan fuera de la decisión de tenant. El backend fija el contexto validado antes de acceder a recursos tenant-scoped. Para mutaciones, la transacción revalida permisos después del bloqueo. El contrato diferencia `401` de sesión, `403` de permiso insuficiente en tenant accesible y `404` genérico ante tenant o recurso fuera del ámbito autorizado. La sesión BFF y el CSRF de US-002 se conservan.

## Alternativas evaluadas

- Guardar el tenant activo en la sesión. Reduce datos visibles en las rutas, pero compartir cookie entre pestañas permite que un cambio de contexto altere la intención de otra.
- Enviar el tenant en un header o en el cuerpo. Dificulta rastrear qué tenant identifica a cada recurso y abre la posibilidad de contexto contradictorio.
- Subdominio por empresa. Separa orígenes, con costo adicional de DNS, TLS, cookies y operación que excede el alcance.

## Consecuencias

Cada solicitud queda atada a una empresa aunque cambie la selección visible de otra pestaña. El UUID visible es un selector y el servidor lo vuelve a verificar. La UI cancela lecturas anteriores al cambiar de empresa o identidad y descarta respuestas tardías. Una selección rechazada conserva el contexto previo solo si todavía está autorizado. Ante revocación se descartan datos y selección obsoleta. Auditoría evita registrar credenciales, cookies o cuerpos sensibles.
