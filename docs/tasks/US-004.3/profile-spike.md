# Alcance del Spike — Persistencia de instalación POS web

La solicitud «Spike web/PWA y cierre focalizado del segundo Architecture Gate» autoriza ejecutar este experimento en una página HTTPS local, con perfiles desechables, datos sintéticos y Java 21. Los resultados por criterio corresponden a la evidencia del fixture, con versiones de navegador, SO y modo de ejecución.

1. Generar P-256 con privada no exportable. Guardar UUID y CryptoKey en IndexedDB. Releerlos, confirmar rechazo de exportación privada y verificar en Java una firma P1363 sobre bytes de reto del diseño.
2. Cerrar por completo navegador, volver al mismo perfil y origen, recuperar mismo UUID y huella y firmar un reto diferente. Repetir con dos pestañas concurrentes al inicializar y registrar si pueden resolver una única pareja.
3. Verificar rechazo de reto usado y de reto alterado en un verificador local desechable. Registrar resultado, sin imprimir claves privadas, cookies, firmas ni retos.
4. Eliminar exclusivamente el almacenamiento del fixture con autorización para ejecutar el Spike. Verificar pérdida de la pareja anterior y generación de UUID y huella nuevos en el siguiente inicio explícito. El nuevo registro simulado queda pendiente. Repetir en otro perfil y registrar si ambas instalaciones son independientes.
5. Simular pérdida de respuesta luego de rotar. Comprobar la candidata persistida y la promoción única por generación predecesora desde dos pestañas. Verificar que una clave retirada carece de elegibilidad y que la nueva firma correctamente.
6. Registrar incompatibilidades de persistencia o partición que impidan habilitar el navegador. Si es viable, observar si una PWA de prueba del mismo origen comparte el contexto. Seleccionar plataformas soportadas después de observar resultados.

La aceptación exige evidencia de reinicio completo, firma interoperable, separación de perfiles y recuperación explícita. El resultado caracteriza persistencia y compatibilidad en plataformas medidas. No acredita custodia física o protección contra copia de perfiles. [Web Crypto](https://www.w3.org/TR/webcrypto/) · [IndexedDB](https://w3c.github.io/IndexedDB/)

