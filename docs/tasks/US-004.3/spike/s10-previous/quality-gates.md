# Quality Gates — Segundo Architecture Gate US-004.3

**Dictamen: NO-GO temporal para implementación completa.** Las correcciones documentales están conformes. S-10 sigue sin acreditar el contexto de una PWA instalada.

Nivel 2 de historia. El gate actual cubre diseño y Spike. Nivel 3 queda para un candidato implementado. Base `fb48c00b0cb5673e4a93a49def8ec3dc832cfe25`. [Primer gate web](gate-web-initial/quality-gates.md) · [Gate del diseño sustituido](design-superseded/docs/tasks/US-004.3/quality-gates.md)

| Control | Estado | Evidencia y alcance |
| --- | --- | --- |
| Integridad PWA-01 | PASS | Git blob baseline 4143 bytes SHA-256 74ad28c4… y archivo local 4241 bytes SHA-256 3464a9d1…. Reconstrucción exacta mediante los dos cambios funcionales históricos. Se incluye requirements.md con la misma huella local. |
| Histórico y exclusiones PWA-06 | PASS | 8/8 insumos del gate web y 10/10 copias históricas verificados. La décima copia del respaldo gestionado está en almacenamiento privado ignorado. `git check-ignore` y `git ls-files` confirman exclusión de mapas. |
| Contratos HTTP | PASS | Swagger Parser 2.1.27 y comprobación estricta de claves YAML duplicadas, con POS 6 rutas y 8 operaciones, cajas 4 rutas y 6 operaciones, cero diagnósticos. |
| Inventario exacto | PASS | [Manifiesto](design.sha256) con 41/41 huellas, SHA-256 70C4835229BCF32AEF1BD620D03B5CF37A96148B644329F5B8A25143B73EA38A. Los 44 archivos del inventario local, incluidos los tres registros de gobierno, tienen el mismo hash Git con y sin filtro. `git diff --check` sin diagnósticos. |
| Arquitectura independiente | PASS | Cotejó 41/41 entradas y verificó la nueva fila V3 contra restauración de sesión por save atrasado, las reglas de alta equivalente, el contrato GET, las reservas y la auditoría. GO documental, NO-GO de implementación completa por S-10 y aprobación pendiente. |
| Seguridad independiente | PASS | Cotejó 41/41 entradas, huella de requirements.md, exclusión de mapas y ámbito del fixture. Confirmó correcciones de sesión y GET, sin hallazgos altos o críticos ni excepciones. |
| QA independiente | PASS | Cotejó 41/41 entradas, 41/41 filtros, 8/8 huellas del Spike y trazó S-01 a S-10 a la evidencia. GO técnico para viabilidad web en el entorno probado, NO-GO completo por S-10 no acreditado. |
| Gitleaks local complementario | PASS | Gitleaks 8.30.1, `dir --redact=100` en docs, salida 0 y cero hallazgos. El control de versión prescrita 8.24.2 e historial Git queda NOT RUN para el futuro candidato. |
| Implementación POS, migración V8, aplicación y regresión JDBC | NOT RUN | Los E2E, cambios productivos, V8, ACL/RLS y pruebas reales de concurrencia permanecen para un candidato implementado. |
| Dependencias, imágenes y CI | NOT RUN | El Spike usa herramientas instaladas e infraestructura efímera propia. Los controles de candidato productivo quedan pendientes. |

## Verificación focalizada

| Control | Corrección de diseño | Evidencia a exigir durante implementación |
| --- | --- | --- |
| PWA-02 | RETIRED y OTHER permiten el mismo ámbito, TRANSFER solo otro ámbito con ADMIN, y pérdida, compromiso o reemplazo cierran la instalación. Intenciones equivalentes pueden converger en un ID. | Matriz de motivos y roles. Barreras con dos destinos, dos intenciones equivalentes en mismo ámbito, claves/generaciones divergentes, replay, 0→1 inicial y conflicto uniforme entre empresas. |
| PWA-04 | Sesión V3 bloqueada por fila padre y validada por titular, ID y expiraciones. Reemplazo de fila evita que un save atrasado restituya el ID anterior. Spring Session JDBC queda fuera de la transacción POS. | Logout primero y POS primero, refresh, expiración tras esperar, titular inválido, cambio por reautenticación y save atrasado tras DELETE. Demostrar con transacciones JDBC reales y sin esperas circulares. Regresión login/logout OIDC. |
| PWA-05 | ETag de configuración con If-Match fuerte, If-None-Match débil, autorización previa y 304 sin cuerpo. CHECK acredita elegibilidad con prueba fresca. | GET mediante Spring MVC con comodín, lista, débil, malformado, cabeceras combinadas, expiración y pérdida de permiso antes de 304. Verificar 200/304, no-store, ETag estable de historial y CHECK 204/404. |
| Concurrencia y auditoría | Dominio de advisory locks POS separado del bigint V6/V7. Índice único de reserva sin reclamar una huella anterior. CAS local de la candidata y evento único por revisión. | Alta y rotación en instalaciones distintas por la misma huella, commit y rollback del ganador, verificación posterior de plazos, unicidad de auditoría y rollback completo. Probar también las carreras con baja de caja V7. |

[Integridad, reconstrucción e inventario](second-gate-integrity.md)

## Evidencia del Spike

Ejecución final `node docs/tasks/US-004.3/spike/run.mjs --pwa`, salida 1. Windows 11 25H2 26200.9974, Chrome 158.0.8127.89, Temurin 21.0.11, Node 24.21.0 y Playwright 1.65.1. Se usaron perfiles persistentes sintéticos de Chrome headless para S-01 a S-09 y un perfil separado con Chrome visible para instalar la PWA. [Procedimiento](spike/README.md) · [Registro final](spike/evidence.txt) · [Iteraciones previas](spike/initial-runs.txt)

| Criterio | Estado | Evidencia |
| --- | --- | --- |
| S-01 | PASS | P-256, rechazo de exportación privada y SEC1 de pública. |
| S-02 | PASS | UUID y CryptoKey recuperados desde IndexedDB. |
| S-03 | PASS | Firma Web Crypto P1363 verificada en Java 21 sobre el formato de reto del diseño. |
| S-04 | PASS | Proceso de perfil cerrado y reabierto con la misma instalación y firma fresca. |
| S-05 | PASS | Dos pestañas inicializan y recuperan una única pareja persistida. |
| S-06 | PASS | Dos perfiles registran UUID y claves independientes. |
| S-07 | PASS | Rechazo de reto alterado, expirado y reutilizado por el verificador sintético. |
| S-08 | PASS | Pérdida acotada de IndexedDB del fixture y alta de identidad nueva sin permiso heredado. |
| S-09 | PASS | Rotación de candidata única, respuesta descartada, reinicio y promoción concurrente comparando la generación predecesora. |
| S-10 | FAIL | Chrome confirmó instalación, lanzamiento, conexión al target y desinstalación. La evaluación del target falló en PWA_TARGET_STATE antes de observar IndexedDB o firma. Tampoco se pudo usar la navegación acotada al target. |

La huella SHA-256 del [registro final](spike/evidence.txt) es `266738F32AE182ABAD97E0EC8E9EFCF7C1CDECD19EED1BCF6F5D231B0A69B73D`. El [manifiesto del Spike](spike/SHA256SUMS) coteja 8/8 archivos, con SHA-256 `286DAD00D00B950F81673C282861A18EC23101A3F446735AE03FFF2C3426DEE0`. Las pruebas respaldan la persistencia web bajo el perfil ensayado. El fallo de instrumentación impide acreditar almacenamiento compartido en modo instalado y no permite atribuir una incompatibilidad a IndexedDB.
