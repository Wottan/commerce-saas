# Quality Gates — US-004.3 POS web/PWA

Nivel 2 de historia con Architecture Gate, revisión de seguridad y QA. Nivel 3 para un futuro candidato implementado. La base es `fb48c00b0cb5673e4a93a49def8ec3dc832cfe25`. Las tres revisiones independientes cotejaron 8/8 insumos de [design.sha256](design.sha256), cuyo SHA-256 es `674314760F2E51B1565D9310465139CC067F1B74B42EC68E19DFF43BC52F3A7A`. El GO de revisión permite solicitar aprobación humana de diseño.

| Control | Estado | Evidencia y alcance |
| --- | --- | --- |
| Baseline y respaldo | PASS | Git local verificó rama, HEAD y árbol. Tag local de Factory resolvió al commit esperado. Cotejo SHA-256 de 10/10 copias del [diseño sustituido](design-superseded/SHA256SUMS). |
| Alcance y trazabilidad | PASS | Decisión funcional humana y trazabilidad C3-01 a C3-10 con US-004. |
| OpenAPI POS y cajas | PASS | Swagger Parser local 2.1.27 y detección estricta de claves YAML duplicadas. Salida 0. POS 6 rutas/8 operaciones y cajas 4 rutas/6 operaciones. Diagnósticos vacíos para ambos. |
| Arquitectura independiente | PASS | Validó AG3-01 a AG3-07 y constató corrección de FK circular diferida, ETag histórico estable, cierre por pérdida/compromiso/reemplazo y candidata IndexedDB exclusiva. |
| Seguridad independiente | PASS | Confirmó cierre de dos hallazgos medios del borrador sobre filtración por ETag histórico y recuperación de una clave comprometida. Revisó límites Web Crypto, sesión/CSRF, replay, aislamiento, ACL y redacción. Sin hallazgos altos o críticos ni excepciones. |
| QA independiente | PASS | Revisó criterios, ambos contratos y Spike. Confirmó testabilidad y trazabilidad. Identificó escenarios de rotación concurrente y barreras reproducibles para pruebas posteriores. |
| Escaneo local complementario | PASS | Gitleaks instalado 8.30.1 en modo `dir --redact=100` sobre `docs` (incluye copia histórica) y `.harness-map.md`, salida 0, cero hallazgos. |
| Gitleaks 8.24.2 e historial Git | NOT RUN | El escaneo de diseño usó la versión local 8.30.1 en modo de árbol. Ejecutar el control prescrito sobre el futuro candidato e historial pertinente. |
| Espacios e inventario | PASS | `git diff --check` y verificación de espacios de los documentos activos nuevos. El respaldo preserva bytes originales. Delta limitado a documentos y evidencias, más el mapa local preexistente. |
| Spike web | NOT RUN | Propuesto en [profile-spike.md](profile-spike.md). Espera decisión explícita. Compatibilidad real de persistencia y firma pendiente. |
| Migración, ACL/RLS, carreras, navegador y aplicación | NOT RUN | Pendientes de implementación aprobada. La evidencia del baseline de US-004.2 es histórica. |
| CI, build, dependencias e imágenes | NOT RUN | Pendientes del candidato implementado. Workflow e infraestructura fuera del delta. |

## Revisión de AG3-01 a AG3-07

| Hallazgo | Resolución documental | Evidencia ejecutable futura |
| --- | --- | --- |
| AG3-01 | Decisión humana POS web/PWA y [Spike de persistencia](profile-spike.md) sustituyen perfil gestionado. | Reinicio real, dos perfiles, borrado acotado y plataforma soportada. |
| AG3-02 | [Protocolo POS](../../architecture/us-004-3.md) documenta Contexto HTTPS, SEC1/P1363, bytes canónicos, firma de reto y límites de Web Crypto. | Vectores cruzados Java/navegador, validación de punto y tamaños, sustitución de parámetros, CSRF, Origin y redacción. |
| AG3-03 | Épocas V6, sesión V3, vista por rol y ETag fuerte. Expediente histórico congela generaciones. | Logout, expiración, renovación, pérdida y recuperación de permisos, revocación de asignación y ETag de origen estable ante cambios en destino. |
| AG3-04 | Intención creada por servidor, expiración fija, retos de un uso y generaciones. | Replay con dos conexiones, intención consumida o purgada, estado obsoleto, recuperación idempotente con reto nuevo y fallo de auditoría. |
| AG3-05 | Mutex de instalación seguido de empresa, relectura y pruebas de rotación con candidata persistida. | Barreras deterministas en ambos órdenes de autorización/reasignación versus baja, revocación versus CHECK/alta y pérdida de permiso versus mutación. Dos pestañas, interrupción y promoción recuperable de la clave candidata. |
| AG3-06 | [V8](../../architecture/us-004-3-v8.md) y guardia `P2028` → 409. Semántica V7 preservada y compatibilidad anterior documentada. | Arranque limpio y upgrade desde V7 con datos, rollback transaccional de V8, ACL y RLS usando cuentas reales y prueba del binario exacto anterior con datos POS. |
| AG3-07 | Criterios de aceptación, respaldo, huellas y revisiones independientes actuales. | Aprobación humana del diseño y decisiones separadas de ejecución del Spike e implementación. |

## Regresiones y límites que debe cubrir el candidato

- Conservar salud, OIDC, revocación de sesión, permisos V6 y caja V7. Validar precedencia de autorización y precondiciones. Inducir fallo de auditoría y comprobar rollback de estado y consumo.
- Comparar conflictos sin titularidad entre dos empresas. Comprobar alcance RLS/FK, SET ROLE, acceso de funciones internas y reutilización de conexión del pool tras commit o rollback.
- Verificar CHECK 204 y 404 uniforme, proyección de operador, ausencia de caché y de material sensible en logs, y eficacia de rotar o revocar ante la siguiente decisión conectada.
- La capacidad de firmar desde XSS, perfiles copiables y compromiso del navegador queda documentada como riesgo residual. La aprobación de este diseño no representa una prueba de custodia por hardware.

