# Checkpoint de US-003

## Aprobaciones humanas

- La aprobación de alcance de US-003 cubre los roles ADMIN y MEMBER y los siete criterios de aceptación.
- La instrucción «Continuemos US-003 — Multiempresa y sucursales utilizando Software Factory V2» confirma la aprobación del diseño arquitectónico, el modelo lógico, OpenAPI y los ADR 0005 y 0006. Autoriza implementar el alcance enumerado tras revisar cualquier condición obligatoria nueva de Factory V2.
- Los [criterios](../US-003.md), el [diseño](../../architecture/us-003.md), el [modelo lógico](../../architecture/us-003-data.md), el [contrato](../../architecture/openapi-us-003.yaml) y los [ADR 0005](../../adr/0005-aislamiento-multiempresa.md) y [0006](../../adr/0006-resolucion-tenant.md) conservan los textos validados contra el respaldo.

## Base y fase

- Rama `main`. HEAD local, `origin/main` y la referencia remota coinciden en `e874d6faef223b86a676bf49cf31b5d30cc11a9b`.
- Los SHA-256 de los siete documentos coinciden con el manifiesto tanto en el checkout como en el respaldo. El CLI informa `multi_agent_v2 stable true`.
- Implementación local de nivel 2 concluida. El usuario aprobó explícitamente las condiciones adicionales de Factory V2 y confirmó las aprobaciones anteriores. Se verificó Git antes de iniciar y tras las pruebas.

## Condiciones aprobadas de Factory V2

- La Factory requiere abrir y actualizar este checkpoint, seleccionar el nivel de impacto al inicio y registrar cada control como PASS, FAIL, NOT RUN o NOT APPLICABLE con evidencia vinculada al candidato.
- Se aplicó nivel 2 a la implementación local, con E2E de flujos críticos y la regresión completa de US-001 y US-002. El nivel 3 del candidato agrega CI de GitHub y evidencia consolidada de QA, seguridad y reviewer.
- La política fija métodos para los escaneos aplicables y requiere mitigar los hallazgos altos o críticos aplicables, o registrar una excepción humana explícita. La evidencia previa se reutiliza si sus entradas siguen siendo las mismas.

## Implementación y validación

- Database trabajó sobre Flyway V4/V5 y el aprovisionamiento de roles. Backend implementó servicios, API, seguridad Spring y pruebas focalizadas de tenancy. Frontend implementó el selector por ruta, sucursales y membresías. Se asignaron rutas disjuntas con un máximo de dos agentes concurrentes.
- La orquestación principal integró roles, Spring, verificadores Compose/Playwright, pruebas de regresión y evidencia. Las dos primeras consultas fallidas del fixture de identidad pasaron con un usuario separado de inspección y los permisos operativos previstos.
- Security revisó el aprovisionamiento y la auditoría. Se incorporaron la validación de credenciales y membresías preexistentes y la auditoría transaccional de sucursales.
- Maven verify con PostgreSQL fijado, compilación TypeScript/Vite, Vitest y ambos verificadores Compose/Playwright completaron con salida 0. Total de 48 pruebas, 0 fallidas y 0 omitidas. La prueba E2E fallida inicialmente se corrigió en el selector y pasó al repetirla.
- QA y reviewer de solo lectura completaron la revisión. Se ampliaron las pruebas de atomicidad y revocación y se corrigieron la respuesta a Content-Type inválido y la conservación del borrador al revalidar el contexto.
- Huella del candidato probado `67b1773127ba399d4de159aa502009d826d9859314571d35d71e9320dce2d803`. El diff incluye 38 rutas del candidato, 36 de implementación o diseño aprobado y dos de evidencia. `.harness-map.md` sigue local. [Matriz CA-01 a CA-07 y quality gates](quality-gates.md)
- Verificado Flyway desde V3 con identidad y sesión previa, reinicio sin reaplicaciones, roles efectivos, RLS y limpieza del pool, último administrador y revocación concurrente.
- Gitleaks, Actionlint, Swagger Parser, OSV Scanner offline y Trivy por digest ejecutados. Los avisos y límites de aplicabilidad quedan documentados en el informe.
- GO técnico para solicitar aprobación humana del primer commit y apertura del PR. El CI de nivel 3 requiere publicar ese candidato. El trabajo queda en pausa para revisión humana.
