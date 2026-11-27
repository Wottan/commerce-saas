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
