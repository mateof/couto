# Privacidad

## Versión actual

Couto no recoge ni envía datos. No tiene permiso de acceso a internet.

| Permiso | Para qué se usa |
|---|---|
| Administrador del dispositivo | Impedir la desinstalación y aplicar los límites |
| Acceso al uso | Saber qué aplicación está abierta y cuánto tiempo, para los límites diarios. No ve lo que se hace dentro |
| Ver las aplicaciones instaladas | Aplicar las reglas, detectar las nuevas y reconocer las que nunca se bloquean |
| Estado del teléfono | Saber si hay una llamada en curso, para poder volver a ella desde el bloqueo. No lee el número ni el historial. Couto se lo concede a sí mismo |
| Notificaciones | Mostrar que Couto está activo y avisar del tiempo que queda. Couto se lo concede a sí mismo al preparar el móvil |
| Ocultar ventanas flotantes | Que ninguna aplicación tape las pantallas de Couto ni capture el PIN |
| Funcionar sin límite de batería | Que Android no detenga Couto. Se pide en el asistente y se puede rechazar |
| Servicio en primer plano y arranque | Seguir activo después de reiniciar |

## Qué se guarda en el móvil

- Las reglas, los bloqueos y el tiempo extra.
- El tiempo de uso de hoy, total y por aplicación.
- Los últimos avisos de cada tipo, 20 como máximo, o 100 si son intentos de PIN fallidos o desbloqueos: intentos de PIN fallidos, aplicaciones nuevas, desbloqueos con PIN (motivo, duración y hora) y problemas de Couto.
- Las aplicaciones que Couto ha pausado.
- Una segunda copia de las reglas, del PIN y del código, por si la primera se daña. Si un fichero se daña, se guarda aparte.
- El PIN y el código de recuperación, solo como resumen criptográfico (PBKDF2). No se pueden leer.

Todo queda en el almacenamiento privado de Couto y fuera de las copias de seguridad de Android. Se borra al liberar el móvil, salvo el resultado de la liberación, que desaparece al desinstalar Couto. La pantalla «Qué ven mis padres» lo explica a quien usa el móvil.

## Lo que Couto nunca hará

- Leer mensajes ni conversaciones de otras aplicaciones.
- Grabar la pantalla, la cámara o el micrófono.
- Ocultarse o engañar a quien usa el móvil.
- Usar publicidad, analíticas o servidores de terceros.

## Previsto

Nada de esto existe todavía. Este documento se actualizará antes de publicarlo.

- Enviar a la familia el tiempo de uso, las aplicaciones instaladas, la batería, la conexión y las peticiones de más tiempo.
- Enviar la ubicación, solo si se activa y con una notificación visible.

### Trebello

Trebello es una plataforma que cada familia aloja por su cuenta, por ejemplo en `https://trebello.example.com`. Los datos irán del móvil a esa instancia, sin pasar por un servidor de Couto.
