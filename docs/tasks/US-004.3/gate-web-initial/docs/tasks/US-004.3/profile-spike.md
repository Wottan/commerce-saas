# Propuesta de Spike — Persistencia de instalación POS web

Pendiente de aprobación y ejecución. Usar una página HTTPS local de prueba y perfiles desechables de los navegadores candidatos, datos sintéticos y verificación Java 21. Registrar versiones de navegador, SO y modo de almacenamiento.

1. Generar P-256 con privada no exportable. Guardar UUID y CryptoKey en IndexedDB. Releerlos, confirmar rechazo de exportación privada y verificar en Java una firma P1363 sobre bytes de reto del diseño.
2. Cerrar por completo navegador, volver al mismo perfil y origen, recuperar mismo UUID y huella y firmar un reto diferente. Repetir con dos pestañas concurrentes al inicializar y registrar si pueden resolver una única pareja.
3. Verificar rechazo de reto usado y de reto alterado en un verificador local desechable. Registrar resultado, sin imprimir claves privadas, cookies, firmas ni retos.
4. Eliminar exclusivamente el almacenamiento del fixture con autorización para ejecutar el Spike. Verificar pérdida de la pareja anterior y generación de UUID y huella nuevos en el siguiente inicio explícito. El nuevo registro simulado queda pendiente. Repetir en otro perfil y registrar si ambas instalaciones son independientes.
5. Registrar incompatibilidades de persistencia o partición que impidan habilitar el navegador. Si es viable, observar si una PWA de prueba del mismo origen comparte el contexto. Seleccionar plataformas soportadas después de observar resultados.

La aceptación exige evidencia de reinicio completo, firma interoperable, separación de perfiles y recuperación explícita. El resultado caracteriza persistencia y compatibilidad en plataformas medidas. No acredita custodia física o protección contra copia de perfiles. [Web Crypto](https://www.w3.org/TR/webcrypto/) · [IndexedDB](https://w3c.github.io/IndexedDB/)

