# Publicación del Release Candidate — US-004.2

Base autorizada `55fda6341a05d4eb35a681551c9a00d595683c69`, rama `feat/commerce-saas-us-004-2`. [Manifiesto](candidate.sha256) de 19 archivos, SHA-256 `05E0729D95390C618CB55078C8010877FFC2054213B35DCF2C67DF6F786C5233`.

## Inventario y exclusiones

El commit comprende los 19 archivos cubiertos por el manifiesto y cinco archivos documentales de seguimiento en este directorio: manifiesto, checkpoint, Quality Gates, handoff y registro de publicación. El manifiesto conserva el objeto que aprobó el usuario. El escaneo de publicación abarca los 24 archivos. `.harness-map.md`, logs, reportes XML, binarios, cachés y otros resultados de compilación quedan fuera del commit. Las huellas permiten contrastar la evidencia local con estos documentos.

## Verificación previa a publicación

- La base local y remota se verificó directamente contra GitHub. Se cotejaron los 19 hashes del manifiesto y los tres hashes de Architecture Gate.
- Los nueve criterios C2-01 a C2-09 y los seis controles AG-01 a AG-06 se cotejaron con los escenarios y salidas ejecutadas. Los cinco logs del [informe de Quality Gates](quality-gates.md) conservan sus huellas registradas. El JAR candidato y el JAR previo conservan las huellas del [handoff](release-candidate.md).
- POM, manifiesto y lockfile npm, Compose y workflow conservan los insumos del baseline. Se reutiliza la evaluación de OSV y Trivy documentada en [US-004.1](../US-004/quality-gates.md), limitada al grafo, digests, exposición y bases del 1 de diciembre de 2026. Los JSON originales de los escaneos históricos quedan respaldados por el registro anterior y sus huellas. Se verificó ese registro y sus insumos, sin rehash local de los JSON históricos. El análisis de Java mantiene los límites de aplicabilidad del informe y el de npm conserva la cobertura offline.
- Gitleaks 8.24.2 se aplica con redacción completa a los bytes del índice para los 24 archivos, incluidos todos los documentos de seguimiento. El diff Git y las rutas exactas se comprueban antes del commit.

## Huellas de reportes XML locales

| Archivo en `frontend/test-results` | SHA-256 |
| --- | --- |
| `vitest.xml` | `5054C10FD4529D108414F74A262B2CA1618A31D618C419E6402F0405A1D59B10` |
| `playwright.xml` | `E3B1B99D31D50548ED7304D66ABB0E07CD81330BECE25DE1C31530F953662BD6` |
| `e2e-auth.xml` | `E5F72490B16684FB54F1165538B04AA0848D8D692B824A1C674483BE18E80D55` |
| `e2e-rollback.xml` | `1C1C6285BE93A21E5E3ED96D8CB08C7407F8FF6100BAD175AF02969A2E6ADA00` |

El SHA publicado y la ejecución de CI se vinculan en el PR borrador. El gate de integración queda reservado a la auditoría independiente.

## Resultado del candidato publicado

[PR #6 en borrador](https://github.com/Wottan/commerce-saas/pull/6), HEAD `0a310dd2461b9f2cb858a090e2a49f4ef4fa3f0c`, árbol `fb90315c1339ee04c434126c6a7f674dbfc39e62`. [CI #46916262232](https://github.com/Wottan/commerce-saas/actions/runs/46916262232) concluyó en `success` sobre ese HEAD. El artefacto `bootstrap-test-reports` tiene ID `15622704961` y digest `sha256:6c96924fe7b8be12b0946346f552adf608fe50168e1d9e513469cbfc8e5f713e`. Gitleaks 8.24.2 registró cero hallazgos sobre los 24 archivos publicados.

AG-06 se ejecutó localmente con el JAR anterior y el perfil de reversión. El workflow del PR ejecutó la regresión de navegador del candidato y no habilitó ese perfil. La deprecación de Node.js 20 observada en acciones heredadas queda registrada para mantenimiento futuro del workflow. La auditoría posterior emitió NO-GO temporal para merge sobre este SHA. Las correcciones locales se documentan en el [handoff de auditoría](audit-pr6.md).
