# Evidencia local de US-003

Base `e874d6faef223b86a676bf49cf31b5d30cc11a9b`, rama `main`, Windows con Java 21, Node.js 24 y Docker Linux. Candidato sin commit. Huella SHA-256 del candidato probado `67b1773127ba399d4de159aa502009d826d9859314571d35d71e9320dce2d803`. Se calculó sobre la base y 36 filas ordenadas por ruta con el formato `blob Git<TAB>ruta`, en UTF-8 con separador LF. La huella excluye el mapa local y los dos documentos que registran la evidencia.

## Aceptación

| ID | Estado local | Evidencia |
| --- | --- | --- |
| CA-01 | PASS | `TenantIsolationIT` verifica alta y auditoría con el operador, exclusión del runtime, rechazo de usuario inexistente o suspendido y rollback de empresa, membresía y auditoría cuando falla la última escritura. |
| CA-02 | PASS | Playwright comprueba el conjunto exacto A/B, selección por pestaña independiente y mismo 404 para C y un tenant inexistente. Vitest cubre retiro del contexto revocado. |
| CA-03 | PASS | Playwright verifica escritura de sucursal en A y lectura en A/B, con rechazo de escritura y administración de membresías en B. PostgreSQL también deniega la transición de membresías invocada como MEMBER. |
| CA-04 | PASS | Playwright comprueba lectura y edición cruzadas con 404, exclusión en listado y sucursal ajena intacta. PostgreSQL deniega escrituras de otro tenant con WITH CHECK y una FK compuesta rechaza la referencia cruzada del evento de sucursal. |
| CA-05 | PASS | Dos sesiones de navegador activas prueban asignación, cambio de rol, revocación idempotente y conservación de otra membresía. Testcontainers verifica que una revocación confirmada bloquea una escritura que ya esperaba el mutex y que un usuario ausente y uno suspendido reciben el mismo código de inelegibilidad. |
| CA-06 | PASS | Playwright confirma `409 LAST_ADMIN` para revocación del único administrador. Testcontainers sincroniza degradaciones concurrentes y suspensión global contra degradación y verifica el administrador elegible restante. |
| CA-07 | PASS | MockMvc valida sesión ausente/vencida antes de CSRF, origen, token, cuerpo, tipo de contenido, UUID y respuestas uniformes. Playwright confirma rechazo de CSRF antes de resolver el tenant. PostgreSQL real confirma fail-closed, privilegios, mismo PID de conexión tras commit/rollback y ausencia de fuga de GUC. La regresión cubre 503, liveness y recuperación. |

## Pruebas reproducibles

| Control | Resultado | Ejecución |
| --- | --- | --- |
| Maven Wrapper | PASS, 23 Surefire y 9 Failsafe | `mvnw -B verify -Dpostgres.test.image=<digest del Compose>` desde `backend`. PostgreSQL 16.16. XML en `backend/target/{surefire-reports,failsafe-reports}`. |
| TypeScript, Vite y Vitest | PASS, build y 11 Vitest | `npm run build` y `npm test` desde `frontend`. XML `frontend/test-results/vitest.xml`. |
| Playwright | PASS, 1 bootstrap, 2 autenticación y 2 tenancy | `node infra/verify-bootstrap.mjs` y `node infra/verify-auth.mjs` desde la raíz. Salida 0 en ambos. XML `frontend/test-results/{playwright,e2e-auth}.xml`. |
| Total | 48 aprobadas, 0 fallidas y 0 omitidas | 33 casos previos más 15 nuevos. |
| Contrato HTTP | PASS | Swagger Parser 2.1.27. Siete rutas, cero diagnósticos. |
| CI remoto sobre el candidato | NOT RUN | El workflow actual cubre las suites y los reportes. GitHub Actions requiere publicar un commit y abrir el PR tras aprobación humana. |

Flyway conserva el historial en `public`. Las pruebas cubren instalación limpia, migración de una base V3 que conserva su identidad, sesión y atributos previos, y segundo arranque sin reaplicaciones. El primer intento de Maven falló en dos consultas de auditoría del fixture de US-002. Se corrigió el usuario de inspección del fixture sin ampliar el rol operativo. En el primer Playwright el snapshot mostraba la sucursal creada, pero el selector no coincidía con el texto de una fila que incluía un control de edición. Pasó al usar la fila como selector.

## Revisiones independientes

- **QA.** Trazó los siete criterios y señaló vacíos de evidencia. Se agregaron el fallo inducido de alta, la lista exacta A/B, el 404 uniforme, la relectura de sucursal después del rechazo, los cambios con una sesión activa, `LAST_ADMIN`, el HTTP 503 y la equivalencia entre destinos suspendido e inexistente en PostgreSQL.
- **Security.** Revisión estática sin hallazgo HIGH o CRITICAL verificable en SQL/API. El hallazgo MEDIUM de privilegios preexistentes y credenciales compartidas se mitigó al rechazar contraseñas vacías o repetidas, membresías inesperadas y propiedad preexistente en runtime u operador. El hallazgo LOW de auditoría se mitigó con un trigger transaccional para altas y ediciones de sucursal, sin datos de las solicitudes.
- **Reviewer.** El hallazgo P2 de contenido inválido se corrigió y quedó cubierto por MockMvc. El hallazgo P3 de pérdida de borrador al reenfocar la pestaña se corrigió conservando el formulario oculto durante la revalidación y retirándolo si se deniega el contexto.

## Controles de seguridad

| Control | Resultado |
| --- | --- |
| Gitleaks 8.24.2 | PASS. Cero hallazgos en el candidato completo con archivos nuevos y en ocho commits de historial. |
| Actionlint 1.7.7 y revisión del workflow | PASS. Se conservan permisos `contents: read`, checkout sin persistencia de credenciales y acciones fijadas por SHA. |
| Logs y reportes | PASS en muestra local. Cero JWT, tokens Bearer o códigos de callback en 15 archivos XML y logs. |
| Java, OSV Scanner 2.0.2 | Ejecutado sin transferir el inventario. 102 componentes CycloneDX, cuatro avisos en dos paquetes. Evaluación debajo. |
| npm | `npm audit` NOT RUN. El control equivalente de Factory se ejecutó con OSV Scanner y caché offline, sin enviar el lockfile. Salida 0 y cero avisos en 117 paquetes. |
| Imágenes, Trivy 0.70.0 | PostgreSQL y Keycloak escaneados por digest en linux/amd64, con paquetes de sistema y dependencias de lenguaje. Base de vulnerabilidades actualizada el 28 de noviembre de 2026 a las 19:00 UTC. |

- **Spring MVC 6.2.19.** OSV asigna vector crítico a GHSA-j9f9-w8pj-32f8 y GHSA-pc63-qcmh-9cmg. La evaluación del fabricante es baja para fragmentos de vista por SSE y media para XSLT. Las rutas presentes son REST y no usan ninguna de esas funciones. Corrección OSS en 7.0.9. Reevaluar al sumar renderizado de vistas o SSE. [Spring CVE-2026-47890](https://spring.io/security/cve-2026-47890/) · [Spring CVE-2026-47884](https://spring.io/security/cve-2026-47884/)
- **Commons Compress 1.24.0.** OSV informó GHSA-4265-ccf5-phj5 y GHSA-4g9r-vxhx-9pgx. Son fallos de disponibilidad ante archivos Pack200 o DUMP corruptos, corregidos en 1.26.0. El árbol Maven ubica la dependencia solo en Testcontainers con alcance `test`. El JAR ejecutable no la contiene y las pruebas usan imágenes fijadas, sin procesar esos archivos como entrada. [Pack200](https://github.com/advisories/GHSA-4265-ccf5-phj5) · [DUMP](https://github.com/advisories/GHSA-4g9r-vxhx-9pgx)
- **PostgreSQL 16 Alpine**, digest `sha256:f2f98726820d0342055351c6e9d36e705f5bfffb3dd53ff556325114b08afb6d`. 84 avisos en el escaneo completo. Siete HIGH de libxml2 tienen correcciones entre `2.13.9-r3` y `2.13.9-r5`. Las rutas y migraciones verificadas usan JSON y SQL parametrizado y no invocan procesamiento XML ni la utilidad xmlcatalog. Los 25 HIGH y un CRITICAL restantes se concentran en la biblioteca estándar Go de `/usr/local/bin/gosu`. El Compose lo usa en el arranque para cambiar de cuenta, sin tráfico TLS, HTTP ni entradas de aplicación procesadas por ese binario. Mantener PostgreSQL en loopback para las pruebas y reevaluar el digest si cambia el uso. [PostgreSQL XML](https://www.postgresql.org/docs/16/functions-xml.html) · [gosu](https://github.com/tianon/gosu)
- **Keycloak 26.8.2**, digest `sha256:7e66a96e4739239070aeaf72e4c5decf0f7f682cfc725b9f7ea2b336eaba38b3`. 71 avisos, incluidos cinco HIGH. Los tres de SQLite requieren FTS5, changesets o recuperación SQLite. El fixture usa H2 y no expone esas operaciones. El aviso del trust store de OpenJDK se contrastó en US-002 con el paquete de certificados corregido del mismo digest. Guava 33.6.0-jre tiene un aviso de disponibilidad asociado a deserialización Java, corregido upstream en 33.7.2. El perfil local/CI usa un realm sintético y flujos OIDC/HTTP, sin clustering ni endpoints que acepten objetos Java serializados. Seguir la adopción del parche en la imagen del proveedor antes de reutilizarla fuera de loopback. [US-002](../US-002.md) · [Red Hat](https://access.redhat.com/errata/RHSA-2026:88459) · [Aviso de Guava](https://github.com/advisories/GHSA-xxph-c9ww-hj94)

Los informes conservan todos los hallazgos detectados. No se identificó un HIGH o CRITICAL aplicable al perfil validado. Los cambios de exposición de la base o el proveedor, y cualquier uso de XML o deserialización, invalidan esa evaluación. El aviso previo de clustering de Tomcat sigue bajo seguimiento según US-002.

## Límites operativos

- El aprovisionamiento de roles es un prerrequisito de V4/V5. Validar las identidades y privilegios de cada entorno antes de habilitar rutas. Ante rollback operativo, deshabilitar las rutas y verificar compatibilidad del binario anterior sobre una copia de V5. Conservar el esquema, los datos y el historial Flyway.
- RLS limita el alcance de consultas cuando la aplicación fija el contexto autorizado. Un proceso que controla la credencial runtime sigue siendo parte de la frontera de confianza.
- Quedan pendientes para producción la recuperación auditada ante suspensión global del último administrador, la retención y acceso a auditoría y la verificación de permisos con las credenciales del entorno.

**Decisión local.** GO para solicitar autorización de commit y apertura del PR. El cierre de nivel 3 depende del CI de GitHub Actions sobre el commit que se publique y de la revisión humana.
