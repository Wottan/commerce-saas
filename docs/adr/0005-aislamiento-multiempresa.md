# ADR 0005 — Aislamiento multiempresa en aplicación y PostgreSQL

**Estado propuesto.** [Diseño US-003](../architecture/us-003.md) · [Modelo lógico](../architecture/us-003-data.md)

## Decisión

Aplicar autorización por identidad global, membresía vigente y rol en el servicio transaccional. Todas las operaciones de persistencia tenant-scoped especifican su tenant. Añadir RLS con políticas de lectura y escritura que exijan concordancia con el tenant validado. Las claves compuestas evitan relaciones entre recursos de distintos tenants incluso cuando falla una comprobación de aplicación.

Cada transacción fija identidad y tenant con configuración local a la transacción sobre la misma conexión que ejecuta el trabajo. La capa de persistencia fija explícitamente un contexto limpio al inicio y falla de forma cerrada si faltan campos o no son válidos. El pool no concede autoridad por estado residual. Las políticas usan `USING` para visibilidad y `WITH CHECK` para las filas escritas. Separa el rol de aplicación sin propiedad, superusuario ni `BYPASSRLS`, los roles dueños y migradores y el operador de alta. Las tablas tenant-scoped usan `ENABLE` y `FORCE ROW LEVEL SECURITY`. La aplicación carece de privilegios de DDL, `TRUNCATE`, cambio de rol operativo y alta directa de tenant.

El descubrimiento y la validación inicial leen solo membresías activas del UUID global de la transacción a través de funciones acotadas. Su rol ejecutor carece de login, propiedad y `BYPASSRLS`, tiene políticas de lectura propias y se mantiene separado del rol de aplicación. Fijar `search_path`, cualificar objetos, revocar `EXECUTE` público y evitar SQL dinámico en funciones privilegiadas. Revisar la pertenencia efectiva a roles y que políticas permisivas superpuestas no amplíen el conjunto de filas por combinación OR.

US-003 serializa cambios administrativos mediante el protocolo transaccional del modelo lógico. RLS limita el tenant y los servicios deciden el permiso de negocio y la regla de último ADMIN. La separación de credenciales y los nombres de roles por entorno deberán validarse antes de habilitar producción.

## Alternativas evaluadas

- Filtros de aplicación sin RLS. Son sencillos y permiten repetir la validación del rol. Una consulta que omita el tenant puede atravesar la frontera de datos.
- RLS como único control. Requiere privilegios administrativos y contexto correctos, y no expresa por sí sola la autorización de una operación de negocio.
- Esquema o base por tenant. Aumenta el aislamiento físico y el costo de migraciones, pools, altas y recuperación. No se justifica para este incremento de monolito.

## Límites y pruebas

RLS protege ante omisiones accidentales del filtro con el contexto correcto. Un proceso comprometido o SQL arbitrario en el rol que fija el contexto sigue siendo un riesgo. Las verificaciones de integridad referencial pueden consultar filas fuera de RLS y revelar existencia por diferencias de error. El contrato normaliza las respuestas y limita unicidades al tenant cuando corresponde. Comprobar que roles reales, propietarios, contexto ausente, reutilización de conexión, rollback, funciones de descubrimiento y referencias cruzadas se comporten como se diseñó. [Políticas RLS de PostgreSQL 16](https://www.postgresql.org/docs/16/ddl-rowsecurity.html) · [Configuración transaccional](https://www.postgresql.org/docs/16/functions-admin.html#FUNCTIONS-ADMIN-SET)
