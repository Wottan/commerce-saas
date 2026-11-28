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
