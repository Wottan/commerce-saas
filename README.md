# Commerce SaaS

Repositorio independiente de Software Factory. US-001 provee el arranque técnico y una pantalla que verifica la disponibilidad del backend y de PostgreSQL.

## Prerrequisitos

- Git, Java 21 y Node.js 24.21.0 con npm 11.19.0.
- Docker Engine con contenedores Linux y Docker Compose con soporte para `up --wait` y `--wait-timeout`.
- Acceso a Maven Central, npm, Docker Hub y la distribución de Chromium de Playwright.
- Puertos locales libres en loopback: PostgreSQL 15432, backend 8080 y frontend 5173.

Maven Wrapper descarga la versión de Maven fijada en el repositorio. El frontend usa `npm ci` con el lockfile.

## Arranque local

Ejecutar desde la raíz. Crear `infra/.env` a partir de `infra/.env.example` y reemplazar el valor de ejemplo por una contraseña local. Usar una cadena hexadecimal aleatoria facilita compartir la configuración entre Compose y el backend. El archivo está excluido de Git.

```text
docker compose --env-file infra/.env -f infra/docker-compose.yml up -d --wait postgres
```

Antes de la primera ejecución o de actualizar una base de US-002, configurá tres contraseñas distintas en las variables de entorno `COMMERCE_APP_PASSWORD`, `COMMERCE_MIGRATOR_PASSWORD` y `COMMERCE_OPERATOR_PASSWORD`. Usá un gestor de secretos local o valores efímeros y mantenelos fuera del historial. Ejecutá el aprovisionamiento con el administrador del PostgreSQL local. En desarrollo, este paso transfiere los objetos existentes de US-002 al migrador antes de ejecutar V4/V5.

En una terminal PowerShell, desde la raíz.

```powershell
Get-Content -Raw infra/provision-db-roles.sql | docker compose --env-file infra/.env -f infra/docker-compose.yml exec -T -e COMMERCE_APP_PASSWORD -e COMMERCE_MIGRATOR_PASSWORD -e COMMERCE_OPERATOR_PASSWORD postgres psql -X -v ON_ERROR_STOP=1 -U appuser -d appdb -f -
if ($LASTEXITCODE -ne 0) { throw 'Falló el aprovisionamiento de PostgreSQL' }
$env:SPRING_DATASOURCE_PASSWORD = $env:COMMERCE_APP_PASSWORD
$env:SPRING_FLYWAY_PASSWORD = $env:COMMERCE_MIGRATOR_PASSWORD
Set-Location backend
.\mvnw.cmd -B -DskipTests package
java -jar target/commerce-saas.jar
```

En Bash, desde la raíz.

```bash
docker compose --env-file infra/.env -f infra/docker-compose.yml exec -T -e COMMERCE_APP_PASSWORD -e COMMERCE_MIGRATOR_PASSWORD -e COMMERCE_OPERATOR_PASSWORD postgres psql -X -v ON_ERROR_STOP=1 -U appuser -d appdb -f - < infra/provision-db-roles.sql
# Continuar solo si psql terminó correctamente.
export SPRING_DATASOURCE_PASSWORD="$COMMERCE_APP_PASSWORD"
export SPRING_FLYWAY_PASSWORD="$COMMERCE_MIGRATOR_PASSWORD"
cd backend
bash ./mvnw -B -DskipTests package
java -jar target/commerce-saas.jar
```

En otra terminal, entrar a `frontend`, ejecutar `npm ci` y configurar `API_PROXY_TARGET=http://127.0.0.1:8080`. En PowerShell usar `$env:API_PROXY_TARGET = 'http://127.0.0.1:8080'` y `npm.cmd` para los comandos npm si la política local restringe scripts. En Bash usar `export API_PROXY_TARGET=http://127.0.0.1:8080`. Ejecutar `npm run dev` y abrir `http://127.0.0.1:5173`.

```text
curl http://127.0.0.1:8080/api/health/live
curl http://127.0.0.1:8080/api/health
```

En Windows usar `curl.exe`. Liveness responde por el proceso HTTP. Readiness responde `200 UP` cuando PostgreSQL está disponible y `503 DOWN` ante una caída posterior al arranque. Flyway requiere una conexión válida durante el arranque.

Para detener el entorno, cerrar backend y frontend con Ctrl+C y ejecutar desde la raíz.

```text
docker compose --env-file infra/.env -f infra/docker-compose.yml down
```

## Verificación automatizada

1. En `backend`, ejecutar `bash ./mvnw -B verify` o `.\mvnw.cmd -B verify` en PowerShell. Incluye JUnit y Testcontainers. Docker debe estar disponible. Para usar el mismo digest de PostgreSQL que CI, obtener la referencia con `docker compose --env-file ../infra/.env.example -f ../infra/docker-compose.yml config --images` y pasarla a Maven mediante `-Dpostgres.test.image=<referencia>`.
2. En `frontend`, ejecutar `npm ci`, `npm run build`, `npm test` y `npm exec -- playwright install chromium`. En Linux, instalar también los requisitos del navegador con `npm exec -- playwright install --with-deps chromium`.
3. Con los puertos de prueba libres, desde la raíz ejecutar `node infra/verify-bootstrap.mjs`. El script usa un proyecto Compose de prueba con nombre único, verifica V1 en dos arranques del backend y ejecuta Playwright contra los procesos reales, incluida la caída y recuperación del PostgreSQL de prueba. Al finalizar detiene sus procesos y baja su proyecto Compose. Los volúmenes de prueba se conservan conforme a la política local. Los runners hospedados usan entornos efímeros.

Los dos verificadores aceptan variables de entorno opcionales y conservan sus puertos habituales por defecto.

| Variable | Puerto por defecto |
| --- | --- |
| `COMMERCE_TEST_POSTGRES_PORT` | 15432 |
| `COMMERCE_TEST_BACKEND_PORT` | 8080 |
| `COMMERCE_TEST_FRONTEND_PORT` | 5173 |
| `COMMERCE_TEST_KEYCLOAK_PORT` | 18443, usado por `verify-auth.mjs` |

Definí los puertos alternativos en el entorno del verificador. Deben ser distintos y estar libres en loopback para los servicios del escenario. Los scripts mantienen PostgreSQL y el backend en `127.0.0.1`, y el flujo OIDC usa `https://localhost` para el emisor y `https://127.0.0.1` para la aplicación. Ejecutá los verificadores en secuencia por checkout porque comparten la ubicación de los reportes Playwright.

El [workflow de CI](.github/workflows/bootstrap.yml) reproduce estos controles y publica reportes. El [contrato HTTP](docs/architecture/openapi-us-001.yaml) y la [historia US-001](docs/tasks/US-001.md) describen el alcance y los criterios de aceptación.

Si una interrupción abrupta deja un contenedor de prueba activo, usar exclusivamente el nombre `sf-commerce-saas-test-…` impreso por el script en `docker compose --env-file infra/.env.example -f infra/docker-compose.yml -p <proyecto-impreso> down`. Este comando conserva el volumen.

## Autenticación e identidad

El modo de US-001 queda disponible para verificar el arranque y los endpoints públicos de salud. Para probar autenticación usá el perfil `auth` del Compose existente mediante el verificador de US-002. Requiere OpenSSL y `keytool` del JDK. En Windows el script busca OpenSSL en Git for Windows. Si está instalado en otro lugar, indicá su ruta en `OPENSSL_BIN`. Usa los cuatro puertos de prueba configurados.

1. Empaquetá el backend mediante Maven Wrapper y ejecutá `npm ci` en `frontend`.
2. Desde la raíz ejecutá `node infra/verify-auth.mjs --local`. El script crea un proyecto aislado, cuentas sintéticas de Keycloak, un certificado y secretos efímeros. Con los puertos por defecto, usa `https://127.0.0.1:5173` para la aplicación y `https://localhost:18443` para el proveedor.
3. Confiá el certificado indicado solo en un perfil de navegador de pruebas y abrí la aplicación. El script indica la ubicación del fixture temporal con la credencial sintética. Arrancar otro entorno requiere cerrar el anterior con Ctrl+C. El verificador limpia sus procesos, contenedores y archivos efímeros, y conserva el volumen de PostgreSQL.
4. Para la prueba automatizada, instalá Chromium con `npm exec -- playwright install chromium` en `frontend` y ejecutá `node infra/verify-auth.mjs` desde la raíz. Playwright usa el certificado efímero de esa ejecución. El workflow ejecuta tanto el verificador bootstrap como el de autenticación y conserva sus reportes.

El backend recibe `APP_EXTERNAL_ORIGIN`, `OIDC_ISSUER_URI`, `OIDC_CLIENT_ID` y `OIDC_CLIENT_SECRET` por entorno. Registrar exactamente el callback `{APP_EXTERNAL_ORIGIN}/login/oauth2/code/commerce` en el emisor. El navegador accede al BFF bajo el mismo origen mediante HTTPS. Mantené los secretos fuera de Git y usá el proxy autorizado como único acceso externo al BFF. Integrar un proveedor productivo requiere aprobación independiente.

Una identidad admitida necesita un alta administrada previa. Como operador autorizado, verificá el issuer y el subject exactos en el IdP, suministralos como variables `issuer` y `subject` de `psql` y ejecutá con `ON_ERROR_STOP=1`:

```sql
SELECT commerce.provision_global_user(:'issuer', :'subject');
```

Para suspender, suministrá el UUID global como variable `user_id` de `psql` y ejecutá `SELECT commerce.suspend_global_user(:'user_id'::uuid);`. Repetir el alta conserva el UUID y el estado previo, incluida una suspensión. La auditoría registra el rol de base de datos del operador. Separá en producción las funciones de operación, migración y acceso de la aplicación.

Ver [US-002](docs/tasks/US-002.md) y su [contrato HTTP](docs/architecture/openapi-us-002.yaml).

## Multiempresa y sucursales

Una vez aplicado Flyway, conectate como `commerce_operator` y pasá el nombre de empresa y el UUID global verificado como variables `tenant_name` y `admin_id` de `psql`.

```sql
SELECT commerce.provision_tenant(:'tenant_name', :'admin_id'::uuid);
```

La operación confirma la empresa, su primer administrador y la auditoría en la misma transacción. Iniciá sesión con ese usuario para seleccionar la empresa y gestionar sucursales y membresías. La aplicación usa `commerce_app` y Flyway usa `commerce_migrator`. El operador conserva una credencial distinta. Ver [US-003](docs/tasks/US-003.md) y el [contrato HTTP](docs/architecture/openapi-us-003.yaml).

## Roles operativos por sucursal

Antes de actualizar una instalación que ya tiene V5, volvé a ejecutar `infra/provision-db-roles.sql` con el administrador autorizado de PostgreSQL y las credenciales del entorno. El procedimiento prepara los roles internos que exige V6. Flyway la aplica durante el siguiente arranque.

En **Empresas**, seleccioná una empresa y abrí **Roles operativos** en la sucursal. El administrador puede consultar, otorgar, cambiar y retirar roles, y consultar la auditoría. Si dos administradores cambian el mismo estado, la interfaz pide consultar de nuevo antes de confirmar otra escritura. Ver el [contrato HTTP](docs/architecture/openapi-us-004-1.yaml).

## Cajas por sucursal

Antes de actualizar una instalación con V6, volvé a ejecutar `infra/provision-db-roles.sql` con el administrador de PostgreSQL y las credenciales del entorno. Flyway aplica V7 en el siguiente arranque y conserva los datos existentes.

En **Empresas**, seleccioná una empresa y abrí **Cajas** en la sucursal. Los permisos vigentes determinan qué cajas, acciones e historial están disponibles. Ver el [contrato HTTP](docs/architecture/openapi-us-004-2.yaml).
## Instalaciones POS web por sucursal

Antes de arrancar V8, ejecutá nuevamente el aprovisionamiento de roles con el administrador autorizado de PostgreSQL. Flyway aplica V8 en el arranque. Desde la misma instancia HTTPS, abrí **Instalaciones POS** en la sucursal para administrar o comprobar los puestos que permitan tus permisos.

Configurá COMMERCE_POS_HMAC_KEY con 32 bytes aleatorios codificados en base64url sin relleno. Mantené el valor en el gestor de secretos del entorno y usá la misma clave en los procesos BFF de una instalación del servicio. Su rotación invalida retos, intenciones, etiquetas de edición y cursores previos. El servicio devuelve 503 en las rutas POS sin esta configuración. Habilitá POS después de actualizar todos los BFF y drenar solicitudes de la estrategia de sesión anterior.

El verificador autenticado genera una clave efímera para su fixture aislado. Para probar reversión, suministrá COMMERCE_ROLLBACK_BASELINE_JAR con la ruta al JAR de US-004.2 verificado, ejecutá el verificador y cotejá los digests de filas. Una reversión de aplicación conserva V8 y su protección de baja de caja.
