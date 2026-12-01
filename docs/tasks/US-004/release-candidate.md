# US-004.1 — Candidato de versión

**GO para entregar el candidato local y solicitar aprobación de integración.** Los quality gates locales aplicables quedaron cerrados. CI remota y despliegue siguen pendientes de sus autorizaciones.

- Base de Git `18c7f945ebb53c65ecb684bae45ba80fa890639d` en `pilot/factory-v2.1`.
- Huella del candidato `6afa280adb1d4984cb796baed2f9d8835bd108cd`. Huella y SHA-256 del JAR reconciliados con el informe de la sesión anterior.
- La aplicación conserva `0.1.0-SNAPSHOT`. El contrato de roles es [OpenAPI 0.2.0](../../architecture/openapi-us-004-1.yaml) y la migración es V6.
- El candidato incorpora roles por sucursal, consulta de acceso efectivo, historial para administradores y escritura condicional. El retiro automático de permisos y su auditoría se confirman con la transición de identidad o membresía.

## Verificación y límites del GO

- Maven pasó 29 pruebas unitarias y 15 de integración, Vitest pasó 11 y Playwright pasó 6 en proyectos aislados. Se reutilizó la evidencia del candidato intacto.
- Trivy completó el escaneo de PostgreSQL y Keycloak. Los avisos altos y críticos corresponden a rutas de ejecución ausentes del fixture o a una mitigación del paquete de confianza ya verificada para el mismo digest. El hallazgo nuevo de OpenSSL requiere un servidor QUIC y PostgreSQL se publica por TCP en loopback. El [informe de gates](quality-gates.md) registra exposición, correcciones y mitigaciones por grupo. No se aceptó riesgo ni se cambiaron componentes.
- Conservar los digests, los datos sintéticos y el alcance de red del fixture. Si se propone usar esas imágenes fuera del fixture o adoptar otros digests, reevaluar exposición y repetir los gates afectados antes de autorizar ese cambio.

## Preparación y verificación

1. En el entorno autorizado, aprovisionar los roles internos con el procedimiento PostgreSQL documentado en [README](../../../README.md). Verificar que solo el migrador puede asumirlos y que conserva `NOCREATEROLE`.
2. Preparar una copia de seguridad autorizada antes de la actualización de un entorno persistente. Aplicar Flyway a través del arranque normal con la cuenta de migración. Verificar que V6 se confirme una vez y que readiness y liveness respondan según US-001.
3. Ejecutar los comandos del [informe de gates](quality-gates.md) sobre la huella del candidato. El fixture de navegador usa proyectos Compose nuevos, puertos loopback alternativos y datos sintéticos.
4. Como administrador, consultar una sucursal, otorgar un rol a un miembro, comprobar el acceso desde su sesión y retirar el rol. Verificar los eventos y que el miembro carece de acceso operativo en otra sucursal.

## Recuperación

Un error de preflight o durante la migración transaccional impide completar el arranque. Corregir los requisitos de rol, comprobar Flyway y reintentar con el artefacto revisado. Si el fallo se detecta después de V6, preferir la corrección hacia delante. La restauración de datos o el uso de un binario anterior sobre V6 requieren validación del procedimiento y autorización específica. Preservar las asignaciones y su historial al gestionar un incidente.

## Aprobaciones pendientes

Revisar la evidencia y las limitaciones de gates antes de autorizar acciones de integración. Commit, push, PR, merge y despliegue requieren autorización humana explícita. La retención y la recuperación administrativa quedan pendientes antes de producción.
