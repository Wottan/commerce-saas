# ADR 0004 — Identidad global, vinculación y aprovisionamiento

**Estado aprobado.**

## Contexto

La misma persona puede tener membresías en varias empresas cuando se implemente US-003. Las referencias locales deben sobrevivir cambios de correo. Un token del proveedor acredita identidad y el backend decide elegibilidad y permisos locales.

## Decisión

Usar UUID primario para el usuario global y una vinculación externa única por el par exacto `issuer` y `subject`. Aprovisionar cuentas de forma administrada antes del primer acceso. Comprobar el estado activo local en cada solicitud protegida. Si cambia la identidad externa, usar una operación administrativa explícita con verificación y auditoría. El UUID global es la referencia que consumirá US-003. Las decisiones de acceso a recursos de una empresa serán responsabilidad del módulo correspondiente y se evaluarán con permisos vigentes del servidor. [OIDC Core, estabilidad de identificadores](https://openid.net/specs/openid-connect-core-1_0.html#ClaimStability)

## Alternativas evaluadas

- **Correo como clave o unión automática.** El correo cambia y puede repetirse entre identidades. La unión automática pone en riesgo la titularidad de la cuenta.
- **Usar directamente el sujeto externo como clave interna.** Crea acoplamiento al issuer y al registro del cliente y dificulta migraciones del proveedor.
- **Alta abierta en el primer login.** Reduce trabajo operativo, pero amplía elegibilidad a cualquier cuenta que el proveedor acepte. El alta previa expresa una decisión de acceso propia de Commerce SaaS.
- **Identidad separada por empresa.** Simplifica algunos accesos aislados, pero duplica la cuenta y dificulta gobernar permisos y revocación en varias empresas.

## Consecuencias y validaciones

Se requiere un procedimiento de alta y baja con responsables antes de producción. Las bases impiden duplicar o reasignar una vinculación de forma implícita. Las pruebas cubren concurrencia, variación y colisión del correo, suspensión y separación de permisos. US-002 no incorpora membresías ni roles de sucursal. La futura operación offline deberá revalidar identidad y permisos al sincronizar.
