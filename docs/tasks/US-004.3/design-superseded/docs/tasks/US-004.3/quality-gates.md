# Quality Gates — US-004.3

Nivel 2 para la historia, con revisión de seguridad en el Architecture Gate. Nivel 3 antes de proponer integración. Baseline `fb48c00b0cb5673e4a93a49def8ec3dc832cfe25`, rama `feat/commerce-saas-us-004-3`.

El primer bloque conserva los controles del diseño inicial. Sus resultados de revisión quedan asociados a las huellas históricas del checkpoint. La auditoría posterior estableció NO-GO temporal para implementación. La evidencia del delta corregido se registra por separado.

| Control | Estado de diseño | Evidencia y alcance |
| --- | --- | --- |
| Procedencia y baseline | PASS | V2.1.0 resuelve al commit `f241d097`. Git local y GitHub confirmaron base, árbol, integración del PR #6 y CI exitosa en el SHA exacto. |
| Alcance funcional | PASS | C3-01 a C3-10 trazados a US-004 aprobada. La plataforma de enrolamiento se evalúa como medio para conservar la identidad del dispositivo. |
| Pruebas ejecutables del incremento | NOT RUN | Pendientes de implementación. La CI anterior corresponde a US-004.2. |
| Migración y RLS ejecutables | NOT RUN | Pendientes de V8 y de verificar arranque limpio, upgrade desde V7, privilegios reales, contexto y bloqueos. |
| Build, E2E, CI, dependencias e imágenes | NOT RUN | Pendientes del candidato implementado. |
| OIDC negativo del incremento | NOT APPLICABLE | Se reutiliza el BFF de personas. El plan incluye regresión OIDC y rechazo de credenciales de dispositivo inválidas. |
| GitHub Actions | NOT APPLICABLE | Delta de diseño documental sin cambios de workflow. |
| OpenAPI | PASS | Swagger Parser 2.1.27, exit 0, seis rutas, ocho operaciones y cero diagnósticos. |
| Seguridad de diseño | PASS | Revisión independiente del diseño `808029FD` y el OpenAPI final. Se incorporaron correcciones de bytes de firma, frescura del catálogo, orden de bloqueos, privacidad del conflicto, consumo y reintentos. El delta final de redacción explicita el 404 de elegibilidad y el 409 aditivo de caja conforme al contrato. Criptografía, RLS y concurrencia requieren evidencia ejecutable posterior. |
| Revisión final independiente | PASS | Trazabilidad de C3-01 a C3-10 y coherencia entre alcance, contrato, migración y pruebas previstas. GO para solicitar aprobación de diseño. |
| Secretos y espacios | PASS | Gitleaks 8.24.2 con redacción completa en los cinco documentos, cero hallazgos. Comprobación explícita de archivos nuevos y delta sin diagnósticos. |

## Pruebas de riesgo antes del candidato

| Riesgo | Verificación requerida |
| --- | --- |
| Una clave se presenta como otro dispositivo | Fixture de emisor de confianza y cliente sintético. Clave no vinculada, certificado inválido o vencido, identificador distinto de la prueba, prueba alterada, reto vencido y replay, cambio de clave para el mismo dispositivo y recuperación tras reinstalación. |
| Unicidad revela titularidad | Dos conexiones PostgreSQL y dos empresas sobre el mismo dispositivo. Un registro vigente y un único evento de alta. Comparar códigos y cargas de conflictos, consultas directas y ausencia de datos ajenos. |
| Carrera entre autorización y baja de caja | Dos órdenes de commit con bloqueos reales. Comprobar también reasignación a la caja objetivo, vínculo pendiente y actualización posterior. Verificar que V7 conserva semántica de precondiciones y auditoría. |
| Revocación o traslado pierde su efecto | Verificar custodia de origen y destino, reautorización explícita tras nuevo registro, prueba previa o credencial retirada y consulta conectada posterior. Probar pérdida concurrente de asignación, membresía e identidad global. |
| Acceso directo o cruce de contexto | RLS, claves foráneas compuestas, SET ROLE, funciones internas, reutilización tras commit y rollback, actor de auditoría y visibilidad de la proyección de operador. |
| Falta de atribución o fuga de secretos | Fallo de auditoría inyectado, ausencia de eventos duplicados, pruebas de registros HTTP, aplicación y base sobre fixtures de credenciales y retos sintéticos. |

## Corrección documental del Architecture Gate

| Hallazgo | Cobertura de la propuesta | Evidencia pendiente |
| --- | --- | --- |
| AG3-01 | [Decisión de Producto, alternativas de costo y Spike](profile-spike.md). | NOT RUN. Aprobación de Producto, presupuesto y soporte. Confirmar atestación de la clave exacta en hardware real, licencias locales y operación. |
| AG3-02 | [Diseño de confianza](../../architecture/us-004-3.md). Formatos, anclajes, agente y límites Java/SQL. | NOT RUN. Vectores de codificación y firma, pruebas de límites de confianza y validación del canal en equipos de referencia. |
| AG3-03 | Generaciones V6/V7, sesión y representación con vigencia. | NOT RUN. Pérdida y recuperación por ámbito, expiración, cambio de catálogo y coherencia de bytes con ETag. |
| AG3-04 | Intención y reto ligados a ciclo de vida y ámbito desde emisión. | NOT RUN. Reintento después de revocación, consumo concurrente, purga y nueva intención explícita. |
| AG3-05 | Orden global y de tenant y revalidación tras bloqueo. | NOT RUN. Carreras de importación, revocación, rotación, alta entre empresas y baja de caja con conexiones reales. |
| AG3-06 | [Matriz V8](../../architecture/us-004-3-v8.md) y [OpenAPI de cajas](../../architecture/openapi-us-004-2.yaml), `P2028` → HTTP 409. | NOT RUN. ACL, RLS, V8 transaccional, regresión y binario exacto anterior sobre V8 con datos. |
| AG3-07 | Trazabilidad de C3-01 a C3-10 y huellas en [checkpoint](checkpoint.md). | Aprobación humana del perfil, del Spike y del diseño corregido. |
