# US-004.3 — Integridad y recuperación del segundo Architecture Gate

## PWA-01

Git local verificó el commit `fb48c00b0cb5673e4a93a49def8ec3dc832cfe25`, árbol `840dff828f1e5bc7b30937fa00eed1ff2a2d568b`, rama `feat/commerce-saas-us-004-3` y el tag estable de Factory `v2.1.0` en `f241d0970107b1da96cfe03ddec165818565f474`. Se cotejaron los bytes de los dos skills aplicados, el workflow enhance-product y la política de orquestación contra el tag. Coincidieron los cuatro archivos.

| Fuente de bytes de requirements.md | Bytes | SHA-256 |
| --- | ---: | --- |
| Git blob en el commit indicado, leído con `git cat-file blob HEAD:docs/product/requirements.md` como bytes | 4143 | `74ad28c4b4e13dc20a39c91c0ccd4c3f2dbc97ede31da60f8ec53519056cf088` |
| Archivo local y copia exacta del manifiesto auditado | 4241 | `3464a9d169ed2d1bd0d38349d9e65f8971711fd4d10270311f180750167d3c66` |

Los bytes del blob local coinciden con la huella remota reportada. Ambos archivos están en UTF-8 sin BOM y LF. Se reconstruyó el archivo de 4241 bytes mediante las dos sustituciones del gate anterior y se comprobó igualdad byte por byte. La primera sustitución introduce registro de instalaciones web/PWA, unicidad global y autorización separada de perfiles. La segunda registra que el diseño US-004.3 espera Architecture Gate. La discrepancia corresponde a comparar el producto de trabajo auditado con su base Git. El archivo de trabajo y su huella previa se preservaron sin edición. [Diferencia histórica](gate-web-initial/docs/product/requirements.md)

## PWA-06

El respaldo histórico del modelo gestionado conserva sus nueve documentos en [design-superseded](design-superseded/SHA256SUMS). La décima entrada del manifiesto histórico es el mapa de workspace. Su copia exacta se movió a un directorio privado ignorado dentro del workspace y se verificó contra su huella original `6E5528AF6F9D164842016CF676E686EB247716DEBF6BAC19648DD5748B246022`. El mapa local original permanece intacto. Git ignora ambos mapas y la ruta histórica de la copia. La comprobación de respaldo debe resolver la entrada `.harness-map.md` desde la copia privada. Se preservó el manifiesto histórico original.

El [manifiesto web auditado](gate-web-initial/design.sha256) conserva sus ocho insumos con la misma estructura relativa a `gate-web-initial/` y SHA-256 `674314760F2E51B1565D9310465139CC067F1B74B42EC68E19DFF43BC52F3A7A`. El checkpoint y Quality Gates históricos se guardaron en esa misma carpeta con sus bytes previos. Las reglas de .gitattributes conservan los bytes de ambos históricos y del fixture ejecutado al pasar por el filtro Git. Los documentos activos mantienen LF.

## Inventario de recuperación

Al retomar, el índice carecía de cambios. Tres archivos versionados tenían delta local: `docs/product/requirements.md`, `docs/tasks/US-004.md` y `docs/architecture/openapi-us-004-2.yaml`. Los archivos sin seguimiento correspondían al mapa local, artefactos de diseño POS, historia y evidencias US-004.3.

El segundo gate modifica la arquitectura POS, propuesta V8, contrato POS y criterios de US-004.3 para resolver los pendientes. Conserva criterios generales, requirements.md y contrato de cajas como insumos verificados del gate anterior. Incorpora un fixture y sus evidencias bajo `docs/tasks/US-004.3/spike/`, y actualiza `.gitignore` para excluir mapas privados y `.gitattributes` para conservar evidencia exacta. El checkpoint y Quality Gates recogen la evidencia y decisiones actuales.

