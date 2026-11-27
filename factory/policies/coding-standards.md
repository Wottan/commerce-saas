# Engineering standards

- Java 21 and Spring Boot: package by business domain, keep controllers thin; services own use cases.
- Avoid oversized generic abstractions; prefer readable, narrow interfaces.
- REST endpoints described in OpenAPI; validate inputs and return consistent errors.
- Flyway migration per DB change; no silent schema changes.
- React + TypeScript: strict types, accessible components, no hardcoded API URLs.
- Changes should be small and reviewable. Add tests for new behavior and known regressions.
- Prefer Conventional Commits (`feat:`, `fix:`, `test:`, `docs:`) when committing.
