# Checkpoint — US-004.3

| Campo | Registro |
| --- | --- |
| Workflow | `factory/workflows/enhance-product.md`, nivel 2 con Architecture Gate y revisión independiente. |
| Fase y condición | `TECHNICAL_DESIGN / AWAITING_APPROVAL` |
| Rama y base | `feat/commerce-saas-us-004-3` a `fb48c00b0cb5673e4a93a49def8ec3dc832cfe25`, árbol `840dff828f1e5bc7b30937fa00eed1ff2a2d568b`. Verificados en Git local. |
| Factory | El tag local estable `v2.1.0` resolvió a `f241d0970107b1da96cfe03ddec165818565f474`. |
| Dependencias | Roles V6 y cajas V7 integrados en la base. Evidencia de CI y procedencia anterior preservada en el respaldo. |
| Paquete sujeto a aprobación | [Manifest de diseño](design.sha256), SHA-256 `674314760F2E51B1565D9310465139CC067F1B74B42EC68E19DFF43BC52F3A7A`. |
| Evidencia actual | Arquitectura, Seguridad y QA independientes verificaron los ocho insumos y dieron GO para solicitar aprobación humana. Swagger Parser validó ambos contratos. [Quality Gates](quality-gates.md) |

## Recuperación

El índice estaba vacío de cambios. El delta inicial incluía un archivo versionado modificado (`openapi-us-004-2.yaml)) y ocho archivos sin seguimiento: `.harness-map.md`, tres artefactos de arquitectura POS (diseño, V8 y OpenAPI), la historia US-004.3, su checkpoint, Quality Gates y propuesta de Spike. El inventario de respaldo agrega la definición US-004 previa a la redefinición. Se copiaron los diez archivos y se cotejaron los SHA-256 antes de editar y al cerrar la recuperación. Los documentos históricos se conservan en sus rutas relativas para mantener su estructura original. Cualquier referencia externa del archivo histórico pertenece a ese contexto. [Respaldo y manifiesto](design-superseded/SHA256SUMS)

La alternativa para terminales gestionadas queda sustituida. El NO-GO y las revisiones previas permanecen como evidencia histórica en la [copia de Quality Gates](design-superseded/docs/tasks/US-004.3/quality-gates.md) y el [checkpoint anterior](design-superseded/docs/tasks/US-004.3/checkpoint.md). Sus huellas no acreditan el diseño POS web.

## Decisiones y autorizaciones

| Acción | Decisión, fuente y validez |
| --- | --- |
| Recuperación, respaldo y reemplazo del diseño | Autorizado por la solicitud humana «US-004.3 — Cambio de decisión de producto: POS web/PWA». Completado para los documentos y evidencias locales. |
| Functional Gate | Aprobación expresa en esa solicitud para unicidad global de instalación, múltiples perfiles por computadora, alta/autorización explícitas y preparación futura offline. Vigente para el delta de [US-004](../US-004.md) y [criterios US-004.3](../US-004.3.md). |
| Architecture Gate | Pendiente de decisión humana sobre el manifiesto vigente. La decisión anterior se refiere al diseño sustituido. |
| Spike e implementación | El usuario autorizó proponer el Spike y actualizar el diseño. Ejecución, código productivo, dependencias, migraciones e infraestructura quedan fuera de este turno. |
| Acciones de integración | Commit, push, PR, merge y despliegue carecen de autorización para este turno. |

## Próxima acción

Esperar el nuevo Architecture Gate sobre `design.sha256`. Una aprobación técnica del diseño se registra con su huella y acción. La ejecución del Spike y la implementación requieren sus propias autorizaciones. US-004.4 decidirá vigencia de permisos offline y revocación durante desconexión.

