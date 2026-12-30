# Privacidad

## Versión actual

Sin vincular, Couto no se conecta a ningún sitio. Si un adulto lo vincula con Trebello, se conecta solo a esa instancia, que aloja la propia familia. No hay servidores de Couto ni de terceros.

| Permiso | Para qué se usa |
|---|---|
| Administrador del dispositivo | Impedir la desinstalación y aplicar los límites |
| Acceso al uso | Saber qué aplicación está abierta y cuánto tiempo, para los límites diarios. No ve lo que se hace dentro |
| Ver las aplicaciones instaladas | Aplicar las reglas, detectar las nuevas y reconocer las que nunca se bloquean |
| Estado del teléfono | Saber si hay una llamada en curso, para poder volver a ella desde el bloqueo. No lee el número ni el historial. Couto se lo concede a sí mismo |
| Notificaciones | Mostrar que Couto está activo y avisar del tiempo que queda. Couto se lo concede a sí mismo al preparar el móvil |
| Ocultar ventanas flotantes | Que ninguna aplicación tape las pantallas de Couto ni capture el PIN |
| Internet y estado de la red | Hablar con el Trebello vinculado y volver a intentarlo al recuperar la conexión |
| Cámara | Leer el código QR al vincular. Se pide al tocar «Escanear el código». La imagen se analiza en el móvil, sin guardarla ni enviarla. Se puede escribir el código en su lugar |
| Funcionar sin límite de batería | Que Android no detenga Couto. Se pide en el asistente y se puede rechazar |
| Servicio en primer plano y arranque | Seguir activo después de reiniciar |

## Qué se guarda en el móvil

- Las reglas, los bloqueos y el tiempo extra.
- El tiempo de uso de hoy, total y por aplicación.
- Los últimos avisos de cada tipo, 20 como máximo, o 100 si son intentos de PIN fallidos o desbloqueos: intentos de PIN fallidos, aplicaciones nuevas, desbloqueos con PIN (motivo, duración y hora) y problemas de Couto.
- Las aplicaciones que Couto ha pausado.
- Una segunda copia de las reglas, del PIN y del código, por si la primera se daña. Si un fichero se daña, se guarda aparte.
- Si está vinculado: la dirección de Trebello, el nombre de su app, el identificador del móvil en ella y la clave de acceso, cifrada con el almacén de claves de Android.
- El tiempo extra aprobado en Trebello y el último bloqueo recibido.
- El PIN y el código de recuperación, solo como resumen criptográfico (PBKDF2). No se pueden leer.

Todo queda en el almacenamiento privado de Couto y fuera de las copias de seguridad de Android. Se borra al liberar el móvil, salvo el resultado de la liberación, que desaparece al desinstalar Couto. La pantalla «Qué ven mis padres» lo explica a quien usa el móvil.

## Qué se envía a Trebello

Solo si el móvil está vinculado, y solo a la dirección que se escribió o escaneó, por ejemplo `https://trebello.example.com`.

| Cuándo | Qué se envía | Qué se recibe |
|---|---|---|
| Al vincular | El código, la marca, el modelo y la versión de Couto | La clave de acceso |
| Cada minuto con la pantalla encendida, cada 5 a 9 minutos apagada, y al encenderla o recuperar la red | La clave de acceso | Límites, horarios, bloqueo, tiempo extra aprobado y la hora |
| Al desvincular desde el móvil | La clave de acceso, para anularla | Nada |

Trebello también ve la dirección IP desde la que se conecta el móvil, como cualquier servidor. Couto todavía no envía el uso, las aplicaciones, los avisos ni la ubicación.

- La conexión va cifrada con https. Solo se admite http con una dirección IP de la red local, y Couto avisa: otra persona en esa red podría leer los datos o cambiar los límites.
- La clave de acceso no viaja a otra dirección, aunque el servidor redirija a ella. Si Trebello anuncia una dirección de red local, solo se usa si es https.
- La clave se destruye al desvincular, al liberar el móvil o si Trebello la anula. Las reglas y el bloqueo se conservan al desvincular.

## Lo que Couto nunca hará

- Leer mensajes ni conversaciones de otras aplicaciones.
- Grabar la pantalla, la cámara o el micrófono.
- Ocultarse o engañar a quien usa el móvil.
- Usar publicidad, analíticas o servidores de terceros.

## Previsto

Nada de esto existe todavía. Este documento se actualizará antes de publicarlo.

- Enviar a Trebello el tiempo de uso, las aplicaciones instaladas, la batería, la conexión y las peticiones de más tiempo.
- Enviar la ubicación, solo si se activa y con una notificación visible.

### Trebello

Trebello es una plataforma que cada familia aloja por su cuenta, por ejemplo en `https://trebello.example.com`. Los datos van del móvil a esa instancia, sin pasar por un servidor de Couto.
