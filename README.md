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

En una terminal PowerShell, desde la raíz, cargar la contraseña y preparar el backend.

```powershell
$env:SPRING_DATASOURCE_PASSWORD = (Get-Content infra/.env -Raw).Trim() -replace '^POSTGRES_PASSWORD=', ''
$env:SPRING_DATASOURCE_URL = 'jdbc:postgresql://127.0.0.1:15432/appdb'
$env:SPRING_DATASOURCE_USERNAME = 'appuser'
Set-Location backend
.\mvnw.cmd -B -DskipTests package
java -jar target/commerce-saas.jar
```

En Bash, desde la raíz.

```bash
SPRING_DATASOURCE_PASSWORD=$(sed -n 's/^POSTGRES_PASSWORD=//p' infra/.env)
export SPRING_DATASOURCE_PASSWORD
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:15432/appdb
export SPRING_DATASOURCE_USERNAME=appuser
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
3. Con los servicios de desarrollo detenidos, desde la raíz ejecutar `node infra/verify-bootstrap.mjs`. El script usa un proyecto Compose de prueba con nombre único, verifica V1 en dos arranques del backend y ejecuta Playwright contra los procesos reales, incluida la caída y recuperación del PostgreSQL de prueba. Al finalizar detiene sus procesos y baja su proyecto Compose. Los volúmenes de prueba se conservan conforme a la política local. Los runners hospedados usan entornos efímeros.

El [workflow de CI](.github/workflows/bootstrap.yml) reproduce estos controles y publica reportes. El [contrato HTTP](docs/architecture/openapi-us-001.yaml) y la [historia US-001](docs/tasks/US-001.md) describen el alcance y los criterios de aceptación.

Si una interrupción abrupta deja un contenedor de prueba activo, usar exclusivamente el nombre `sf-commerce-saas-test-…` impreso por el script en `docker compose --env-file infra/.env.example -f infra/docker-compose.yml -p <proyecto-impreso> down`. Este comando conserva el volumen.

## Autenticación e identidad

El modo de US-001 queda disponible para verificar el arranque y los endpoints públicos de salud. Para probar autenticación usá el perfil `auth` del Compose existente mediante el verificador de US-002. Requiere OpenSSL y `keytool` del JDK. En Windows el script busca OpenSSL en Git for Windows. Si está instalado en otro lugar, indicá su ruta en `OPENSSL_BIN`. Los puertos anteriores y el 18443 deben estar libres.

1. Empaquetá el backend mediante Maven Wrapper y ejecutá `npm ci` en `frontend`.
2. Desde la raíz ejecutá `node infra/verify-auth.mjs --local`. El script crea un proyecto aislado, dos cuentas sintéticas de Keycloak, un certificado y secretos efímeros. Usa los hosts `https://127.0.0.1:5173` para la aplicación y `https://localhost:18443` para el proveedor.
3. Confiá el certificado indicado solo en un perfil de navegador de pruebas y abrí la aplicación. El script indica la ubicación del fixture temporal con la credencial sintética. Arrancar otro entorno requiere cerrar el anterior con Ctrl+C. El verificador limpia sus procesos, contenedores y archivos efímeros, y conserva el volumen de PostgreSQL.
4. Para la prueba automatizada, instalá Chromium con `npm exec -- playwright install chromium` en `frontend` y ejecutá `node infra/verify-auth.mjs` desde la raíz. Playwright usa el certificado efímero de esa ejecución. El workflow ejecuta tanto el verificador bootstrap como el de autenticación y conserva sus reportes.

El backend recibe `APP_EXTERNAL_ORIGIN`, `OIDC_ISSUER_URI`, `OIDC_CLIENT_ID` y `OIDC_CLIENT_SECRET` por entorno. Registrar exactamente el callback `{APP_EXTERNAL_ORIGIN}/login/oauth2/code/commerce` en el emisor. El navegador accede al BFF bajo el mismo origen mediante HTTPS. Mantené los secretos fuera de Git y usá el proxy autorizado como único acceso externo al BFF. Integrar un proveedor productivo requiere aprobación independiente.

Una identidad admitida necesita un alta administrada previa. Como operador autorizado, verificá el issuer y el subject exactos en el IdP, suministralos como variables `issuer` y `subject` de `psql` y ejecutá con `ON_ERROR_STOP=1`:

```sql
SELECT commerce.provision_global_user(:'issuer', :'subject');
```

Para suspender, suministrá el UUID global como variable `user_id` de `psql` y ejecutá `SELECT commerce.suspend_global_user(:'user_id'::uuid);`. Repetir el alta conserva el UUID y el estado previo, incluida una suspensión. La auditoría registra el rol de base de datos del operador. Separá en producción las funciones de operación, migración y acceso de la aplicación.

Ver [US-002](docs/tasks/US-002.md) y su [contrato HTTP](docs/architecture/openapi-us-002.yaml).
