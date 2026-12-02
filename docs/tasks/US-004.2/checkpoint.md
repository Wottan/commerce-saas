# Checkpoint — US-004.2

| Campo | Registro |
| --- | --- |
| Workflow e impacto | `enhance-product`. Nivel 2 para la historia, con revisión independiente de seguridad por cambios de permisos, RLS y migración. Nivel 3 antes de proponer integración. |
| Fase y condición | `INTEGRATION / ACTIVE` durante la publicación autorizada. El gate posterior requiere auditoría independiente del PR. |
| Factory | Release estable v2.1.0, tag resuelto localmente a `f241d0970107b1da96cfe03ddec165818565f474`. El PR #5 incorporó el snapshot y las personalizaciones documentadas en [adopción estable](../../maintenance/factory-v2.1.md). |
| Base local | `feat/commerce-saas-us-004-2` desde `main`, `55fda6341a05d4eb35a681551c9a00d595683c69`, igual a `origin/main` y al `main` consultado en GitHub. |
| Dependencia | [PR #5](https://github.com/Wottan/commerce-saas/pull/5) integrado sobre `main`, squash `55fda6341a05d4eb35a681551c9a00d595683c69`. Head `d95835d9120c310e0e6e25d5044da8b012278d60` con [verify SUCCESS](https://github.com/Wottan/commerce-saas/actions/runs/46784740356/job/143131693339). El diff de backend, frontend, infra, workflow y OpenAPI de US-004.1 entre el head y el squash está vacío. Los estados de PR en borrador de los documentos históricos corresponden al handoff anterior. |
| Alcance | [US-004 aprobada](../US-004.md), [criterios del incremento](../US-004.2.md). Alta, consulta, edición y baja de cajas por sucursal. Terminales POS, turnos, arqueos, ventas, cobros, offline y exclusividad de ocupación quedan fuera del incremento. |
| Workspace previo | `.harness-map.md` preexistente sin seguimiento, excluido de los insumos de la historia. |

| Historia | Acción | Alcance y artefacto | Decisión | Fuente y vigencia |
| --- | --- | --- | --- | --- |
| US-004.2 | Intake y rama local | Baseline del PR #5, Factory V2.1.0 y rama local | Autorizado y ejecutado | Solicitud humana «Inicia US-004.2 — Gestión de cajas por sucursal». |
| US-004.2 | Criterios y elaboración del diseño | Desglose de US-004 aprobada y diseño técnico del incremento | Autorizado | Misma solicitud. Se aplica al alcance funcional existente. |
| US-004.2 | Aprobación del diseño, implementación y validación local | Criterios C2-01–09, diseño y OpenAPI 0.1.0 con huellas de abajo, base `55fda63`, controles AG-01–06 | Autorizado | Mensaje humano «US-004.2 — Aprobación del Architecture Gate». Las tres huellas y la base se verificaron al reanudar. Cambios materiales requieren aprobación. |
| US-004.2 | Commit, push no forzado, PR borrador y CI | Huella `05E0729D95390C618CB55078C8010877FFC2054213B35DCF2C67DF6F786C5233`, base `55fda63`, rama `feat/commerce-saas-us-004-2` | Autorizado | Mensaje humano «US-004.2 — Publicación del Release Candidate». Cualquier cambio material requiere nueva autorización. |
| US-004.2 | Merge, despliegue, tags y releases | Acciones protegidas excluidas de la publicación | Pendiente | Sin autorización para estas acciones. |

## Artefactos y evidencia

| Insumo del Architecture Gate | SHA-256 |
| --- | --- |
| [Criterios](../US-004.2.md) | `9CE3F4239599B1DBBA89B5559AAFDAD716CD95C614BAA2E3FCCCEFF70D07FEB7` |
| [Diseño](../../architecture/us-004-2.md) | `A44E0FCD03558467021422FDE033FF0704143A6ADB814D054B00C5CE074432F0` |
| [Contrato](../../architecture/openapi-us-004-2.yaml) | `7367A4D54BC679AB04C5DAD60A3397ADFC3C04B5ACDDF564ECC39C5D6E346F52` |

Product Analyst preparó los criterios. Architect elaboró diseño y contrato. QA revisó la trazabilidad y propuso casos que se incorporaron al diseño. Security revisó de nuevo el diseño final tras los ajustes de precedencia HTTP, instantáneas SQL y construcción de ETag. Reviewer evaluó los tres artefactos finales y recomendó solicitar aprobación. Los archivos de seguimiento son este checkpoint y el [informe de Quality Gates](quality-gates.md). Los cinco archivos son locales y están sin seguimiento en Git.

## Reanudación

La rama y la base coinciden con el registro. Se verificaron las tres huellas aprobadas y se preserva la evidencia de diseño. El inventario recuperado incluye una migración V7 aún sin aprovisionamiento ni fixtures adaptados, tres clases HTTP sin manejo completo de errores, la vista React con sus pruebas y el E2E sin conectar al verificador. Los reportes existentes se consideran históricos hasta vincularlos a los insumos actuales.

**Próxima acción.** Completar V7, aprovisionamiento y pruebas con Database. Frontend verifica vista, Vitest y E2E. El principal completa API, conecta Playwright al verificador y prepara las pruebas HTTP antes de los controles de nivel 3.

## Preparación de validación local

Se completó el cableado HTTP y se incorporaron pruebas de entradas y del protocolo condicional, además de una opción de verificación del binario de US-004.1 sobre V7. El frontend pasó build y 16 pruebas Vitest. La primera prueba de migración alcanzó V7 y falló con SQLSTATE `42501` al conceder acceso a la función de V6. Database corrige la concesión y ejecuta la suite de integración focalizada sobre PostgreSQL del fixture. QA de frontend confirmó el descubrimiento del nuevo Playwright. Las revisiones estáticas iniciales pidieron evaluar precondiciones después de autorizar, probarlas en HTTP real y documentar el nuevo aprovisionamiento de V7. Estos cambios están incorporados, con validación ejecutable pendiente.

**Próximos controles costosos.** Maven Wrapper `verify` con el digest PostgreSQL de Compose, verificador bootstrap, verificador autenticado con Playwright y comprobación opcional AG-06 usando un JAR compilado de un archivo Git de la base exacta. Después se verificarán inventario, secretos, alcance de evidencia reutilizable y revisiones sobre el candidato final.

## Validación ejecutada

La concesión a los roles internos usa al propietario V6 durante la migración y restablece el rol del migrador. Maven Wrapper terminó con 34 pruebas unitarias y 27 de integración, todas aprobadas. PostgreSQL aceptó el esquema limpio y la actualización de V6 con datos. La suite verificó AG-01 y AG-02 y observó una espera de 31,402 ms bajo contención deliberada del mutex en AG-05. El build de frontend y 16 pruebas Vitest pasaron con las versiones fijadas. Se conservan los insumos aprobados. El siguiente paso es completar los verificadores de navegador y AG-06, obtener las revisiones finales y vincular evidencias al manifiesto.

Bootstrap, autenticación con Keycloak y la reversión AG-06 completaron los escenarios sobre Compose aislado. Se añadió únicamente un caso de integración focalizado para el plan de paginación con 4.000 cajas y 4.000 eventos, y el desempate y alcance del cursor de auditoría. Ejecutar ese caso sin volver a empaquetar el JAR ya verificado.

La comprobación de paginación pasó. QA señaló dos combinaciones concurrentes con cobertura separada en la primera ejecución. Se ampliaron las aserciones de la prueba existente para alta incompatible concurrente y baja confirmada antes del renombre. Ejecutar el caso focalizado y revisar el delta de prueba. Los insumos de empaquetado y navegador son idénticos.

## Handoff

El caso focal ampliado pasó con ambas combinaciones y reviewer verificó el delta. QA y Security confirmaron el alcance de los controles y el principal vinculó la evidencia ejecutable de AG-01 a AG-06. La medición final de contención fue de 38.929 µs en el fixture. El candidato local tiene recomendación **GO** y 19 archivos con huella de manifiesto `05E0729D95390C618CB55078C8010877FFC2054213B35DCF2C67DF6F786C5233`. [Inventario](candidate.sha256) · [Handoff](release-candidate.md) · [Quality Gates](quality-gates.md)

**Próxima acción.** Esperar la decisión humana sobre este candidato. Ante una autorización posterior, verificar nuevamente manifiesto, base y alcance de la acción. La CI remota y las aprobaciones de integración siguen pendientes.

## Publicación autorizada

La base exacta coincide con `main` local, `origin/main` y la consulta de `main` en GitHub. Se conserva el manifiesto del candidato y se registra la [evidencia de publicación](publication.md). Próxima acción: publicar el árbol verificado, comprobar la CI sobre el SHA resultante y detenerse para la auditoría independiente del PR.
