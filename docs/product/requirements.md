# Requisitos de Commerce SaaS

## Problema y usuarios

El equipo necesita una base técnica reproducible para desarrollar y validar cambios de Commerce SaaS desde un clon limpio. Para este incremento, los usuarios son desarrolladores, QA y revisores del proyecto. La propuesta comercial, sus usuarios y sus flujos se definirán en requisitos posteriores.

## Alcance propuesto del bootstrap

- Desarrollo local con backend Java 21, Spring Boot y Maven Wrapper, y frontend React, TypeScript estricto y Vite.
- PostgreSQL local mediante el [Compose existente](../../infra/docker-compose.yml), con migraciones versionadas en Flyway.
- Comprobación de arranque desde la interfaz hasta el backend, con contrato técnico inicial documentado en OpenAPI durante el diseño.
- Pruebas automatizadas, verificación en CI y documentación para reproducir el arranque y los controles.

Los desarrolladores podrán preparar el entorno y verificar el arranque. QA y revisores podrán repetir las comprobaciones y contrastar sus resultados con la CI.

## Fuera del alcance de US-001

Flujos comerciales, catálogo, pedidos, pagos, autenticación de usuarios, multitenencia, integraciones externas, recursos cloud y despliegues.

## Datos y privacidad

Los entornos de validación usarán datos sintéticos y credenciales locales o efímeras. Las credenciales se suministrarán mediante configuración externa y quedarán fuera del repositorio y de los logs. PostgreSQL local se mantendrá ligado a la interfaz de loopback.

## Primera entrega técnica

[US-001 — Bootstrap técnico](../tasks/US-001.md) reúne el alcance aprobado, las dependencias, los criterios de aceptación y la Definition of Done. El plan técnico y el contrato OpenAPI 0.2.0 cuentan con aprobación explícita según el [workflow create-product](../../factory/workflows/create-product.md).

## Próxima entrega técnica

Commerce SaaS es una plataforma B2B multiempresa. [US-002 — Autenticación e identidad](../tasks/US-002.md) propone que las personas puedan iniciar y cerrar sesión y que la plataforma reconozca su identidad global. US-003 definirá empresas, sucursales y membresías. Cualquier permiso sobre una empresa deberá evaluarse en el contexto de esa empresa en el backend.

El alcance, los criterios, el diseño, el contrato HTTP y los ADR de US-002 cuentan con aprobación humana para la implementación.

## Multiempresa y sucursales

[US-003 — Multiempresa y sucursales](../tasks/US-003.md) propone que cada comercio administre sus sucursales y el acceso de sus integrantes. La misma identidad global de US-002 podrá pertenecer a varias empresas con permisos distintos. El backend deberá validar la membresía y el permiso para cada operación en la empresa solicitada.

Este incremento prepara el alcance de empresa y sucursal que consumirán catálogo, stock, cajas y terminales POS. El alcance de US-003, sus criterios y los roles iniciales `ADMIN` y `MEMBER` cuentan con aprobación humana. El diseño técnico requiere aprobación antes de implementar.

## Operación por sucursal, cajas y terminales POS

[US-004](../tasks/US-004.md) incorpora permisos operativos por sucursal, administración de cajas y registro, autorización y revocación de terminales POS. Conserva la identidad global de US-002, los roles de empresa `ADMIN` y `MEMBER` de US-003 y el aislamiento por empresa mediante autorización en el servidor y PostgreSQL RLS.

Cada caja pertenece a una única sucursal. Una sucursal puede disponer de varias cajas online y designar administrativamente como máximo una terminal para uso offline futuro, incluso frente a solicitudes concurrentes. El POS web/PWA registra instalaciones con unicidad global y acredita posesión de sus credenciales. Cada perfil de navegador puede enrolarse y autorizarse por separado. Vincular varias terminales a una caja no autoriza operar concurrentemente una misma sesión. La autorización offline define elegibilidad para una integración posterior. Catálogo, stock, ventas y sincronización offline tienen su propio alcance en el roadmap.

El alcance funcional, la matriz y la división en cuatro incrementos están aprobados. El diseño actualizado de US-004.3 está pendiente de Architecture Gate.
