# Adopción estable de Software Factory v2.1.0

## Checkpoint de adopción

| Campo | Estado |
| --- | --- |
| Flujo y fase | `enhance-product`, `RELEASE_CANDIDATE / AWAITING_APPROVAL` |
| Base del delta | `pilot/factory-v2.1`, HEAD `4b3a9de28a84e7cf50baf356437c8c899bd62c52` |
| Alcance aprobado | Preparar y verificar la adopción estable y reconciliar la continuidad de US-004.1. Fuente humana: «Commerce SaaS — Adopción definitiva de Software Factory V2.1.0». |
| Impacto | Nivel 1 para el delta documental. Se recupera la evidencia de nivel 3 de US-004.1 sobre sus insumos originales. |
| Candidato | Este registro y [checkpoint de US-004](../tasks/US-004/checkpoint.md). La huella final se entrega con el manifiesto del delta. |
| Próxima acción | Obtener autorización explícita para commit y push del delta identificado por su huella. Después del push, verificar checks del nuevo SHA y el estado del PR. El merge requiere su propia autorización. |

## Procedencia y continuidad

- Tooling adoptado: **v2.1.0**, commit `f241d0970107b1da96cfe03ddec165818565f474`. GitHub confirmó el release publicado, con `draft=false` y `prerelease=false`, y la referencia al tag anotado `0e090e3a7f55e7d8d4d0ad3c1634cbe1862a4eaa`, que apunta al commit indicado. El tag local y su resolución corroboran ambos objetos. [Release estable](https://github.com/Wottan/software-factory-codex/releases/tag/v2.1.0)
- GitHub confirmó que la CI de Factory en `main` terminó en `success` sobre ese commit. [CI de Factory](https://github.com/Wottan/software-factory-codex/actions/runs/46782273249)
- El [registro histórico RC1](factory-v2.1-rc1.md) documenta la migración selectiva desde `e205e159757b0b04983de026468a2e4ae6eea653`. El delta de ese commit a v2.1.0 abarca siete rutas de Factory: su README, cuatro documentos del release, `factory/VERSION` y `scripts/test_validate_factory.py`. Ninguna integra el tooling adoptado por Commerce.
- El [registro de V2](factory-v2.md) conserva la procedencia del snapshot original y la inicialización `1387d99`. Ese commit carece de `factory/VERSION`. La versión estable describe el tooling adoptado. Los metadatos de generación y las plantillas y el workflow de mantenimiento exclusivos de Factory quedan fuera de esta adopción selectiva.

## Inventario por archivo

Comparación de modo y blob Git entre Commerce en `4b3a9de` y Factory en `f241d097`. Los 26 archivos tienen modo `100644`. Coinciden 24 blobs y se conservan dos personalizaciones.

| Archivo | Blob Commerce | Blob Factory v2.1.0 |
| --- | --- | --- |
| `.agents/skills/architecture-design/SKILL.md` | `7f62ac42f835231ff9b438d1228d9ae6b39d9d86` | Igual |
| `.agents/skills/idea-to-prd/SKILL.md` | `79c47240a6f67168c4e6de15059edf8525825f15` | Igual |
| `.agents/skills/implement-feature/SKILL.md` | `26ff1d685329d8629d8644aef6921beb80c86e00` | Igual |
| `.agents/skills/quality-gates/SKILL.md` | `7ab76d2a4640f1054ec45621f3bb2133b6e29a55` | Igual |
| `.agents/skills/release-candidate/SKILL.md` | `adf646c2eef7a20dd81a18bd718202059f973321` | Igual |
| `.codex/agents/architect.toml` | `d99e6c4a56cc7e159188885b5950624418b50b6b` | Igual |
| `.codex/agents/backend.toml` | `3a498829839e5cc0dba52811ddc5eefe2c36196c` | Igual |
| `.codex/agents/database.toml` | `ab823428a886f28c222d29df259b8b5510b17f66` | Igual |
| `.codex/agents/devops.toml` | `e6b38f66d66069a540f367009747cc2dd7e8b93b` | Igual |
| `.codex/agents/frontend.toml` | `fa15a5ff9ffea3f0b751b2ec53fa5df4a12dd147` | Igual |
| `.codex/agents/product-analyst.toml` | `7f9c42737efb2d66004a01f6db0672b8b4a7195c` | Igual |
| `.codex/agents/qa.toml` | `a85651ce8becad8c29e438e8acf3fb19b10fef4b` | Igual |
| `.codex/agents/reviewer.toml` | `da1e21f867c469c8519879253a5d2dcfa3aac57e` | Igual |
| `.codex/agents/security.toml` | `4bf3227a7f6089e160b0c8d8ea21f75f11730e9b` | Igual |
| `.codex/config.toml` | `ecfba35388f051eb6352a0feaa630267be98438b` | Igual |
| `.gitattributes` | `bf99460c719cec0845b15e140d4d04e86791ea2a` | Igual |
| `.gitignore` | `f67c48a1e9f811c2c16ce814d7c5cfbd4f04da65` | Igual |
| `AGENTS.md` | `225ad38c9390b0e4cd5d5f5fcfde77e3694077ec` | `9a457bfb39d823ce57e9b8f96a105ab53d715236` |
| `factory/policies/agent-orchestration.md` | `50f95216896ef821234515d4ace53479168f5a40` | Igual |
| `factory/policies/coding-standards.md` | `ef05bb5a323384b9e20f0a49ed53f76312564eb0` | Igual |
| `factory/policies/definition-of-done.md` | `ca53f773803ec51eb8916bccee9d0e189ff026b1` | Igual |
| `factory/policies/security.md` | `0852f14809e82504265abbc0013761a62647a025` | `534216e2259cec1177bfc2609de37f5e1ed42d1a` |
| `factory/templates/story/checkpoint.md` | `34d6a88520bb1c683f5d667432aa93c0a17835ac` | Igual |
| `factory/templates/story/quality-gates.md` | `95095e7403f9331349e9ac2c9dcb11fee98cf056` | Igual |
| `factory/workflows/create-product.md` | `c40e44c6d06b5b3455f944e178b762cf47da6558` | Igual |
| `factory/workflows/enhance-product.md` | `c73354ad1ca4a3d965622978dccf238a00d14cde` | Igual |

- `AGENTS.md` conserva el aislamiento y las aprobaciones del producto, así como H-03, que asigna `enhance-product` a las nuevas funcionalidades y al mantenimiento de Commerce.
- `factory/policies/security.md` conserva la regla común sobre datos persistentes y los controles locales de CORS, sesión, dependencias, volúmenes y contenedores.

## Evidencia y decisión

| Control | Resultado |
| --- | --- |
| Procedencia, inventario y personalizaciones | **PASS**. Verificación de release, tag, CI de Factory y comparación por modo y blob. |
| Alcance y consistencia del delta | **PASS**. Cambios limitados a los dos documentos del candidato, enlaces locales comprobados y revisión de espacios con Git. |
| Revisión independiente | **PASS**. El revisor comprobó las 26 filas contra ambos árboles, la preservación de RC1 y el alcance del delta. Su observación sobre el carácter histórico del handoff y los gates quedó incorporada en el checkpoint. |
| Build, pruebas y revisión de US-004.1 | **PASS reutilizado**. El PR #5 sigue abierto en borrador, con CI verde en `4b3a9de`. La auditoría diferencial reportó GO técnico para merge sobre ese SHA, con 66 pruebas respaldadas por el registro del piloto. Código, fixture, pruebas, OpenAPI, dependencias y workflow conservan sus insumos. [Informe del piloto](https://github.com/Wottan/software-factory-codex/blob/f241d0970107b1da96cfe03ddec165818565f474/docs/tasks/factory-v2.1/piloto-commerce-saas.md) |
| Escaneos de dependencias e imágenes, OpenAPI y seguridad del producto | **PASS reutilizado** en el alcance histórico descrito por los [gates de US-004.1](../tasks/US-004/quality-gates.md). Se conservan los límites de exposición, digests y fecha de las bases. |
| Secretos en el delta documental | Revisión directa de los dos documentos. Gitleaks **NOT RUN** para el nuevo delta. El escaneo histórico corresponde al delta de auditoría de US-004.1. |
| CI del delta documental | **NOT RUN**. El delta sigue en el workspace. La CI remota verde corresponde al HEAD publicado. |

**GO técnico para publicar el delta documental**, sujeto a autorización humana para commit y push. La retención de auditoría y la recuperación administrativa siguen pendientes para producción. La reversión al binario anterior sobre V6 permanece sin validar.
