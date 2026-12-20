# US-004.3 - Consolidacion final de controles

| Control | Resultado |
| --- | --- |
| Backend unitario | PASS - 35 |
| Backend integracion acumulado | PASS - 43 |
| Vitest | PASS - 19 |
| Bootstrap | PASS - 1 |
| E2E Auth/POS | PASS - 8 |
| Identidad POS | PASS - 1 |
| E2E binario anterior | PASS - 3 |
| AG-06 rollback | PASS |
| Matriz permisos POS | PASS |
| npm audit | PASS - 0 vulnerabilidades |
| Gitleaks candidato anterior | PASS |
| Gitleaks delta definitivo | PENDING |
| OSV y Trivy | Riesgos residuales aceptados localmente |
| Integridad JAR | PASS |
| Git diff check | PASS |
| Auditoria candidato anterior | Realizada |
| Revision diferencial definitiva | PENDING |
| CI remota | NOT RUN |

Total: 110 pruebas exitosas acumuladas.

La primera ejecucion de la matriz POS fallo por el fixture.
La segunda ejecucion paso sin cambios productivos.

Evidencias:
- pos-role-matrix-20261219-184121.log
- pos-role-matrix-fix-20261219-184345.log
- npm-audit-20261219-183549.json

El contenido siguiente es historico.

---

# Quality Gates - US-004.3

## Validacion local nivel 3 - 2026-12-19

Estado: VALIDATION / ACTIVE.
Candidato local preparado para auditoria final.
Publicacion, integracion y despliegue no autorizados.

| Control | Resultado | Evidencia |
| --- | --- | --- |
| Architecture Gate y Spike | PASS historico | Manifiesto de diseno y evidencia S-01 a S-10 preservados |
| Backend unitario | PASS | 35 pruebas |
| Backend integracion | PASS | 42 pruebas sobre PostgreSQL 16.16 |
| Frontend build | PASS | Evidencia 2026-12-17, insumos sin cambios esperados |
| Vitest | PASS | 19 pruebas previas, sujetas a cotejo de insumos |
| Bootstrap | PASS | bootstrap-docker-update-20261219-180058.log |
| OIDC, Tenancy, cajas y POS | PASS | 8 E2E sobre imagenes actualizadas |
| Identidad POS Web Crypto | PASS | pos-identity-20261217-200551.xml |
| Binario anterior | PASS | 3 E2E |
| Rollback AG-06 | PASS | V8 y huellas de filas preservados |
| Maven verify diferencial | PASS | maven-verify-docker-update-20261219-175658.log |
| OSV Java | Riesgos tratados localmente | 5 hallazgos, ver security-closure.md |
| Trivy Docker | Riesgos tratados localmente | 37 hallazgos, ver security-closure.md |
| Govulncheck gosu | PASS en alcance analizado | 0 vulnerabilidades a nivel de simbolos |
| Controles compensatorios | Cotejados para alcance local | Loopback, aislamiento, datos sinteticos, digests fijos y ausencia de servicios activos al finalizar |
| Aceptacion residual | APROBADA | Ivan Suchan, 2026-12-19, vence 2027-01-18 |
| Gitleaks snapshot definitivo | NOT RUN | Pendiente de empaquetado |
| Contratos y revisiones historicas | PASS historico | Confirmar aplicabilidad al candidato exacto |
| Auditoria final del candidato | NOT RUN | Pendiente de revision del paquete |
| CI remota candidato | NOT RUN | Publicacion no autorizada |

JAR candidato SHA-256:
5EF87D48449064585005BDC80EBDFA6EB975A3CF8C69CE6DC3478BBD72DD364C

Registro de seguridad: [security-closure.md](security-closure.md).

Los resultados historicos siguientes se conservan como evidencia del
Architecture Gate. No representan el estado actual de implementacion.

---

## Registro historico preservado

# Quality Gates — US-004.3, cierre focalizado de S-10

**Dictamen: GO técnico para someter el paquete al Architecture Gate humano.** S-10 acreditó el contexto de la PWA instalada en la plataforma ensayada. La implementación permanece pendiente de aprobación. [Dictamen previo y evidencia histórica](spike/s10-previous/quality-gates.md)

Nivel 2 de historia. El gate actual cubre diseño y Spike. Nivel 3 queda para un candidato implementado. Base `fb48c00b0cb5673e4a93a49def8ec3dc832cfe25`. [Primer gate web](gate-web-initial/quality-gates.md) · [Gate del diseño sustituido](design-superseded/docs/tasks/US-004.3/quality-gates.md)

| Control | Estado | Evidencia y alcance |
| --- | --- | --- |
| Integridad PWA-01 | PASS | Git blob baseline 4143 bytes SHA-256 74ad28c4… y archivo local 4241 bytes SHA-256 3464a9d1…. Reconstrucción exacta mediante los dos cambios funcionales históricos. Se incluye requirements.md con la misma huella local. |
| Histórico y exclusiones PWA-06 | PASS | 8/8 insumos del gate web y 10/10 copias históricas verificados. La décima copia del respaldo gestionado está en almacenamiento privado ignorado. `git check-ignore` y `git ls-files` confirman exclusión de mapas. |
| Contratos HTTP | PASS | Swagger Parser 2.1.27 y comprobación estricta de claves YAML duplicadas, con POS 6 rutas y 8 operaciones, cajas 4 rutas y 6 operaciones, cero diagnósticos. |
| Inventario exacto | PASS | [Manifiesto](design.sha256) con 48/48 huellas, SHA-256 AA30EF7D32B5EE77C94D8655DD200EF9BB6D957E5B2554620304F9CAD081B232. Los 51 archivos del inventario local, incluidos los tres registros de gobierno, tienen el mismo hash Git con y sin filtro. `git diff --check` sin diagnósticos. |
| Arquitectura independiente previa | PASS | Cotejó 41/41 entradas y verificó la nueva fila V3 contra restauración de sesión por save atrasado, las reglas de alta equivalente, el contrato GET, las reservas y la auditoría. GO documental para el diseño anterior preservado. El bloqueo por S-10 se verifica en este cierre. |
| Seguridad independiente previa | PASS | Cotejó 41/41 entradas, huella de requirements.md, exclusión de mapas y ámbito del fixture. Confirmó correcciones de sesión y GET, sin hallazgos altos o críticos ni excepciones. |
| QA independiente focalizado | PASS | Cotejó el paquete final 48/48, los registros FAIL y PASS, los manifiestos Spike 11/11 y previo 8/8, y confirmó las aserciones de instalación, standalone, persistencia, firma, reinicio y limpieza. node --check y git diff --check con salida 0. |
| Gitleaks local complementario previo | PASS | Sobre el paquete anterior, Gitleaks 8.30.1, `dir --redact=100` en docs, salida 0 y cero hallazgos. El control de versión prescrita 8.24.2 e historial Git queda NOT RUN para el futuro candidato. |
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

| Criterios | Estado | Evidencia |
| --- | --- | --- |
| S-01 a S-09 | PASS preservado | Los ocho archivos del Spike anterior siguen intactos y se verificaron por SHA-256. El runner focal usa los mismos insumos compartidos y no repite la suite. [Registro original](spike/evidence.txt) |
| S-10 | PASS | Chrome 158.0.8127.89 visible, Windows 11 build 26200, Temurin 21.0.11 y Node 24.21.0. Salida 0. Standalone, misma identidad IndexedDB y firma Java antes y después del reinicio completo y relanzamiento de la PWA. Desinstalación y limpieza acotada confirmadas. [Diagnóstico y procedimiento](spike/s10-validation.md) · [Registro PASS](spike/s10-evidence.txt) |

El registro nuevo tiene SHA-256 `3F895B59F990F5F426D8DE5F13B8F1FB5BC2D5BCB15737AB89F7A063B6A345E8`. El manifiesto Spike actual verifica 11/11 archivos y tiene SHA-256 `1A2F622491BDB111DE7611D69546C1766CE0CE1DC4DCE1E8EA319CB3C3D8C31B`. La evidencia histórica FAIL se conserva byte por byte y no cambia de estado. Las pruebas productivas JDBC, ACL/RLS, V8 y otros navegadores permanecen fuera del cierre focalizado.
