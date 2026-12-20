# Spike HTTPS de instalación POS web

Fixture desechable con datos sintéticos alojado en la documentación de US-004.3. Usa el Chrome instalado y el Playwright ya presente en el frontend. Java 21 arranca el servidor mediante ejecución de código fuente y keytool genera un certificado efímero. El servidor solo escucha en un puerto aleatorio de 127.0.0.1. Se comprueba HTTPS con ese certificado antes de cargar Chrome y su confianza se acota a los procesos de ensayo mediante la huella SPKI. Los hashes del fixture y de los registros se documentan en el manifiesto del Spike.

Desde la raíz, en Windows con Java 21, keytool, Node y Playwright ya disponibles:

```powershell
node docs/tasks/US-004.3/spike/run.mjs
node docs/tasks/US-004.3/spike/run.mjs --pwa
```

El primer comando ejecuta S-01 a S-09 en procesos headless y perfiles persistentes temporales. El segundo repite esos criterios e intenta S-10 en un tercer perfil con ventana. Para acreditar S-10 exige instalación por Chrome DevTools Protocol, lanzamiento de la ventana instalada, estado standalone, recuperación de la identidad previamente guardada desde pestaña y firma correcta. El runner desinstala la aplicación sintética y solo elimina el directorio temporal creado por la propia ejecución, después de verificar la ruta real. El runner imprime estados y versiones. Los valores criptográficos permanecen en mensajes locales y memoria del fixture. [Dominio PWA de Chrome DevTools Protocol](https://chromedevtools.github.io/devtools-protocol/tot/PWA/)

| Criterio | Aserción |
| --- | --- |
| S-01 | Privada no exportable con error al exportar, pública SEC1 de 65 bytes y prefijo 04. |
| S-02 | Relectura de CryptoKey, UUID, generación y huella en otra pestaña. |
| S-03 | Firma Web Crypto con r concatenado con s de 64 bytes sobre los bytes del diseño y verificación Java `SHA256withECDSAinP1363Format`. |
| S-04 | Cierre completo del proceso del perfil y nueva apertura. Misma identidad y firma válida de reto nuevo. |
| S-05 | Inicializaciones simultáneas desde dos pestañas convergen en el mismo registro IndexedDB. |
| S-06 | Dos perfiles persistentes distintos registran claves y UUID distintos. |
| S-07 | Java rechaza firma sobre bytes modificados, reto vencido y prueba repetida. |
| S-08 | Se elimina exclusivamente la base IndexedDB sintética del segundo perfil, tras verificar origen y página del fixture. UUID y clave nuevos quedan sin registro mientras el registro anterior sigue en el servidor sintético. |
| S-09 | Dos pestañas persisten una misma candidata y compiten por rotar. La segunda prueba queda obsoleta. El navegador cancela la lectura de la primera respuesta, vuelve a abrir y descubre el estado confirmado. La promoción compara la generación y huella predecesoras y las de la candidata en una transacción IndexedDB. Solo una promoción y una recuperación idempotente. |
| S-10 | Perfil con ventana e instalación real verificable mediante Chrome CDP. Mismo origen, UUID y clave entre pestaña y aplicación lanzada en standalone. |

La evidencia caracteriza un equipo y una versión de Chrome. Solo el verificador de protocolo y la persistencia del navegador se ejercitan. Los registros Java son mapas en memoria y la respuesta perdida se simula descartando su cuerpo después de recibir los headers. Spring Session JDBC, PostgreSQL, RLS, comportamiento offline y la matriz POS productiva quedan fuera de este ensayo.


[Resultados y salida final](evidence.txt) · [Intentos previos](initial-runs.txt) · [SHA-256 del fixture y registros](SHA256SUMS) · [Build 26200.9974 de Windows 11 25H2](https://learn.microsoft.com/en-us/windows/release-health/windows11-release-information)
