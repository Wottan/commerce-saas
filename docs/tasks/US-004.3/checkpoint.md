# US-004.3 - Checkpoint vigente

## Estado de cierre

- Fase: VALIDATION / ACTIVE.
- Validacion tecnica local completada.
- Matriz de permisos POS: PASS.
- JAR candidato intacto.
- Riesgos residuales locales aceptados hasta 2027-01-18.
- Factory instalada: v2.1.0.
- Adopcion v2.2.0 diferida.
- CI remota: NOT RUN.

## Proxima accion

Generar paquete definitivo de RC y verificar exclusivamente
el delta respecto del candidato previamente auditado.

Solicitar aprobacion humana para el cierre local.

No repetir controles con insumos intactos.
Commit, push, PR, merge y despliegue no autorizados.

Ver release-candidate.md.

El contenido siguiente es historico.

---

# Checkpoint - US-004.3

## Estado vigente - 2026-12-19

- Fase: VALIDATION / ACTIVE.
- Rama: feat/commerce-saas-us-004-3.
- Base: fb48c00b0cb5673e4a93a49def8ec3dc832cfe25.
- Factory instalada: v2.1.0.
- Factory v2.2.0 disponible; adopcion separada pendiente.
- Implementacion POS Web/PWA completada.
- Validacion funcional y diferencial satisfactoria.
- PostgreSQL 16.16 y Keycloak 26.8.3.
- Imagenes fijadas por digest.
- AG-06 rollback: PASS.
- Riesgos residuales aprobados solo para desarrollo y validacion local.
- Vencimiento: 2027-01-18.
- CI remota candidato: NOT RUN.
- Commit, push, PR, merge y despliegue: NO AUTORIZADOS.

## Proxima accion vigente

Preparar snapshot del candidato, cotejar diferencias frente al snapshot
validado, ejecutar Gitleaks final, generar manifiesto SHA-256 y entregar
ZIP para auditoria.

No repetir controles cuyos insumos permanezcan intactos.

Documentos:
- [Quality Gates](quality-gates.md)
- [Security closure](security-closure.md)

El siguiente registro se conserva como checkpoint historico y no
representa la proxima accion vigente.

---

## Registro historico preservado

# Checkpoint — US-004.3, cierre focalizado de S-10

| Campo | Registro |
| --- | --- |
| Workflow | `factory/workflows/enhance-product.md`. Nivel 2 de diseño, con Spike y revisiones independientes. |
| Fase y condición | `VALIDATION / ACTIVE`. Implementación integrada y verificaciones nivel 3 en curso. |
| Rama y base | `feat/commerce-saas-us-004-3`, commit `fb48c00b0cb5673e4a93a49def8ec3dc832cfe25`, árbol `840dff828f1e5bc7b30937fa00eed1ff2a2d568b`. |
| Factory | Tag estable `v2.1.0` en `f241d0970107b1da96cfe03ddec165818565f474`, verificado localmente. |
| Paquete revisado | [48 huellas](design.sha256), SHA-256 `AA30EF7D32B5EE77C94D8655DD200EF9BB6D957E5B2554620304F9CAD081B232`. |
| Spike ejecutado | S-01 a S-09 PASS preservado y cotejado por huella. S-10 PASS con Chrome visible y PWA instalada, también tras reinicio total. QA independiente verificó el delta. [Registro PASS](spike/s10-evidence.txt) · [Registro FAIL original](spike/evidence.txt) · [Quality Gates](quality-gates.md) |
| Recuperación | [Integridad, inventario y exclusiones](second-gate-integrity.md). |
| Auditoría de entrada | La solicitud humana «Spike web/PWA y cierre focalizado del segundo Architecture Gate» registra un GO técnico para el Spike y NO-GO temporal para implementación completa sobre `674314760F2E51B1565D9310465139CC067F1B74B42EC68E19DFF43BC52F3A7A`. [Manifiesto de entrada](gate-web-initial/design.sha256) |

## Decisiones humanas

| Acción | Decisión y validez |
| --- | --- |
| Definición funcional | Confirmado POS web/PWA con identidad global por instalación y autorización explícita. Vigente para este gate. |
| Alcance autorizado | «US-004.3 — Cierre focalizado de S-10 del Spike PWA» autorizó diagnosticar, corregir y ejecutar S-10 sobre el manifiesto 70C48352… y actualizar evidencia. Alcance completado. |
| Implementación completa | Aprobada por el usuario en «US-004.3 — Implementación autorizada del POS web/PWA» sobre el manifiesto de 48 entradas y siete huellas de diseño cotejadas. Autoriza implementación, validación, revisiones y entrega local del ZIP de RC si pasan los controles. |
| Integración | Commit, push, PR, merge y despliegue fuera de esta autorización. |

## Próxima acción

Implementar V8 e integración de cajas, identidad y protocolo POS, y frontend en bloques independientes. Ejecutar validación nivel 3 antes de armar el ZIP. La rama, HEAD, árbol, índice vacío y 51 rutas esperadas se cotejaron localmente. GitHub confirmó el commit y el éxito del job verify en 46953975738. Factory v2.1.0 resuelve al commit indicado.

## Bloques de implementación

- Backend: controladores, prueba P-256, ETag, identidad de sesión y P2028 compilados. Frontend: gestión, identidad local y rotación con Vitest y Chromium focales ejecutados. V8 y pruebas JDBC en validación iterativa.
- Antes de los controles de nivel 3: confirmar aprovisionamiento V8 en Testcontainers, correr Maven verify y verificadores de navegador aislados. JAR anterior exacto cotejado contra US-004.2 (SHA-256 7D7D63ED386FCDB0FC4365C86EC37B40B7C2DF9C733EB0C7EA64B30F481EE4EF). Integrarlo en reversión sobre V8 poblada y recopilar los reportes sin datos sensibles.
- La migración limpia llegó a V8 y se observó rollback del fallo inducido y reintento. Las corridas iniciales de DB y protocolo tuvieron una aserción de regresión cada una, corregidas en los insumos finales. Ejecutar verify unificado, bootstrap, OIDC y reversión con las fuentes finales.
