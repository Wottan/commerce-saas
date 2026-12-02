# US-004.1 — Candidato de versión

**NO-GO de auditoría para el SHA anterior** `9c4621b5d07bf2be9849fd9584d42892cb3f4715`, cuya [CI](https://github.com/Wottan/commerce-saas/actions/runs/46770351895) pasó antes de la auditoría externa. La publicación de la corrección está autorizada. El [PR #5](https://github.com/Wottan/commerce-saas/pull/5) registra el resultado de CI y la recomendación para el nuevo SHA.

**GO local para el candidato corregido** `a430e38169efefb15fa13ecf2e23be7a13198a88`. Los ocho hallazgos se cerraron en la [matriz de auditoría](quality-gates.md#cierre-focalizado-de-auditoría). Esta huella corresponde al delta local sobre el SHA publicado.

- Base de Git `18c7f945ebb53c65ecb684bae45ba80fa890639d` en `pilot/factory-v2.1`.
- El candidato experimental con huella `6afa280adb1d4984cb796baed2f9d8835bd108cd` se publicó como `9c4621b5d07bf2be9849fd9584d42892cb3f4715`. Esa es la base del delta local de auditoría.
- La aplicación conserva `0.1.0-SNAPSHOT`. El contrato de roles es [OpenAPI 0.2.0](../../architecture/openapi-us-004-1.yaml) y la migración es V6.
- El diseño, modelo y OpenAPI 0.2.0 ya cuentan con aprobación técnica. Se conservan los artefactos exactos y sus huellas vigentes e históricas. [Registro de aprobación](checkpoint.md#decisiones-humanas-verificadas)
- El candidato incorpora roles por sucursal, consulta de acceso efectivo, historial para administradores y escritura condicional. El retiro automático de permisos y su auditoría se confirman con la transición de identidad o membresía.

## Verificación y límites del GO

- Maven pasó 29 pruebas Surefire y 20 de integración. La ejecución focalizada posterior pasó los 16 casos finales de `TenantIsolationIT`. Se reutilizaron 11 pruebas Vitest y 6 Playwright del candidato publicado porque sus insumos permanecen intactos.
- Trivy completó el escaneo de PostgreSQL y Keycloak. Los avisos altos y críticos corresponden a rutas de ejecución ausentes del fixture o a una mitigación del paquete de confianza ya verificada para el mismo digest. El hallazgo nuevo de OpenSSL requiere un servidor QUIC y PostgreSQL se publica por TCP en loopback. El [informe de gates](quality-gates.md) registra exposición, correcciones y mitigaciones por grupo. No se aceptó riesgo ni se cambiaron componentes.
- Conservar los digests, los datos sintéticos y el alcance de red del fixture. Si se propone usar esas imágenes fuera del fixture o adoptar otros digests, reevaluar exposición y repetir los gates afectados antes de autorizar ese cambio.

## Preparación y verificación

1. En el entorno autorizado, aprovisionar los roles internos con el procedimiento PostgreSQL documentado en [README](../../../README.md). Verificar que solo el migrador puede asumirlos y que conserva `NOCREATEROLE`.
2. Preparar una copia de seguridad autorizada antes de la actualización de un entorno persistente. Aplicar Flyway a través del arranque normal con la cuenta de migración. Verificar que V6 se confirme una vez y que readiness y liveness respondan según US-001.
3. Ejecutar los comandos del [informe de gates](quality-gates.md) sobre la huella del candidato. El fixture de navegador usa proyectos Compose nuevos, puertos loopback alternativos y datos sintéticos.
4. Como administrador, consultar una sucursal, otorgar un rol a un miembro, comprobar el acceso desde su sesión y retirar el rol. Verificar los eventos y que el miembro carece de acceso operativo en otra sucursal.

## Recuperación

Un error de preflight o durante la migración transaccional impide completar el arranque. Corregir los requisitos de rol, comprobar Flyway y reintentar con el artefacto revisado. Si el fallo se detecta después de V6, usar una corrección hacia delante. **El rollback al binario de US-003 sobre un esquema V6 sigue sin verificarse y queda fuera del procedimiento respaldado.** La restauración de datos o la validación de una reversión requieren autorización específica. Preservar las asignaciones y su historial al gestionar un incidente.

## Aprobaciones pendientes

Revisar la evidencia y las limitaciones de gates antes de autorizar acciones de integración. Commit, push, PR, merge y despliegue requieren autorización humana explícita. La retención y la recuperación administrativa quedan pendientes antes de producción.
