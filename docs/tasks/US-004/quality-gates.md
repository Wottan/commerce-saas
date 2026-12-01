# US-004.1 — Quality gates del candidato

Nivel 3 de Factory. El candidato original, huella `6afa280adb1d4984cb796baed2f9d8835bd108cd`, se publicó como `9c4621b5d07bf2be9849fd9584d42892cb3f4715` sobre `18c7f945ebb53c65ecb684bae45ba80fa890639d`. Su JAR local tenía SHA-256 `f320fb4f72e37b3b17257977e76a66e04cff9dd59ae9aab9cd3bd40c31440db9`. Esta revisión usa el SHA publicado como base de las correcciones locales.

La huella local de auditoría es `a430e38169efefb15fa13ecf2e23be7a13198a88`. Se obtiene con `git hash-object --stdin` sobre el manifiesto siguiente, en este orden. Los tres documentos de evidencia registran el resultado y quedan fuera del manifiesto para evitar autorreferencia. `.harness-map.md` es preexistente y ajeno al candidato.

```text
base 9c4621b5d07bf2be9849fd9584d42892cb3f4715
AGENTS.md 225ad38c9390b0e4cd5d5f5fcfde77e3694077ec
backend/src/test/java/com/commercesaas/tenancy/TenantIsolationIT.java 9c19adb1ae53c884868e6ad83276bf9eb05f2b0e
```

| Control | Resultado y evidencia |
| --- | --- |
| Maven Wrapper y Java 21 | **PASS**, 29 Surefire y 20 Failsafe, 0 fallos, errores u omisiones. `backend/target/us004-1-audit-verify.log`. Tras reforzar dos casos, la nueva ejecución focalizada pasó los 16 casos de `TenantIsolationIT` sobre el blob final, sin fallos, errores ni omisiones. `backend/target/us004-1-audit-focused.log`. |
| Flyway y PostgreSQL 16.16 | **PASS**. Testcontainers usó `postgres:16-alpine@sha256:f2f98726820d0342055351c6e9d36e705f5bfffb3dd53ff556325114b08afb6d`. Arranque limpio, actualización V5 a V6 con datos, RLS, privilegios y concurrencia con conexiones reales. |
| Frontend | **PASS reutilizado** del candidato publicado. TypeScript/Vite y 11 casos de Vitest. Los insumos permanecen intactos. |
| Playwright bootstrap | **PASS reutilizado**, 1 prueba. Caída y recuperación de PostgreSQL y V1 idéntica en ambos arranques. `backend/target/us004-1-bootstrap.log`. |
| Playwright autenticación y multiempresa | **PASS reutilizado**, 5 pruebas con Keycloak, regresiones US-002/003 y flujo de US-004.1. Las aplicaciones, migraciones, escenarios de navegador y fixture permanecen intactos. `backend/target/us004-1-auth.log`. |
| OpenAPI 0.2.0 | **PASS**, Swagger Parser 2.1.27 con cuatro rutas, cinco operaciones y cero diagnósticos. Se reutilizó la evidencia del mismo blob y se verificaron la precondición y las respuestas del contrato. |
| QA, code review y seguridad | **PASS**. La revisión independiente verificó el blob Java final. La primera revisión detectó un bloque de aserciones agregado en el método incorrecto. Se reubicó y el gate focalizado pasó. Se reutiliza la revisión de seguridad del código de aplicación intacto. |
| Gitleaks 8.24.2 | **PASS**, 0 hallazgos en el delta de auditoría con redacción. Se conserva el escaneo original de 0 hallazgos en cinco commits de historial como evidencia histórica. |
| Logs y reportes | **PASS** en la muestra de seis logs y XML, con cero coincidencias de JWT, valores Bearer y códigos de callback. |
| Java, OSV Scanner 2.0.2 | **PASS tras análisis de aplicabilidad**. Escaneo offline de 102 componentes CycloneDX. Reprodujo los cuatro avisos de US-003. |
| npm, OSV Scanner 2.0.2 | **PASS**, offline, 117 entradas del lockfile y cero avisos. No se ejecutó `npm audit` por separado. |
| Imágenes de prueba, Trivy 0.70.0 | **PASS tras análisis de aplicabilidad**, limitado al fixture aislado. El escaneo de ambos digests `linux/amd64` terminó con código 0. Se recuperaron los JSON completos y se evaluaron sus hallazgos altos y críticos. |
| GitHub Actions | **PASS** para `9c4621b5d07bf2be9849fd9584d42892cb3f4715`. **NOT RUN** para las correcciones locales, que siguen sin publicación. [Run #6](https://github.com/Wottan/commerce-saas/actions/runs/46770351895) |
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

### Procedencia y alcance de los controles locales

| Control | Insumos y reproducción | Límite |
| --- | --- | --- |
| OSV Maven 2.0.2 | SBOM CycloneDX 2.9.1 con alcance de pruebas incluido. Ejecutar `osv-scanner scan source --offline -S target/commerce-saas.cdx.json` con la caché Maven descargada el 1 de diciembre de 2026 a las 18:52 UTC. Informe original `backend/target/us004-1-osv-java.json`, SHA-256 `d88ab6ab20258ed5ee3a58e2f905f0de03affb9c4f67e3d8f3be2044373af20a`. | Cubre las versiones resueltas y la base local en esa fecha. Una actualización del POM o del grafo requiere nueva comparación. |
| OSV npm 2.0.2 | `osv-scanner scan source --offline -L frontend/package-lock.json`, caché npm descargada el 1 de diciembre de 2026 a las 18:50 UTC. Informe original `backend/target/us004-1-osv-npm.json`, SHA-256 `54345d5194d238b6017d0f3181f392109ce35023cc6b4bdfa8c134943dcb578e`. | Cubre el lockfile y la base local en esa fecha. |
| Trivy 0.70.0 | `trivy image --image-src docker --platform linux/amd64 --scanners vuln --offline-scan --format json` seguido de cada referencia fijada por digest. Los dos hashes de los informes y las fechas de las bases están en la sección anterior. | Cubre los paquetes de las imágenes del fixture. La evaluación de exposición depende del uso y la red efectivas, y no habilita uso en producción. |
| Gitleaks 8.24.2 | Escanear una copia temporal de los archivos del delta, incluidos los nuevos, con `gitleaks dir --redact=100`. El historial original se verificó con `gitleaks git --redact=100 --log-opts=HEAD .`. | Los hallazgos cubren lo escaneado. Los informes de trabajo con datos sintéticos se revisaron aparte. |

Estas correcciones modifican pruebas sobre V6, la instrucción de workflow del producto y documentación. No cambian V6, código de aplicación, OpenAPI, POM, lockfile, digests, perfiles ni workflow de GitHub Actions. Se conserva la trazabilidad de los escaneos originales y sus límites. Los scanners permanecen como controles locales.

## Trazabilidad de aceptación

| Criterios | Evidencia ejecutada |
| --- | --- |
| CA-01, CA-02, CA-03, CA-18 | JVM y navegador verificaron permisos por operación, 403 de auditoría, consulta de acceso efectivo y 404 fuera de sucursal. Las regresiones conservaron la selección explícita y el aislamiento entre empresas. |
| CA-11, CA-15, CA-19 | PostgreSQL verificó dos administradores sobre una revisión con un solo cambio, recuperación de elegibilidad del actor y del objetivo, reenvíos obsoletos y preservación de privilegios. El navegador verificó un 412 real y el retiro de acceso en una sesión ya iniciada. |
| CA-12 | Fallo inducido de auditoría con rollback, evento único por cambio, motivos y lectura exclusiva de ADMIN. |
| CA-13 | Maven y los dos verificadores ejecutaron regresiones de US-001 a US-003. |

### Cierre focalizado de auditoría

| Hallazgo | Contraste y evidencia |
| --- | --- |
| H-01 · Alta | El SHA publicado ya cubría aislamiento vía API y restricción de épocas. La cobertura nueva usa roles reales para comprobar DML directo, `SET ROLE`, funciones internas y auditoría denegados, y distingue `42501` de las FK cruzadas `23503`. Verifica RLS de lector y escritor, actor de auditoría y mismo PID sin contexto tras commit y rollback. |
| H-02 · Alta | La prueba existente de dos administradores conserva un evento y un rechazo por etiqueta obsoleta. CA-11 añade pérdida de ADMIN durante espera observada y ambos órdenes de commit de suspensión y otorgamiento. CA-15 añade revocación/reactivación y promoción/degradación con retiro persistente y preservación de otra empresa. CA-19 comprueba invalidación de etiquetas con asignación y en ausencia de fila, etiqueta de otro actor, alta tras rechazo de retiro en ausencia, operaciones equivalentes y retiro concurrente obsoleto. Se conserva la prueba de autorización por sucursal y se comprueba que un retiro local no afecta otra sucursal. Las mutaciones de cajas y terminales se validan en sus incrementos. |
| H-03 · Media | Se reprodujo la contradicción en AGENTS.md. Las instrucciones de esta copia del producto ahora indican `enhance-product` para nuevas funcionalidades y mantenimiento. |
| H-04 · Media | El fixture existente conservaba identidad y sesión, pero V5 tenía vacías las relaciones de multiempresa. Ahora siembra dos empresas, dos sucursales, cuatro membresías y seis eventos V5, compara sus filas completas tras V6 y verifica épocas iniciales y tablas operativas vacías. |
| H-05 · Media | Se conservó evidencia recuperable de Gitleaks, OSV y Trivy, con versiones, insumos, comandos, huellas disponibles y límites. |
| H-06 · Media | Se conserva el análisis de aplicabilidad para loopback y datos sintéticos. El workflow y las imágenes fijadas permanecen intactos. No se acepta riesgo de producción. |
| H-07 · Baja | GitHub confirmó PR #5 abierto, en borrador y sin merge, y CI verde sobre el SHA publicado. El estado remoto no se atribuye al delta local. |
| H-08 · Baja | La recuperación documentada es hacia delante. El rollback al binario de US-003 sobre V6 sigue `NOT RUN`. |

## Reproducción local

1. En `backend`, resolver el digest con `docker compose --env-file ../infra/.env.example -f ../infra/docker-compose.yml config --images postgres` y ejecutar `mvnw.cmd -B verify -Dpostgres.test.image=<digest>`. Para comprobar solo el fixture final, ejecutar `mvnw.cmd -B -Dit.test=TenantIsolationIT -Dpostgres.test.image=<digest> test-compile failsafe:integration-test failsafe:verify`.
2. En `frontend`, ejecutar `npm ci`, `npm run build`, `npm test` y preparar Chromium con `npm exec -- playwright install chromium`.
3. Desde la raíz, definir los puertos de prueba PostgreSQL 25432, backend 28080, frontend 25173 y Keycloak 28443 con las variables del [README](../../../README.md). Ejecutar en secuencia `node infra/verify-bootstrap.mjs` y `node infra/verify-auth.mjs`. Cada ejecución retira sus contenedores y red y conserva el volumen de prueba.
