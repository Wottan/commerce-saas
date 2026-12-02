# Quality Gates — US-004.2

Nivel 3 local, 2 de diciembre de 2026. Windows, Java 21.0.11, Node 24.21.0, npm 11.19.0, Docker 29.6.2 y PostgreSQL 16.16. Rama `feat/commerce-saas-us-004-2` sobre `55fda6341a05d4eb35a681551c9a00d595683c69`. El [manifiesto histórico](candidate.sha256) vincula los controles al candidato publicado. El [handoff de auditoría](audit-pr6.md) registra la validación focalizada del delta local y su propio inventario.

| Control | Estado | Evidencia y alcance |
| --- | --- | --- |
| Factory V2.1.0 y dependencia | PASS | Release estable en `f241d097` con 24 de 26 archivos idénticos y dos personalizaciones esperadas. PR #5 integrado y CI de US-004.1 exitosa en [head del PR](https://github.com/Wottan/commerce-saas/actions/runs/46784740356/job/143131693339) y [merge en main](https://github.com/Wottan/commerce-saas/actions/runs/46785979131). |
| Aceptación y regresión | PASS | Trazabilidad C2-01 a C2-09 abajo. Los escenarios incluyen el baseline US-001 a US-004.1. |
| Maven Wrapper verify | PASS | `backend/target/us0042-maven.log`, exit 0. 34 Surefire y 27 Failsafe, cero fallos, errores u omisiones. El JAR es el mismo que usaron ambos verificadores posteriores. |
| Paginación y planes | PASS | `backend/target/us0042-pagination.log`, exit 0, una integración adicional. `EXPLAIN (ANALYZE, BUFFERS)` observó índices para consulta acotada en 4.000 cajas y 4.000 eventos. También verificó desempate temporal por UUID, tamaño 1 y alcance al reutilizar un cursor. |
| Concurrencia focalizada | PASS | `backend/target/us0042-concurrency.log`, exit 0. Volvió a ejecutar la prueba ampliada de concurrencia, con alta equivalente e incompatible y ambos órdenes de renombre y baja. Conservó los conteos de auditoría. |
| Build y Vitest | PASS | `npm.cmd run build` exit 0. `npm.cmd test` exit 0, 16 pruebas en cuatro archivos. `frontend/test-results/vitest.xml`. |
| Playwright bootstrap | PASS | `node infra/verify-bootstrap.mjs` exit 0, un escenario. Dos arranques, V1 con el mismo checksum, caída y recuperación de PostgreSQL. `backend/target/us0042-bootstrap.log`. |
| Playwright autenticado y reversión | PASS | `node infra/verify-auth.mjs` exit 0, seis escenarios del candidato con Keycloak y dos del JAR de US-004.1. `backend/target/us0042-auth.log`, `frontend/test-results/e2e-auth.xml` y `e2e-rollback.xml`. |
| OpenAPI | PASS | Swagger Parser 2.1.27, exit 0, cuatro rutas, seis operaciones y cero diagnósticos. Los tres artefactos aprobados conservan sus huellas. |
| Autenticación, autorización y sesión | PASS | Pruebas de BFF, cookies, CSRF, permisos efectivos, sucursal y RLS real. La revisión independiente corroboró autorización antes del resultado condicional y privilegios restringidos. |
| OIDC negativo | PASS | Regresión de firma, emisor, audiencia y nonce en JUnit. Playwright rechazó una identidad no aprovisionada. |
| Flyway y privilegios | PASS | Instalaciones limpias hasta V7 y V6 → V7 con datos. En la primera ejecución falló la concesión de EXECUTE con SQLSTATE `42501`. El grant se ejecuta ahora como el propietario de V6, con restauración del rol del migrador. La suite final pasó. |
| Dependencias Java | PASS reutilizado | OSV 2.0.2 sobre SBOM CycloneDX del [baseline](../US-004/quality-gates.md). POM intacto y 55 JAR anidados con nombres y bytes idénticos al binario compilado de `55fda63`. Los avisos previos de Spring MVC dependen de SSE de fragmentos o XSLT, ausentes del uso de cajas. Los avisos de Commons Compress correspondían a dependencias fuera del ejecutable. Límite temporal del análisis, base OSV del 1 de diciembre de 2026. |
| Dependencias npm | PASS reutilizado | OSV 2.0.2 offline con cero avisos en 117 entradas del mismo lockfile y base del 1 de diciembre de 2026. POM, manifiesto JS, lockfile y workflow comparados con `git diff`. [Evidencia del baseline](../US-004/quality-gates.md) |
| npm audit | NOT RUN | Se conservó el análisis offline del lockfile. La política sujeta el envío del grafo al registro a autorización. |
| Imágenes de prueba | PASS reutilizado | Trivy 0.70.0, mismos digests de PostgreSQL y Keycloak, mismo perfil aislado y exposición de red. Se preserva el análisis de aplicabilidad de los avisos y las fechas de base del 1 de diciembre de 2026. [Evidencia por digest](../US-004/quality-gates.md) |
| Imagen de aplicación | NOT APPLICABLE | El candidato produce un JAR y un build Vite. |
| GitHub Actions local | PASS | Actionlint 1.7.7, exit 0 sobre `.github/workflows/bootstrap.yml`. |
| CI remota del candidato publicado | PASS | [CI #46916262232](https://github.com/Wottan/commerce-saas/actions/runs/46916262232) sobre `0a310dd2461b9f2cb858a090e2a49f4ef4fa3f0c`. El delta local de auditoría requiere CI propia al publicarse. |
| Secretos, alcance y espacios | PASS | Gitleaks 8.24.2 en los archivos del candidato y del handoff con redacción completa. `git diff --check` y comprobación explícita de archivos nuevos sin diagnósticos. El historial anterior conserva la evidencia del baseline. |
| Datos sensibles en logs y artefactos | PASS | Revisión de la muestra de logs de Maven y verificadores y XML de pruebas. Cero coincidencias para JWT, valores Bearer y códigos de callback. Las denegaciones del módulo registran un código controlado. |
| QA, seguridad y reviewer | PASS | QA independiente cotejó resultados ejecutados y criterios. Seguridad verificó SQL, HTTP, UI y el delta de V7 con huella `FD74F6EA`. Reviewer confirmó la huella completa del candidato y el delta de concurrencia. Sin hallazgos bloqueantes. |

## Precisiones del Architecture Gate

| Control | Estado | Evidencia |
| --- | --- | --- |
| AG-01 | PASS | `cashRegisterEffectivePrivilegeMatrixUsesSeparateOwnersAndScopedPolicies` verificó propietarios, políticas, FORCE RLS, concesiones, separación de roles y ejecución del helper público de V6 desde los roles internos. |
| AG-02 | PASS | `cashRegisterRlsRejectsDirectDmlCrossedKeysAndStaleConnectionContext` probó contexto ausente e inválido, DML directo, SET ROLE, función interna, actor de auditoría, FK cruzadas y reutilización de la conexión tras commit y rollback. |
| AG-03 | PASS | `CashRegisterControllerTest` verificó bytes UTF-8 y precondiciones GET tras autorizar. Playwright confirmó nombre Unicode, fechas UTC con seis decimales, 304 con tag equivalente, nuevo cuerpo y ETag tras renombrar y 412 al reutilizar el tag anterior para PATCH. En GET, `If-Match` usa comparación fuerte y `If-None-Match` usa comparación débil, con `Cache-Control: no-store`. Se aplicó la semántica de cabeceras HTTP opcionales conservando el OpenAPI aprobado. [RFC 9110, sección 13](https://www.rfc-editor.org/rfc/rfc9110.html#section-13) |
| AG-04 | PASS | MockMvc y Playwright enviaron UTF-8 mal formado y escapes JSON con sustitutos sin pareja. El código de error fue `INVALID_REQUEST`. MockMvc también comprobó que un par válido conserva el carácter suplementario. |
| AG-05 | PASS | `cashRegisterConcurrentWritesMeasureTenantMutexAndPreserveOneChange` observó la espera en `pg_locks` y registró 31.402 µs en la suite completa y 38.929 µs en la petición del caso focal ampliado. Mediciones puntuales bajo contención deliberada del fixture local. |
| AG-06 | PASS local | JAR de US-004.1 compilado desde el archivo Git de `55fda6341a05d4eb35a681551c9a00d595683c69`. Salud, OIDC y acceso operativo funcionaron sobre V7. Se conservaron las huellas de una caja y tres eventos, además de la versión 7. El workflow del PR comprobó el binario del candidato, sin habilitar `COMMERCE_ROLLBACK_BASELINE_JAR`. La regresión del binario anterior corresponde al fixture local. |

## Trazabilidad de aceptación

| Criterio | Evidencia ejecutada |
| --- | --- |
| C2-01 | `cashRegisterLifecycleKeepsCodeNameAtCreationAndAuditProjections`. Altas con dos códigos en la sucursal y mismo código disponible en otra. Playwright creó la caja mediante UI. |
| C2-02 | Mismo caso de ciclo de vida, suite HTTP, Vitest y Playwright de cajas. ADMIN ve auditoría, responsable gestiona y consulta historial, operador solo consulta activas y un MEMBER sin asignación queda fuera. |
| C2-03 | `cashRegisterRlsRejectsDirectDmlCrossedKeysAndStaleConnectionContext`, caso de ciclo de vida, prueba de alcance del cursor y pruebas de cambio de contexto en React y navegador. |
| C2-04 | Ciclo de vida, `cashRegisterConcurrentWritesMeasureTenantMutexAndPreserveOneChange` y prueba HTTP de Location/replay. Equivalencia por nombre original incluso tras renombre y conflicto por código incompatible o reservado. |
| C2-05 | Ciclo de vida y E2E de cajas. UUID y código preservados, baja definitiva con motivo e historial de alta y baja. |
| C2-06 | Ciclo de vida, concurrencia, pruebas HTTP de 412/428, Vitest de recuperación y Playwright con tag obsoleto real. |
| C2-07 | `cashRegisterAssignmentRevocationAndWritesFollowBothConfirmationOrders` y `cashRegisterWriteSerializesWithMembershipAndGlobalIdentityTransitions`. Ambas secuencias con retiro de asignación, revocación, democión y suspensión. |
| C2-08 | `cashRegisterChangesRollbackWheneverTheirAuditCannotPersist`, auditoría por rol y Playwright. Reversión de alta, edición y baja inducida por fallo de auditoría, con eventos atribuibles en los cambios confirmados. |
| C2-09 | Maven Wrapper, bootstrap, autenticación/tenancy y Playwright de roles operativos. La migración preserva asignación, auditoría y precondición V6. |

## Huellas de los registros ejecutados

| Archivo en `backend/target` | SHA-256 |
| --- | --- |
| `us0042-maven.log` | `5869F239F8611D6E34D555FA453D597D7F545604E18534468A47A534B626880B` |
| `us0042-pagination.log` | `AAD355459964A0BAC9377D7EB6E558C4A84E0483F387B173CA2D4E693EAC73F1` |
| `us0042-concurrency.log` | `808D0F9A23CD06818D8B933EA90C890F48A6D0925AFE3875BC1B3CF9DA37EFA0` |
| `us0042-bootstrap.log` | `95DCB5A076611F88F1DD0B9741A630CEB4449E8240E3907E2B061769CDA972E4` |
| `us0042-auth.log` | `B01F2F79D5092B4F70C1FC448069C1BB5E677315396E7F00B03A4E394515B4BA` |

La ejecución focal de concurrencia reemplaza el XML de `TenantIsolationIT` en la ubicación por defecto. El log completo conserva el resultado de la suite inicial. Las pruebas focalizadas cambiaron únicamente los insumos de prueba y conservaron el JAR ejecutado por Playwright.
