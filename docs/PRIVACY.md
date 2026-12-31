# Privacidad

## Versión actual

Couto se conecta a GitHub para buscar sus propias versiones nuevas, sin enviar datos del móvil ni de la familia. Si un adulto lo vincula con Trebello, se conecta también a esa instancia, que aloja la propia familia. A nada más. No hay servidores de Couto, y ningún dato de la familia va a terceros.

| Permiso | Para qué se usa |
|---|---|
| Administrador del dispositivo | Impedir la desinstalación y aplicar los límites |
| Acceso al uso | Saber qué aplicación está abierta y cuánto tiempo, para los límites diarios. No ve lo que se hace dentro |
| Ver las aplicaciones instaladas | Aplicar las reglas, detectar las nuevas y reconocer las que nunca se bloquean |
| Estado del teléfono | Saber si hay una llamada en curso, para poder volver a ella desde el bloqueo y callar la alarma del modo perdido o la de «Hacer sonar». No lee el número ni el historial. Couto se lo concede a sí mismo |
| Llamar por teléfono | En modo perdido, llamar al teléfono de la familia cuando alguien toca el botón. Couto no llama por su cuenta. Se lo concede a sí mismo |
| Notificaciones | Mostrar que Couto está activo y avisar del tiempo que queda. Couto se lo concede a sí mismo al preparar el móvil |
| Ocultar ventanas flotantes | Que ninguna aplicación tape las pantallas de Couto ni capture el PIN |
| Internet y estado de la red | Hablar con el Trebello vinculado, volver a intentarlo al recuperar la conexión y buscar y descargar versiones nuevas de Couto |
| Mantener el móvil despierto | Terminar un envío o una orden con la pantalla apagada, como mucho 1 minuto cada vez, descargar e instalar una versión nueva, como mucho 16 minutos, anotar cada posición del recorrido, como mucho 10 segundos, y volver a sonar en modo perdido cuando acaba un silencio. En Android 12 y 13 esto último usa el permiso de alarmas exactas |
| Ubicación, también en segundo plano | Decir dónde está el móvil cuando alguien lo pide en Trebello y seguir el recorrido mientras esté activado o el móvil esté en modo perdido. Couto se lo concede a sí mismo la primera vez que hace falta, no antes, y Android avisa. Usa el GPS y la red del sistema, sin servicios de Google propios |
| Cámara | Leer el código QR al vincular. Se pide al tocar «Escanear el código». La imagen se analiza en el móvil, sin guardarla ni enviarla. Se puede escribir el código en su lugar |
| Funcionar sin límite de batería | Que Android no detenga Couto. Se pide en el asistente y se puede rechazar |
| Servicio en primer plano y arranque | Seguir activo después de reiniciar |

## Qué se guarda en el móvil

- Las reglas, los bloqueos y el tiempo extra.
- El tiempo de uso de hoy, total y por aplicación.
- Los últimos avisos de cada tipo, 20 como máximo, o 100 si son intentos de PIN fallidos o desbloqueos: intentos de PIN fallidos, aplicaciones nuevas, desbloqueos con PIN o con un código (motivo, duración y hora) y problemas de Couto.
- Las aplicaciones que Couto ha pausado.
- Una segunda copia de las reglas, del PIN y del código, por si la primera se daña. Si un fichero se daña, se guarda aparte.
- Si está vinculado: la dirección de Trebello, el nombre de su app, el identificador del móvil en ella, la clave de acceso y la clave de los códigos de un solo uso. Las dos claves van cifradas con el almacén de claves de Android.
- El tiempo extra aprobado en Trebello, el último bloqueo recibido y las peticiones de tiempo de los dos últimos días.
- El identificador y el resultado de las últimas 500 órdenes recibidas de Trebello, para no repetirlas.
- Las posiciones, durante 7 días: hora, latitud, longitud y precisión. Solo las del recorrido activado, las del modo perdido y las que se han pedido. Una posición pedida que no se haya podido enviar sigue el mismo plazo, y se borra en cuanto Trebello la recibe o la rechaza. Todas se borran al desvincular, al liberar el móvil o si Trebello lo desvincula.
- En modo perdido, el mensaje y el teléfono de la familia, que ve quien tenga el móvil en la mano, y el volumen de la alarma que había antes. Se borran al terminar. Queda el identificador de los que se quitaron con el PIN o el código de recuperación, para que no vuelvan.
- Mientras dura el modo perdido, una copia del mensaje, del teléfono, de su identificador y de ese volumen en la zona que Android abre antes de escribir su PIN, para poder sonar y mostrarlos tras reiniciar. También cuántas veces ha fallado Couto ahí. No contiene reglas, el PIN de Couto, posiciones ni la clave de acceso. Se borra al terminar, al desvincular y al liberar el móvil.
- En modo perdido, Android guarda además el mensaje y el teléfono para su pantalla de bloqueo. Couto los quita en los mismos casos.
- La hora de la última vez que se pidió la ubicación y la de la primera vez que se vio en el inicio, para enseñarla hasta 12 horas después de verla, y si Couto la ha encendido, para volver a apagarla.
- Lo que falta por enviar a Trebello, hasta que haya conexión: como mucho 500 avisos, 50 peticiones y el uso de 30 días. También lo último que Trebello no aceptó, sin su contenido.
- La última búsqueda de actualizaciones, la versión nueva que haya y por qué falló, si ha fallado. El fichero descargado se borra al instalarlo o si no es válido.
- El PIN y el código de recuperación, solo como resumen criptográfico (PBKDF2). No se pueden leer.

Todo queda en el almacenamiento privado de Couto y fuera de las copias de seguridad de Android. Se borra al liberar el móvil, salvo el resultado de la liberación, que desaparece al desinstalar Couto. La pantalla «Qué ven mis padres» lo explica a quien usa el móvil.

## Qué se envía a Trebello

Solo si el móvil está vinculado, y solo a la dirección que se escribió o escaneó, por ejemplo `https://trebello.example.com`.

| Cuándo | Qué se envía | Qué se recibe |
|---|---|---|
| Al vincular | El código, la marca, el modelo y la versión de Couto | La clave de acceso |
| Siempre que haya red | La clave de acceso, en una conexión que se queda abierta | Señales sin datos: hay cambios, o el móvil se ha desvinculado |
| Cuando hay cambios, y al encender la pantalla o recuperar la red. Si no, cada 5 minutos con la pantalla encendida y cada 15 apagada. Sin la conexión abierta, cada minuto encendida y cada 5 a 9 apagada | La clave de acceso | Límites, horarios, bloqueo, modo perdido con su mensaje y su teléfono, tiempo extra aprobado, órdenes y la hora |
| Al recibir una orden y al terminarla | Si se ha recibido, si se ha hecho o por qué no, y la hora | Nada |
| Una vez, después de vincular | La clave de los códigos de un solo uso, creada en el móvil | Nada |
| Al cambiar un bloqueo, un permiso o un límite. Si no cambia nada, cada 5 minutos con la pantalla encendida y cada 15 apagada, o algo más tarde si el móvil duerme | El estado: hora, batería, tipo de conexión (wifi o datos, sin el nombre de la red), modelo, versiones de Android y de Couto, zona horaria, permisos de Couto, bloqueo, desbloqueo o modo perdido activo, tiempo usado y extra, reglas aplicadas y problemas de Couto | Nada |
| Con la misma frecuencia, y al acabar el día | Los segundos de uso de cada aplicación en el día y el total. No las horas a las que se usó | Nada |
| Al vincular y cuando cambia | Las aplicaciones instaladas: nombre, identificador, fecha de instalación y si es del sistema, imprescindible o está sin revisar | Nada |
| Cuando ocurre | Los avisos: intentos de PIN fallidos, aplicación nueva, desbloqueo o salida del modo perdido con PIN o código, uso del código de recuperación, falta del acceso al uso, cambio de hora, fallos repetidos y reglas o aplicaciones que no se han podido aplicar | Nada |
| Cuando alguien pide en Trebello dónde está el móvil | La hora, la latitud, la longitud, la precisión y si es reciente. Si no se obtiene una posición nueva en 20 segundos, la última que conozca el móvil, con su hora | La orden |
| Mientras el recorrido o el modo perdido estén activados en Trebello | Las posiciones de cada hora, como mucho una vez por minuto. Un punto cada minuto, o lo que se elija entre 30 segundos y 1 hora (en modo perdido, 1 minuto como mucho), si el móvil se ha movido más de 25 metros. Quieto, uno cada 15 minutos | Si el recorrido está activado y cada cuánto |
| Cuando quien usa el móvil pide más tiempo | La aplicación, si es para una sola, los minutos y la hora | La respuesta |
| Al desvincular desde el móvil | La clave de acceso, para anularla | Nada |

Trebello también ve la dirección IP desde la que se conecta el móvil, como cualquier servidor. Couto no envía nada de lo que se ve, se escribe o se busca dentro de las aplicaciones.

- Nadie recibe la ubicación si no la ha pedido o activado en Trebello, y siempre se ve en el móvil: una notificación y una tarjeta en el inicio de Couto mientras se comparte, y otra después de cada petición. Durante un bloqueo no se ven las notificaciones, así que lo dice la pantalla de bloqueo, y también la de límite. Dentro de una aplicación permitida durante el bloqueo solo queda el indicador de ubicación de Android. Si no se comparte, Couto no pide ninguna posición a Android.
- Sin conexión, los datos esperan en el móvil. Los avisos anteriores a la vinculación no se envían.
- Lo que ya está en Trebello se borra allí: desvincular o liberar el móvil no lo elimina.
- La conexión va cifrada con https. Solo se admite http con una dirección IP de la red local, y Couto avisa: otra persona en esa red podría leer los datos o cambiar los límites.
- La clave de acceso no viaja a otra dirección, aunque el servidor redirija a ella. Si Trebello anuncia una dirección de red local, solo se usa si es https.
- La clave de acceso y la de los códigos se destruyen al desvincular, al liberar el móvil o si Trebello las anula. Al desvincular o liberar se borra también lo que faltaba por enviar. Si las anula Trebello, eso se guarda y solo se envía si se vuelve a vincular con el mismo dispositivo de la misma dirección. Las reglas y el bloqueo se conservan al desvincular.

## Qué se pide a GitHub

Cada 6 horas, al tocar «Buscar actualizaciones» o «Actualizar ahora», y al arrancar después de fallar varias veces seguidas, Couto lee el número de la última versión publicada en `github.com/mateof/couto`. Si es más nueva, descarga el fichero: con una red sin límite de datos, o con cualquiera si pasan 3 días sin ella, si lo pide un adulto o si Couto está fallando. No usa cuenta ni identificador, y se presenta solo como «Couto», sin el modelo, la versión de Android ni la instalada.

GitHub ve la dirección IP desde la que se conecta el móvil y la hora, como cualquier servidor. No se puede desactivar.

## Lo que Couto nunca hará

- Leer mensajes ni conversaciones de otras aplicaciones.
- Grabar la pantalla, la cámara o el micrófono.
- Ocultarse o engañar a quien usa el móvil.
- Mirar la ubicación sin que se vea en el móvil.
- Usar publicidad o analíticas, ni enviar datos de la familia a terceros.

## Trebello

Trebello es una plataforma que cada familia aloja por su cuenta, por ejemplo en `https://trebello.example.com`. Los datos van del móvil a esa instancia, sin pasar por un servidor de Couto.
