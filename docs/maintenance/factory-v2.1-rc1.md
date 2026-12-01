# Adopción piloto de Software Factory 2.1.0-rc.1

- Fuente: Wottan/software-factory-codex, rama feature/factory-v2.1, PR #4 en borrador.
- Commit fuente: e205e159757b0b04983de026468a2e4ae6eea653
- Base Factory v2.0.0: 4da6b5bf2bd198d19109438938b0b7032f06c455
- Base Commerce SaaS: 18c7f945ebb53c65ecb684bae45ba80fa890639d
- Procedencia: candidato RC de desarrollo obtenido del árbol Git del commit fuente.
- Metadatos de generación: Commerce SaaS no incluyó factory/VERSION. Ver factory-v2.md.

## Archivos del piloto

AGENTS.md integra el registro de aprobaciones y la recuperación desde checkpoint, con las reglas de Commerce SaaS. factory/policies/security.md integra la regla RC de datos persistentes y conserva el resto de la política de Commerce. Los siguientes archivos se incorporan desde el commit RC.

- `factory/policies/agent-orchestration.md` | RC Git blob `50f95216896ef821234515d4ace53479168f5a40`
- `factory/policies/definition-of-done.md` | RC Git blob `ca53f773803ec51eb8916bccee9d0e189ff026b1`
- `factory/templates/story/checkpoint.md` | RC Git blob `34d6a88520bb1c683f5d667432aa93c0a17835ac`
- `factory/templates/story/quality-gates.md` | RC Git blob `95095e7403f9331349e9ac2c9dcb11fee98cf056`
- `factory/workflows/create-product.md` | RC Git blob `c40e44c6d06b5b3455f944e178b762cf47da6558`
- `factory/workflows/enhance-product.md` | RC Git blob `c73354ad1ca4a3d965622978dccf238a00d14cde`
