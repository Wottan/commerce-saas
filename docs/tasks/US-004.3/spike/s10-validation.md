# S-10 — Ventana PWA instalada

**PASS** en Windows NT 10.0.26200 (Windows 11), Chrome 158.0.8127.89 visible, Temurin 21.0.11 y Node 24.21.0. [Registro PASS](s10-evidence.txt) · [Registro FAIL original](evidence.txt) · [Intentos anteriores](initial-runs.txt)

## Diagnóstico comprobado

El runner anterior intentaba evaluar JavaScript en el target que devolvía PWA.launch. Su registro ocultaba el código CDP bajo un error agregado. La prueba focalizada observó que el ID devuelto correspondía a un target de tipo tab en el mismo browserContextId que la pestaña de control. Runtime.evaluate sobre dicho target devolvió -32601. En la misma ventana, Target.setAutoAttach con sesión plana descubrió el target de tipo page hijo y allí se pudo evaluar JavaScript. El contraste se reprodujo antes y después del reinicio completo.

La falla era la selección del nivel de target durante la instrumentación. La página hija alcanzó el origen HTTPS previsto y contenía el fixture, con contexto seguro y modo standalone. Coincidieron el perfil y el origen, y se recuperó la identidad. La selección correcta permitió descartar que la falla observada correspondiera a indisponibilidad persistente del contexto, navegación incompleta, diferencia de perfil u origen, o un fallo de IndexedDB o firma en el entorno probado. No se generaliza a otras plataformas. [CDP Target](https://chromedevtools.github.io/devtools-protocol/tot/Target/) · [CDP PWA](https://chromedevtools.github.io/devtools-protocol/tot/PWA/)

Dos ensayos de transporte por WebSocket de loopback devolvieron -32601 para PWA.install, tanto desde una sesión de página como desde la raíz. Se conservó el transporte por pipe del enfoque anterior, con cliente CDP directo y sesiones planas. El primer ensayo por pipe ya identificó tab y reprodujo -32601 para Runtime.evaluate; desinstaló la aplicación sintética antes de cerrar. La corrección adjunta la página hija del target devuelto sin adivinar por URL ni navegar una ventana sustituta. No hizo falta una prueba manual.

## Ejecución reproducible

Desde la raíz en Windows con Java 21, keytool, Node 24 y Chrome instalado:

```powershell
node docs/tasks/US-004.3/spike/run-s10.mjs
```

| Comprobación | Evidencia |
| --- | --- |
| Pestaña convencional | Identidad inicial generada, persistida y registrada mediante ENROLL verificado en Java. |
| Instalación y lanzamiento | PWA.install y PWA.launch. Target de página descendiente del tab lanzado, mismo contexto y ventana con ID distinto al de la pestaña de control. |
| Standalone e identidad | Modo standalone y origen HTTPS comprobados, con coincidencia de UUID y huella recuperados de IndexedDB sin crear otra identidad. |
| Firma fresca | La página hija firmó un reto CHECK nuevo. El servidor Java 21 lo verificó por el mismo algoritmo P1363 del fixture. |
| Cierre y reapertura | Se esperó el fin del proceso completo de Chrome. Un proceso nuevo con el mismo perfil lanzó la PWA instalada sin reinstalar y comprobó otra vez standalone, UUID, huella y firma fresca. |
| Limpieza | Desinstalación CDP confirmada. Después de detener Chrome y Java se eliminó exclusivamente el directorio sintético, con validación de ruta real, padre temporal y prefijo. |

Los registros exponen resultados y versiones, sin imprimir claves, firmas, cookies ni material de retos. El runner focal utiliza el mismo Java, JavaScript, HTML y manifest del Spike previo. S-01 a S-09 conservan su PASS y sus ocho insumos originales se cotejaron contra el [manifiesto anterior](s10-previous/SHA256SUMS), sin volver a ejecutar esas pruebas. [Manifiesto actual del Spike](SHA256SUMS)
