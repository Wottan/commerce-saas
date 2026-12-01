# US-004.1 — Quality gates del candidato

Nivel 3 de Factory. Base `18c7f945ebb53c65ecb684bae45ba80fa890639d`. La huella del candidato local es `6afa280adb1d4984cb796baed2f9d8835bd108cd` y cubre 35 rutas modificadas o nuevas, incluidos los cambios previos de Factory y del tooling. Se calcula con `git hash-object --stdin` sobre líneas `ruta blob` ordenadas a partir del diff contra HEAD y los archivos sin seguimiento. Se excluyen este informe, el checkpoint y el handoff. SHA-256 del JAR local `f320fb4f72e37b3b17257977e76a66e04cff9dd59ae9aab9cd3bd40c31440db9`.

| Control | Resultado y evidencia |
| --- | --- |
| Maven Wrapper y Java 21 | **PASS**, 29 Surefire y 15 Failsafe, 0 fallos, errores u omisiones. `backend/target/us004-1-verify.log` y XML de Surefire/Failsafe. |
| Flyway y PostgreSQL 16.16 | **PASS**. Arranque limpio, actualización V5 a V6, validación del historial, RLS y privilegios sobre roles reales. Suite `TenantIsolationIT` con 11 casos. |
| Frontend | **PASS**. `npm ci` instaló 91 paquetes, `npm run build` ejecutó TypeScript/Vite y Vitest pasó 11 casos. |
| Playwright bootstrap | **PASS**, 1 prueba. Caída y recuperación de PostgreSQL. Los dos arranques confirmaron V1 con `1\|-48925640\|t`. `backend/target/us004-1-bootstrap.log`. |
| Playwright autenticación y multiempresa | **PASS**, 5 pruebas con Keycloak, regresiones US-002/003 y flujo de US-004.1. El primer intento falló en el selector exacto de sucursal tras añadir el botón. El marcado corregido pasó el verificador completo. `backend/target/us004-1-auth.log`. |
| OpenAPI 0.2.0 | **PASS**, Swagger Parser 2.1.27 con cuatro rutas, cinco operaciones y cero diagnósticos. Se reutilizó la evidencia del mismo blob y se verificaron la precondición y las respuestas del contrato. |
| QA, code review y seguridad | **PASS** en revisión local independiente. Se corrigieron el grant heredado que admitía insertar épocas y la cobertura insuficiente de transacciones. Las pruebas nuevas comprobaron ambas correcciones. |
| Gitleaks 8.24.2 | **PASS**, 0 hallazgos en archivos modificados y nuevos, y 0 en 5 commits de historial, con redacción de hallazgos. |
| Logs y reportes | **PASS** en la muestra de seis logs y XML, con cero coincidencias de JWT, valores Bearer y códigos de callback. |
| Java, OSV Scanner 2.0.2 | **PASS tras análisis de aplicabilidad**. Escaneo offline de 102 componentes CycloneDX. Reprodujo los cuatro avisos de US-003. |
| npm, OSV Scanner 2.0.2 | **PASS**, offline, 117 entradas del lockfile y cero avisos. No se ejecutó `npm audit` por separado. |
| Imágenes de prueba, Trivy 0.70.0 | **PASS tras análisis de aplicabilidad**, limitado al fixture aislado. El escaneo de ambos digests `linux/amd64` terminó con código 0. Se recuperaron los JSON completos y se evaluaron sus hallazgos altos y críticos. |
| GitHub Actions | **NOT RUN** para el candidato local. El workflow conserva su blob de la base y su evidencia de validación previa. Ejecutar CI remota requiere las aprobaciones de integración correspondientes. |
| Imagen de la aplicación | **NOT APPLICABLE**. El candidato genera un JAR y un build de Vite. Las imágenes del fixture se verifican por separado. |
| Reversión al binario anterior sobre V6 | **NOT RUN**. El handoff propone recuperación hacia delante y deja la validación de esa alternativa para una autorización específica. |

Los avisos GHSA-4265-ccf5-phj5 y GHSA-4g9r-vxhx-9pgx corresponden a Commons Compress 1.24.0, corregido en 1.26.0 y ausente del JAR ejecutable. Los avisos GHSA-j9f9-w8pj-32f8 y GHSA-pc63-qcmh-9cmg corresponden a Spring MVC 6.2.19 y requieren renderizado SSE de fragmentos o vistas XSLT. US-004.1 añade rutas REST JSON y no usa esas funciones. El baseline documenta Spring Framework 7.0.9 como corrección OSS. [Evaluación de US-003](../US-003/quality-gates.md)

## Hallazgos de las imágenes de prueba

Se usó la base de vulnerabilidades actualizada el 1 de diciembre de 2026 a las 13:06 UTC y la base Java de las 01:00 UTC. Se conservaron todos los resultados del escáner. Keycloak registró 71 coincidencias, cinco altas. PostgreSQL registró 88 coincidencias, 34 altas y una crítica. Los informes locales son `backend/target/us004-1-trivy-1.json` (Keycloak, SHA-256 `d51e2776652d6485eebc9143858d4c8cb5409d2aa442462324e059a1876a8075`) y `backend/target/us004-1-trivy-2.json` (PostgreSQL, SHA-256 `e28dc99c505a161d1bfde0ff8e2ae76afd198a890d35b13e701ef6e3e77f1fa7`).

| Hallazgo | Aplicabilidad en este candidato | Corrección y mitigación |
| --- | --- | --- |
| PostgreSQL, `gosu` con Go 1.24.6. CVE-2025-68121 crítica y 25 altas en la biblioteca estándar. | Trivy ubica todos los avisos en `/usr/local/bin/gosu`. El entrypoint lo usa para cambiar de usuario al arrancar. El fixture no le entrega tráfico TLS, HTTP, DNS, correo, XML, ASN.1 ni entradas de aplicación. La crítica requiere reanudación TLS con configuración de confianza cambiada. | Para la crítica, Go 1.24.13 o 1.25.7 según rama. Para el conjunto, el reporte incluye correcciones hasta Go 1.26.10 o 1.27.3. Renovar el digest con un `gosu` recompilado y reescanear si cambia el uso. [Aviso de Go](https://pkg.go.dev/vuln/GO-2026-4337) |
| PostgreSQL, `libxml2` 2.13.9-r2. Siete altas. | Las rutas y migraciones usan JSON y SQL parametrizado, sin invocar procesamiento XML o `xmlcatalog` ni entregar XML externo al fixture. | Trivy reporta parches entre `2.13.9-r3` y `2.13.9-r5`. Buscar un digest que incluya al menos `2.13.9-r5` si se incorpora procesamiento XML. [Funciones XML de PostgreSQL](https://www.postgresql.org/docs/16/functions-xml.html) |
| PostgreSQL, OpenSSL CVE-2026-124709. Dos altas adicionales frente a US-003, en `libcrypto3` y `libssl3` 3.5.9-r0. | Ambas filas corresponden al mismo CVE. Requiere un servidor OpenSSL QUIC y una conexión QUIC establecida. El Compose publica PostgreSQL por TCP en loopback y el candidato carece de un listener QUIC. | Corrección Alpine `3.5.9-r2` según Trivy. Conservar el transporte TCP actual. Si se incorpora QUIC, revisar el digest y el alcance de red antes de aprobarlo. [Aviso de Red Hat](https://access.redhat.com/security/cve/cve-2026-124709) |
| Keycloak, OpenJDK CVE-2026-91403. Una alta. | El inventario de US-002 del mismo digest verificó el paquete corregido de CA usado por Red Hat OpenJDK. Las pruebas usan además CA efímera para el JDK del BFF y pin SPKI para Chromium. | `ca-certificates-2026.2.92_v9.0.319-90.3.el9_8` según el erratum. Preservar la comprobación de confianza al cambiar de digest. [Inventario de US-002](../US-002.md) · [Erratum de Red Hat](https://access.redhat.com/errata/RHSA-2026:88459) |
| Keycloak, SQLite CVE-2026-119373, CVE-2026-119379 y CVE-2026-119586. Tres altas. | El perfil usa H2 efímero y no procesa FTS5, changesets ni recuperación SQLite. | RPM `3.34.1-12.el9_9` según Trivy. Mantener H2 en el fixture y revisar el digest si cambia el motor o el alcance. |
| Keycloak, Guava CVE-2026-102554. Una alta. | El fixture expone OIDC por HTTPS con usuarios sintéticos. No habilita clustering ni recibe objetos Java serializados. | Guava `33.7.2`. Adoptar un digest del proveedor que incluya el parche si se amplía el uso del fixture. [Aviso de Guava](https://github.com/advisories/GHSA-xxph-c9ww-hj94) |

La conclusión se limita a los dos digests fijados y al uso local/CI descrito. No se aplicó una excepción de seguridad. Los cambios de imagen, exposición de red, entradas o uso en staging/producción requieren reevaluar la aplicabilidad y ejecutar los controles afectados.

## Trazabilidad de aceptación

| Criterios | Evidencia ejecutada |
| --- | --- |
| CA-01, CA-02, CA-03, CA-18 | JVM y navegador verificaron permisos por operación, 403 de auditoría, consulta de acceso efectivo y 404 fuera de sucursal. Las regresiones conservaron la selección explícita y el aislamiento entre empresas. |
| CA-11, CA-15, CA-19 | PostgreSQL verificó dos administradores sobre una revisión con un solo cambio, recuperación de elegibilidad del actor y del objetivo, reenvíos obsoletos y preservación de privilegios. El navegador verificó un 412 real y el retiro de acceso en una sesión ya iniciada. |
| CA-12 | Fallo inducido de auditoría con rollback, evento único por cambio, motivos y lectura exclusiva de ADMIN. |
| CA-13 | Maven y los dos verificadores ejecutaron regresiones de US-001 a US-003. |

## Reproducción local

1. En `backend`, resolver el digest con `docker compose --env-file ../infra/.env.example -f ../infra/docker-compose.yml config --images postgres` y ejecutar `mvnw.cmd -B verify -Dpostgres.test.image=<digest>`.
2. En `frontend`, ejecutar `npm ci`, `npm run build`, `npm test` y preparar Chromium con `npm exec -- playwright install chromium`.
3. Desde la raíz, definir los puertos de prueba PostgreSQL 25432, backend 28080, frontend 25173 y Keycloak 28443 con las variables del [README](../../../README.md). Ejecutar en secuencia `node infra/verify-bootstrap.mjs` y `node infra/verify-auth.mjs`. Cada ejecución retira sus contenedores y red y conserva el volumen de prueba.
