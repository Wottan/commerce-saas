# ADR 0003 — OIDC y sesiones del lado servidor

**Estado aprobado.**

## Contexto

US-002 incorpora autenticación al monolito Spring Boot y a la aplicación React. El navegador necesita iniciar y cerrar sesión. El servidor aplica la seguridad y conserva el ciclo de vida de cada sesión.

## Decisión

Integrar Spring Security OAuth2 Client como BFF confidencial del mismo origen con Authorization Code, PKCE S256 y OIDC. Reutilizar PostgreSQL con Spring Session JDBC y Flyway. Usar una cookie opaca host-only con `HttpOnly`, `Secure` y `SameSite=Lax`, expiración comprobada en el servidor y token CSRF de sesión enviado por cabecera. El navegador conserva el token CSRF solo en memoria. El logout elimina la sesión de Commerce SaaS incluso si el proveedor no está disponible. El SSO del proveedor conserva su propio ciclo de vida.

Keycloak es el proveedor propuesto para desarrollo y CI. Auth0 administrado es la primera opción de producción, condicionada a validar costo, residencia, habilitación cerrada, MFA y operación con el equipo. Mantener la aplicación portable mediante OIDC. [Keycloak](https://www.keycloak.org/server/containers) · [Especificación OIDC](https://openid.net/specs/openid-connect-core-1_0.html)

## Alternativas evaluadas

- **SPA como cliente público con tokens en navegador.** Reduce el estado del servidor, pero añade exposición y manejo de tokens y revocación en el navegador. El BFF facilita una sesión revocable y una API del mismo origen.
- **Credenciales locales o servidor de autorización propio.** Añade responsabilidad de custodia de credenciales, recuperación, MFA y operación a Commerce SaaS.
- **Keycloak autogestionado en producción.** Favorece simetría y control operativo. Exige disponibilidad, parches, respaldo y guardias para un servicio crítico.
- **Entra External ID administrado.** Alternativa si hay requisitos corporativos, licenciamiento o federación que lo favorezcan. Validar previamente habilitación cerrada, MFA y ciclo de altas. [Documentación OIDC de Microsoft Entra](https://learn.microsoft.com/en-us/entra/identity-platform/v2-protocols-oidc)
- **Redis para sesiones o sesiones locales en memoria.** Redis agrega infraestructura. Memoria simplifica el prototipo, con pérdida de sesiones en reinicios y dificultades para revocar en varias instancias.

## Consecuencias y validaciones

La autenticación necesita HTTPS, origen canónico, expiración y revocación del lado servidor. Agregar pruebas para PKCE, protección de fijación, CSRF, cookies, expiración y logout. Conservar los endpoints públicos de salud de US-001. La base de datos se convierte en dependencia de la sesión y el servidor debe denegar el acceso si falla. La instalación de un proveedor productivo requiere aprobación separada.
