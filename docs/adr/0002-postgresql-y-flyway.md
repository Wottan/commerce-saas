# ADR-002 — PostgreSQL con Compose y migraciones Flyway

**Estado aprobado.**

## Contexto

El repositorio incluye un servicio PostgreSQL en Compose. US-001 requiere demostrar que el primer arranque aplica una migración y que el siguiente valida su historial.

## Decisión

Reutilizar la definición de PostgreSQL 16 del producto en local y CI. Flyway administra el historial en `public` y crea el esquema `commerce` en V1, sin entidades ni datos comerciales. CI ejecuta la comprobación sobre una base aislada y conserva la misma base entre arranques. El servicio local queda ligado a loopback.

## Consecuencias

La CI necesita Docker Compose y un puerto libre en un runner aislado. La evidencia deberá comprobar tanto el esquema como el historial. Las migraciones posteriores se agregan en orden y las correcciones se aplican mediante una nueva versión.
