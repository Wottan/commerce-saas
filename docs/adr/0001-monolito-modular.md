# ADR-001 — Monolito modular con frontend separado

**Estado aprobado.**

## Contexto

US-001 requiere verificar el flujo completo desde React hasta PostgreSQL. Los límites comerciales dependen de requisitos posteriores.

## Decisión

Mantener un backend Spring Boot desplegable como una unidad, con paquetes agrupados por capacidad. Empezar por la capacidad técnica `bootstrap` y su contrato HTTP documentado en OpenAPI. Mantener el frontend en un proyecto Vite con el backend accesible bajo `/api` en el mismo origen mediante proxy.

## Consecuencias

El flujo local requiere dos procesos de aplicación y una instancia PostgreSQL. Un artefacto de backend reduce el costo operativo. Los paquetes por capacidad permiten establecer límites futuros cuando existan casos de uso aprobados.
