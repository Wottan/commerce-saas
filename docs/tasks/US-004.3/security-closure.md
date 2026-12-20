# US-004.3 - Actualizacion de cierre de seguridad

- Tratamiento residual local aprobado y vigente.
- No se amplian las excepciones previamente aceptadas.
- Vencimiento: 2027-01-18.
- npm audit: 0 vulnerabilidades, exit 0.
- Lockfile intacto.
- JAR candidato intacto.
- Sin cambios productivos respecto del candidato auditado.
- Gitleaks del delta definitivo: PENDING.
- CI remota: NOT RUN.
- Produccion y publicacion Git no autorizadas.

Evidencia npm:
npm-audit-20261219-183549.json

No repetir escaneos de dependencias o imagenes sin
modificacion relevante de sus insumos.

El contenido siguiente conserva el tratamiento original.

---

# US-004.3 - Security closure

## Estado

- Fecha: 2026-12-19.
- Fase: VALIDATION / ACTIVE.
- Rama: feat/commerce-saas-us-004-3.
- Base: fb48c00b0cb5673e4a93a49def8ec3dc832cfe25.
- Security Gate: tratamiento residual local aprobado y controles cotejados; pendiente auditoria final.
- CI remota del candidato: NOT RUN.

## Decision humana

Ivan Suchan aprobo el tratamiento de riesgos residuales
exclusivamente para desarrollo y validacion local.

- Fecha de aprobacion: 2026-12-19.
- Responsable: Ivan Suchan.
- Vencimiento: 2027-01-18.
- Alcance: candidato local US-004.3.
- No autoriza produccion, commit, push, PR, merge ni despliegue.
- Revisar ante nuevas evidencias o correcciones disponibles.

## Artefactos verificados

- JAR candidato SHA-256:
  5EF87D48449064585005BDC80EBDFA6EB975A3CF8C69CE6DC3478BBD72DD364C
- PostgreSQL: 16.16 Alpine.
- Keycloak: 26.8.3.
- Imagenes fijadas por digest en Compose y PostgreSQL Testcontainers.
- Validacion diferencial Java: 35 unitarias y 42 integracion, PASS.
- Bootstrap: 1 prueba, PASS.
- E2E Auth/POS: 8 pruebas, PASS.
- E2E binario anterior: 3 pruebas, PASS.
- AG-06: PASS, datos V8 y huellas de filas preservados.

## Resultado de escaneos

- OSV Scanner: 5 hallazgos Java.
- Trivy baseline: 62 hallazgos HIGH/CRITICAL.
- Trivy candidato: 37 hallazgos HIGH/CRITICAL.
- Reduccion: 25 hallazgos, 40.3%.
- Los reportes originales permanecen intactos.

## Analisis complementario gosu

- Version: 1.20.
- Go: 1.24.6.
- Plataforma: linux/amd64.
- SHA-256:
  B1892636C281590F34BC63C1118F058CD9DE66C4EA463772E3909672D8B302AC
- Govulncheck: v1.4.0, modo binary, exit 0.
- Vulnerabilidades detectadas a nivel de simbolos: 0.
- Subsisten hallazgos de paquetes y modulos.
- No se presume cobertura individual completa de todos los CVE.
- Evidencia: gosu-analysis-20261219-181216/govulncheck.log.

## Controles compensatorios

- Uso exclusivamente local y de pruebas.
- Datos sinteticos.
- Servicios de prueba aislados.
- Imagenes fijadas por digest.
- Exposicion local cotejada: PostgreSQL y Keycloak publicados en 127.0.0.1.
- No utilizar la aceptacion para autorizar produccion.
- Revalidar riesgos antes de un despliegue.

## Inventario individual Docker

| CVE | Paquete | Severidad | Tratamiento |
| --- | --- | --- | --- |
| CVE-2026-124747 | busybox | HIGH | Excepcion local temporal condicionada a ausencia de uso FTP operativo |
| CVE-2026-124747 | busybox-binsh | HIGH | Excepcion local temporal condicionada a ausencia de uso FTP operativo |
| CVE-2026-124747 | ssl_client | HIGH | Excepcion local temporal condicionada a ausencia de uso FTP operativo |
| CVE-2025-68121 | stdlib | CRITICAL | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2025-61726 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2025-61729 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-111943 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-25679 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-27145 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-32280 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-32281 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-32283 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-33811 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-33814 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-33818 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-39820 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-39821 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-39822 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-39836 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-42499 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-42504 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-56853 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-56858 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-56859 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-56860 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-56862 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-78667 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-78669 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-97031 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-97044 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-97047 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-97048 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-97049 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-97053 | stdlib | HIGH | Riesgo residual aceptado localmente; govulncheck sin simbolos afectados |
| CVE-2026-91403 | java-21-openjdk-headless | HIGH | Mitigacion por paquete CA certificates; revisar truststore antes de produccion |
| CVE-2026-154739 | sqlite-libs | HIGH | Excepcion local temporal; no demuestra ausencia de uso indirecto |
| CVE-2026-154740 | sqlite-libs | HIGH | Excepcion local temporal; no demuestra ausencia de uso indirecto |

## Inventario individual Java

| CVE | Paquete | Severidad OSV | Tratamiento |
| --- | --- | --- | --- |
| CVE-2024-26308 | org.apache.commons:commons-compress | MODERATE | Scope test confirmado; ausente del JAR; mantenimiento pendiente |
| CVE-2024-25710 | org.apache.commons:commons-compress | MODERATE | Scope test confirmado; ausente del JAR; mantenimiento pendiente |
| CVE-2026-59281 | org.springframework:spring-web | MODERATE | Condiciones de explotacion no identificadas; riesgo residual local aceptado |
| CVE-2026-47890 | org.springframework:spring-webmvc | CRITICAL | Condiciones de explotacion no identificadas; riesgo residual local aceptado |
| CVE-2026-47884 | org.springframework:spring-webmvc | CRITICAL | Condiciones de explotacion no identificadas; riesgo residual local aceptado |

## Pendientes antes de aprobar el RC

- Controles compensatorios cotejados en el alcance local.
- Reconciliar quality-gates.md y checkpoint.md.
- Evaluar evidencias de controles aplicables restantes.
- Escanear el snapshot fuente definitivo con Gitleaks.
- Generar manifiesto SHA-256 del candidato.
- Auditoria independiente final.
- Mantener CI remota como NOT RUN.
