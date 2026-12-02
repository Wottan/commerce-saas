# Release Candidate local — US-004.2

**GO para el candidato local.** Fase `RELEASE_CANDIDATE / AWAITING_APPROVAL`. Publicación e integración quedan sujetas a autorización humana y CI del candidato. [Quality Gates](quality-gates.md) · [Checkpoint](checkpoint.md)

| Identificador | Valor |
| --- | --- |
| Rama y base | `feat/commerce-saas-us-004-2` · `55fda6341a05d4eb35a681551c9a00d595683c69` |
| Contrato | OpenAPI 0.1.0, SHA-256 `7367A4D54BC679AB04C5DAD60A3397ADFC3C04B5ACDDF564ECC39C5D6E346F52` |
| Inventario de candidato | 19 archivos, [manifiesto SHA-256](candidate.sha256) con huella `05E0729D95390C618CB55078C8010877FFC2054213B35DCF2C67DF6F786C5233` |
| JAR candidato | `backend/target/commerce-saas.jar`, SHA-256 `7D7D63ED386FCDB0FC4365C86EC37B40B7C2DF9C733EB0C7EA64B30F481EE4EF` |
| JAR de reversión probado | Compilado desde la base registrada, SHA-256 `544C42C223D12F036E87F7B1521A6FBE699CD4E8E756CF351E6DD1C1B453E7AE` |
| Seguimiento | Checkpoint, Quality Gates, manifiesto y este handoff. `.harness-map.md` es preexistente y ajeno al candidato. |

## Cambios

Cajas lógicas por sucursal con alta, detalle, listado, renombre y baja definitiva. El código canónico queda reservado tras la baja. El alta equivalente usa el nombre original normalizado y devuelve la representación vigente de la caja activa. Los permisos operativos delimitan acceso, historial y auditoría. Los cambios usan ETag y las escrituras de estado y de auditoría comparten transacción.

## Operación y verificación

1. Con una instalación V6 y el administrador autorizado, ejecutar el aprovisionamiento actualizado de `infra/provision-db-roles.sql`. Usar las credenciales del entorno. Iniciar el JAR para aplicar V7 y verificar salud y acceso por sucursal. El procedimiento local detallado está en el [README](../../../README.md).
2. Para reproducir, ejecutar Maven Wrapper `verify` con el digest de PostgreSQL fijado en Compose, `npm ci`, `npm run build`, `npm test` y los verificadores `node infra/verify-bootstrap.mjs` y `node infra/verify-auth.mjs` en secuencia.
3. Para AG-06, compilar el JAR anterior desde un archivo Git de la base exacta y pasar su ruta absoluta como `COMMERCE_ROLLBACK_BASELINE_JAR` al verificador autenticado. El perfil de prueba crea datos V7, cambia de binario en la misma base aislada y compara las huellas de las filas antes y después.
4. Una reversión de aplicación conserva V7 y sus datos. La prueba local del binario anterior pasó para arranque, salud, OIDC y acceso operativo. La evaluación de producción debe contemplar la política de retención de auditoría y el procedimiento heredado de recuperación del último administrador.

Las mediciones de bloqueo y planes corresponden al fixture local. Los análisis de dependencias e imágenes conservan el alcance y la fecha de las bases descritos en los Quality Gates. La CI remota de este candidato queda pendiente. Cada acción de commit, push, PR, merge o despliegue requiere autorización explícita.
