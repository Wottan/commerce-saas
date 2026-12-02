# Checkpoint de US-004

| Campo | Estado |
| --- | --- |
| Historia | [US-004 — Roles operativos, cajas y terminales POS](../US-004.md) |
| Base | `pilot/factory-v2.1` y referencia local `origin/main` en `18c7f945ebb53c65ecb684bae45ba80fa890639d`. La auditoría inicial se hizo en `main` del workspace anterior. |
| Candidato | HEAD publicado del [PR #5](https://github.com/Wottan/commerce-saas/pull/5), `4b3a9de28a84e7cf50baf356437c8c899bd62c52`. Materializa el delta de auditoría `a430e38169efefb15fa13ecf2e23be7a13198a88` sobre `9c4621b5d07bf2be9849fd9584d42892cb3f4715`. El candidato inicial conserva la huella histórica `6afa280adb1d4984cb796baed2f9d8835bd108cd`. |
| Flujo y fase | `enhance-product`, `RELEASE_CANDIDATE / AWAITING_APPROVAL` para US-004.1. Ver [adopción estable de Factory v2.1.0](../../maintenance/factory-v2.1.md). |
| Alcance y criterios | Definición y cuatro incrementos aprobados con las precisiones incorporadas en US-004. US-002 y US-003 son dependencias aprobadas. |
| Impacto previsto | Nivel 2 por autorización, aislamiento y concurrencia. Nivel 3 si se prepara un candidato de publicación. |
| Trabajo completado | Implementación de V6, cinco operaciones Java, interfaz React y pruebas de US-004.1. Regresión local US-001 a US-003. Revisiones independientes y corrección del grant heredado sobre épocas y la regresión del selector de sucursales. |
| Evidencia | [Auditoría inicial](auditoria-inicial.md), [gates del candidato](quality-gates.md) y [handoff](release-candidate.md) conservan el estado previo a la publicación del delta de auditoría. El resultado remoto del SHA corregido figura en Controles. |
| Seguridad y riesgos | Los gates locales verificaron aislamiento, revocación y auditoría atómica. Trivy se cerró sobre los dos digests del fixture. Los hallazgos altos y críticos se evaluaron para uso aislado sin excepciones. |
| Pendientes | El PR #5 sigue abierto en borrador. El merge requiere autorización explícita. La retención de auditoría y la recuperación administrativa siguen pendientes antes de producción. |
| Próxima acción | Esperar la decisión sobre el candidato. Antes de integrar, verificar la autorización aplicable, el HEAD y los checks del PR. |

## Decisiones humanas verificadas

| Historia | Acción autorizada | Alcance y artefacto | Decisión y fuente | Validez |
| --- | --- | --- | --- | --- |
| US-004 | Aprobar definición funcional | Historia, criterios y cuatro incrementos, con las precisiones incorporadas | Aprobada en el mensaje del usuario que comienza «Apruebo la definición funcional de US-004» | Vigente para ese alcance |
| US-004.1 | Iniciar diseño técnico | Roles operativos por sucursal, consulta operativa y auditoría | Autorizada en el mismo mensaje, exclusivamente para US-004.1 | Vigente hasta el gate de aprobación del plan técnico |
| US-004.1 | Corregir diseño y contrato | Precondición optimista que vincula versión y elegibilidad, con atomicidad y 412. Corrección de hallazgos de la revisión. | Aprobada en el mensaje «Apruebo las dos decisiones propuestas» del 1 de diciembre de 2026 | Vigente para preparar un nuevo candidato técnico |
| Tooling de pruebas | Parametrizar cuatro puertos de loopback | Configuración optativa, valores predeterminados y controles de aislamiento vigentes | Autorizada por separado en el mismo mensaje | Vigente para el cambio de tooling |
| US-004.1 | Aprobar diseño y contrato | Huellas del diseño/modelo y OpenAPI 0.2.0 listadas abajo | Aprobada en el mensaje «Apruebo el diseño técnico, el modelo de datos y OpenAPI 0.2.0 de US-004.1» | Vigente para el alcance y contrato aprobados |
| US-004.1 | Implementar y validar candidato | Slice de roles operativos y quality gates en infraestructura aislada | Autorizada en el mismo mensaje | Vigente para US-004.1 y pruebas aisladas |
| US-004.1 | Commit, push, PR borrador y verificación de CI | Candidato `6afa280adb1d4984cb796baed2f9d8835bd108cd`, tres commits, rama `pilot/factory-v2.1` contra `main` | Autorizada en el mensaje «Apruebo la publicación experimental del Release Candidate de US-004.1» | Vigente para la publicación experimental. No incluye merge, despliegue, tags, releases ni aceptación de riesgos para producción. |
| US-004.1 | Corregir H-01 a H-08 y validar localmente | Pruebas afectadas, AGENTS.md del producto y documentación. | Autorizada en el mensaje «US-004.1 — Correcciones de auditoría independiente del PR #5» | Vigente para correcciones locales. La nueva huella requiere autorización adicional para commit, push o merge. |
| US-004.1 | Commit, push no forzado y verificación de CI | Huella `a430e38169efefb15fa13ecf2e23be7a13198a88` sobre `9c4621b5d07bf2be9849fd9584d42892cb3f4715`, rama `pilot/factory-v2.1` y PR #5 | Autorizada en el mensaje «Apruebo la publicación del candidato corregido de US-004.1» | Ejecutada para el delta publicado como `4b3a9de`. Merge, despliegue, tags y releases requieren aprobación separada. |

Se aplican gates de nivel 3 para la entrega de candidato. El alcance incluye el módulo Java operativo, V6, aprovisionamiento de roles, interfaz React y sus pruebas. Se preservan los cambios previos de Factory y los verificadores parametrizados.

## Candidato documental de US-004.1

Huellas Git de los documentos aprobados, calculadas con `git hash-object`. El candidato de implementación completo se identifica en el informe de gates.

**Aprobación técnica vigente.** El diseño, el modelo y OpenAPI 0.2.0 mantienen los blobs exactos que aprobó el usuario. Sus rótulos de propuesta reflejan el momento de redacción y se conservan como parte de esos artefactos. La decisión registrada arriba acredita su aprobación.

| Artefacto | Huella |
| --- | --- |
| [Definición de US-004](../US-004.md) | `197acb9b4b29490dfd11543ab4b156a0e32477c5` |
| [Diseño y modelo de US-004.1](../../architecture/us-004-1.md) | `ed15ab8b9a693091f150dd1813acc3f37f8954d6` |
| [OpenAPI 0.2.0](../../architecture/openapi-us-004-1.yaml) | `9c1064346c98ed69bdd8e804c9f38b0bcc9d7435` |
| [Requisitos de producto](../../product/requirements.md) | `c2b83858301e87459a3baac0407c0634f04bcb37` |

El Architecture Gate anterior dio NO-GO al candidato con diseño `664dfc8f0fc1df5dfb49edc2a32b500e62767481`, contrato 0.1.0 `33d82a53605785262f835897918de724ce397ed4` y definición `4d6846346307dc3650936ea1d1e7a80d8c3aa348`. Su validación estática de OpenAPI conserva valor histórico para ese contrato. Los cambios de precondición, privilegios y trazabilidad requirieron revisión focalizada y nueva validación del contrato.

El cambio separado de tooling incluye `README.md`, `frontend/e2e/tenancy.spec.ts`, `frontend/playwright.config.ts`, `infra/docker-compose.yml`, `infra/test-database.mjs`, `infra/test-ports.mjs`, `infra/verify-auth.mjs` e `infra/verify-bootstrap.mjs`. Huella `ff2b6c21d7c044ced22c031268ee16eec5ec22d1` de su manifiesto ordenado de rutas y huellas Git.

## Asignaciones y archivos

- `product_analyst` aplicó `idea-to-prd` y tuvo permiso de edición exclusivamente sobre `docs/tasks/US-004.md`. Su resultado es la definición funcional enlazada arriba.
- La orquestación principal verificó el baseline, revisó la definición y tuvo a cargo `docs/tasks/US-004/auditoria-inicial.md`, este checkpoint y la propuesta en `docs/product/requirements.md`.
- En esta reanudación, `architect` redactó diseño, modelo y OpenAPI. `security` inspeccionó V2/V5 y revisó el diseño en solo lectura. La orquestación principal incorporó las precisiones, verificó el requisito de aprovisionamiento por el rol `NOCREATEROLE` del migrador, validó el contrato y actualizó este checkpoint. Se usaron como máximo dos subagentes concurrentes.
- Para 0.2.0, `architect` actualizó diseño y OpenAPI, `devops` parametrizó los verificadores, `reviewer` revalidó el candidato técnico en solo lectura, `security` revisó el tooling y la orquestación principal completó los criterios, las aclaraciones documentales y las comprobaciones. Se usaron como máximo dos subagentes concurrentes.
- `.harness-map.md` es un archivo local preexistente ajeno al candidato.

## Controles

| Control | Resultado |
| --- | --- |
| Base y runtime Multi-Agent V2 | `PASS`. Evidencia y limitación de conectividad en auditoría inicial. |
| Alcance documental y referencias locales | `PASS`. Cero referencias locales faltantes. `git diff --check` devolvió 0. |
| OpenAPI 0.2.0 | `PASS`. Swagger Parser 2.1.27 procesó cuatro rutas con cero diagnósticos. La verificación de contrato confirmó ETag en lectura individual, If-Match requerido, 412 y 428, y 204 sin ETag. |
| Architecture Gate, revisión focalizada | `APROBADO` por el usuario para los blobs vigentes del diseño, modelo y OpenAPI 0.2.0. El GO de revisión técnica precedió a esa aprobación. |
| Tooling, controles estáticos | `PASS`. Sintaxis Node de seis archivos, comprobaciones de puertos y JDBC, incluido bootstrap con una variable Keycloak inválida que no aplica al escenario, y render de Compose con defaults, alternativos y Keycloak 443 sin iniciar servicios. |
| Integración, E2E y regresión US-001 a US-003 | `PASS` local, Maven 29 Surefire y 15 Failsafe, Vitest 11 y Playwright 1 + 5. |
| Ejecución de migraciones y análisis de dependencias | `PASS`. V5 → V6 y arranque limpio verificados. Escaneos offline de Maven y npm en el informe de gates. |
| Trivy 0.70.0 y aplicabilidad | `PASS` para el fixture aislado. Se recuperaron los dos reportes completos y la salida 0, se verificó la huella del candidato y del JAR, y se cerró la evaluación sin repetir pruebas ni cambiar componentes. |
| CI remota | `PASS` para `4b3a9de28a84e7cf50baf356437c8c899bd62c52`. [Bootstrap verification](https://github.com/Wottan/commerce-saas/actions/runs/46774369879) terminó en success. La ejecución del SHA inicial figura en el informe histórico de gates. |

La auditoría diferencial cerró H-01 a H-08 y dio GO técnico para merge del SHA `4b3a9de`. La CI del mismo SHA respaldó 66 pruebas (29 Surefire, 20 Failsafe, 11 Vitest y 6 Playwright), según el registro del piloto. El GO técnico queda vinculado a ese SHA. Los informes locales conservan su alcance original, incluida la ejecución focalizada de 16 casos de `TenantIsolationIT`. [Matriz de cierre](quality-gates.md#cierre-focalizado-de-auditoría) · [Registro del piloto](https://github.com/Wottan/software-factory-codex/blob/f241d0970107b1da96cfe03ddec165818565f474/docs/tasks/factory-v2.1/piloto-commerce-saas.md)
