# Handoff local de auditoría — PR #6

Delta autorizado por H2-01 a H2-06. Candidato auditado `0a310dd2461b9f2cb858a090e2a49f4ef4fa3f0c`, árbol `fb90315c1339ee04c434126c6a7f674dbfc39e62`, base de la historia `55fda6341a05d4eb35a681551c9a00d595683c69`. El [inventario del delta](audit-pr6.sha256) se calcula contra el candidato auditado. El [manifiesto de publicación](candidate.sha256) conserva su huella histórica.

| Hallazgo | Delta y evidencia |
| --- | --- |
| H2-01 | OpenAPI 0.1.1 documenta las dos cabeceras opcionales de GET individual, comparación fuerte y débil, precedencia de autorización y respuestas 304 y 412 sin cuerpo con `Cache-Control: no-store` y ETag cuando corresponde. Swagger Parser 2.1.27, exit 0, cuatro rutas y cero diagnósticos. MockMvc y Playwright del candidato publicado ya ejecutaron los casos de comportamiento. OpenAPI 0.1.0 se verificó desde el commit auditado, SHA-256 `7367A4D54BC679AB04C5DAD60A3397ADFC3C04B5ACDDF564ECC39C5D6E346F52`. |
| H2-02 | `cashRegisterFunctionsKeepTenantBoundariesForSharedAdministrator` valida aislamiento incluso con ADMIN en las dos empresas, cruces de contexto y recursos, y precedencia de autorización. `cashRegisterAuditDeniesRewriteAndEnforcesAuthorizationPrecedence` comprueba denegación real de UPDATE y DELETE de auditoría como app, operador, lector y escritor internos. Comprueba TRUNCATE mediante `has_table_privilege` con esas identidades, sin emitir la sentencia. |
| H2-03 | `cashRegisterConcurrentRenamesConfirmOneChangeOnSharedRevision` usa dos conexiones. Observa la espera en el mutex de la segunda, verifica una revisión confirmada, SQLSTATE `P2023` para la otra y un único evento adicional. |
| H2-04 | `cashRegisterPaginationUsesScopedIndexesAndBreaksAuditTimestampTies` ejecutó `EXPLAIN (ANALYZE, BUFFERS)` bajo lector y RLS. Se sembraron 12.000 cajas, 14.400 eventos, 20 % de bajas y un reparto 4.000/8.000 entre dos empresas y tres sucursales. Se observaron `cash_register_active_page` y `cash_register_audit_page` con 51 filas en cada plan. La llamada real valida paginación, empate temporal y aislamiento al reutilizar el cursor. |
| H2-05 | AG-06 se mantiene como PASS local. El JAR anterior se ejecutó sobre V7 y conservó los digests de una caja y tres eventos. La CI #46916262232 probó el candidato, sin habilitar el perfil de reversión. |
| H2-06 | Checkpoint, Quality Gates y acta de publicación separan la CI del SHA auditado y la validación local. La deprecación de Node.js 20 en acciones heredadas queda como mantenimiento futuro. |

Los planes observados corresponden a consultas directas representativas bajo RLS en PostgreSQL 16.16. La prueba afirma alcance y semántica de paginación. Los nodos elegidos se inspeccionan en el log. El fixture carece de datos de producción, concurrencia de carga y variación de estadísticas a lo largo del tiempo. Las mediciones locales no caracterizan el plan interno de todas las llamadas SECURITY DEFINER ni establecen objetivos de latencia.

## Validación y evidencia

Maven Wrapper con Java 21 y PostgreSQL Testcontainers, digest `sha256:f2f98726820d0342055351c6e9d36e705f5bfffb3dd53ff556325114b08afb6d`. Se ejecutó `test-compile failsafe:integration-test failsafe:verify` con las cuatro pruebas de la tabla. Exit 0, cuatro pruebas, cero fallos, errores u omisiones.

| Registro | SHA-256 |
| --- | --- |
| `backend/target/us0042-pr6-audit.log` | `AA0222F046FB15F3BC02AC89DECEBFD5618D61B06AF10B7B996F32DA91C8035E` |
| `backend/target/failsafe-reports/TEST-com.commercesaas.tenancy.TenantIsolationIT.xml` | `08710E7F57169C63C28BAEA13538D43C4C54CE7230823E9BBAC92093B7CC6A2C` |

El [informe de Quality Gates](quality-gates.md) conserva la trazabilidad C2-01 a C2-09 y AG-01 a AG-06. Las cuatro pruebas focalizadas sustituyen o amplían la evidencia de C2-03, C2-06, C2-08 y AG-02. Se mantienen los controles anteriores sobre insumos intactos, incluidos frontend, autenticación, migraciones, AG-06, dependencias e imágenes con los límites de origen y fecha documentados. Se verificaron las huellas del JAR candidato, log de autenticación y XML de reversión.

El inventario cubre el delta local, excluido el propio manifiesto. El escaneo Gitleaks incluye el manifiesto y todos los documentos del delta. Los logs, binarios, reportes XML y `.harness-map.md` quedan fuera del paquete. La CI del delta requiere publicar un nuevo SHA bajo autorización.

La revisión independiente cotejó OpenAPI con el controlador, verificó el log y el XML, confirmó los índices observados y comprobó que el diff se limita a pruebas y documentación. Recomendó GO local. Gitleaks 8.24.2 terminó con código 0 y cero hallazgos en el paquete efectivo de 26 archivos, incluido el delta.

**Decisión.** GO técnico para el delta local. El NO-GO histórico de merge corresponde al candidato auditado. El gate de integración requiere autorización de publicación y verificación de la CI del nuevo SHA.
