# Preparar un móvil

> **Restablecer el móvil borra todo su contenido**: fotos, mensajes, aplicaciones y cuentas. Haz antes una copia de seguridad.

> **Guarda el PIN y el código de recuperación fuera del móvil.** Sin ellos no podrás cambiar los límites ni quitar Couto desde el teléfono. La única salida será restablecerlo desde el menú de recuperación (*recovery*).

## Qué necesitas

- Un móvil con Android 11 o superior.
- Un ordenador con [`adb`](https://developer.android.com/tools/adb) y un cable USB.
- El fichero `couto.apk` de la última versión publicada.

## Pasos

1. Restablece el móvil de fábrica.
2. Completa la configuración inicial **sin añadir ninguna cuenta**. Android no permite el paso 5 si hay cuentas.
3. Activa las opciones de desarrollo y la depuración USB. Conecta el cable y acepta el aviso.
4. Instala Couto:

   ```bash
   adb install couto.apk
   ```

5. Conviértelo en administrador del dispositivo:

   ```bash
   adb shell dpm set-device-owner io.github.mateof.couto/.admin.AdminReceiver
   ```

   Debe responder `Success: Device owner set to package io.github.mateof.couto/.admin.AdminReceiver`.

6. Abre Couto y completa el asistente: permite el acceso al uso en los Ajustes, permite que funcione sin límite de batería, crea un PIN de 6 a 12 cifras y apunta el código de recuperación. Las restricciones se activan al terminar. La versión publicada también desactiva entonces la depuración USB.
7. Vincúlalo con Trebello o toca «Ahora no». Puedes hacerlo más tarde.
8. Añade las cuentas que necesites.
9. Elige los límites, los horarios y las aplicaciones: en Trebello si está vinculado, o en «Para padres» si no.

## Según la marca

> **Sin probar.** Couto solo se ha probado en el emulador de Android. Estos pasos salen de la documentación de los fabricantes y de otras aplicaciones, y los menús pueden cambiar con la versión.

| Marca | Antes de conectar el cable | Después del asistente |
|---|---|---|
| Samsung | Apaga «Bloqueador automático» en Ajustes, Seguridad y privacidad. Puede impedir la instalación y las órdenes por USB. No crees la Carpeta Segura: puede impedir el paso 5 | Añade Couto a las aplicaciones que nunca se suspenden, en los ajustes de batería |
| Xiaomi, Redmi y POCO | Si `adb` no puede instalar Couto o falla el paso 5, busca en las opciones de desarrollo los ajustes de instalación y de seguridad por USB. Si te piden iniciar sesión con una cuenta, quítala antes del paso 5 | Activa «Inicio automático» para Couto y elige «Sin restricciones» en su ahorro de batería |

Después, reinicia el dispositivo y comprueba que Couto sigue activo, también a la mañana siguiente.

## Vincular con Trebello

1. En la app Couto de Trebello, añade el dispositivo y pide un código. Caduca a los 10 minutos y sirve una vez.
2. En el móvil, abre «Para padres», «Conexión con Trebello» y «Vincular».
3. Escanea el QR, o escribe la dirección (`trebello.example.com`) y el código. Da igual usar minúsculas, espacios o guion.
4. Comprueba la dirección y confirma. **Las reglas del móvil se sustituyen por las de Trebello.**

La dirección debe ser https. También vale http con una dirección IP de tu red local, pero la conexión no va cifrada y solo funciona en esa red.

Desde ese momento los límites, los horarios y las aplicaciones se cambian en Trebello. Bloquear, desbloquear y dar tiempo con el PIN siguen funcionando en el móvil, también sin conexión.

«Desvincular», en la misma pantalla, conserva las reglas y el bloqueo que haya y permite volver a cambiarlos en el móvil. Si no hay conexión, desvincúlalo también en Trebello.

### Órdenes desde Trebello

Couto ya las acepta, pero la app de Trebello todavía no tiene botones para darlas.

| Orden | Qué hace |
|---|---|
| Hacer sonar | Suena 10 segundos a todo volumen por el canal de alarma, también en silencio. Durante una llamada no suena, y se calla si empieza una |
| Enviar el estado | Actualiza en Trebello la batería, los permisos y el uso |
| Ubicar | Dice dónde está el móvil. Quien lo usa ve que se ha pedido |
| Liberar | Lo mismo que «Liberar este móvil»: quita Couto como administrador y no se puede deshacer desde Trebello |

Caducan a los 10 minutos, menos «Liberar», que caduca a las 24 horas. Cada orden se hace una sola vez. Si el móvil se apaga a mitad, no la repite. Antes de liberarse, comprueba en Trebello que la orden sigue en pie.

### Recorrido

Al activarlo en Trebello, Couto anota por dónde va el móvil y lo envía, como mucho una vez por minuto. Sin conexión lo guarda y lo envía al volver. Conserva 7 días. La app de Trebello todavía no tiene botón para activarlo.

- Quien usa el móvil lo ve: una notificación que no se puede descartar y una tarjeta en el inicio de Couto. En un bloqueo o un límite lo dice la propia pantalla.
- La primera vez, Couto se concede el permiso de ubicación y Android muestra un aviso.
- Si la ubicación del sistema está apagada, Couto la enciende y la vuelve a apagar al terminar. Si alguien la apaga a mitad, la enciende otra vez. Mientras está encendida, otras aplicaciones con permiso también pueden usarla.
- Al desvincular o liberar el móvil, el recorrido se para y las posiciones guardadas en él se borran. Las que ya están en Trebello se borran allí.

### Modo perdido

Para cuando no aparece o lo han robado. Al activarlo en Trebello, el móvil muestra tu mensaje y tu teléfono, suena sin parar y anota su recorrido. La app de Trebello todavía no tiene botón para activarlo.

- Tapa todo, también las aplicaciones permitidas y un desbloqueo en curso. Quien lo encuentre solo puede llamarte, llamar a emergencias o escribir el PIN. Si el aparato no puede llamar, el número sale como texto.
- El teléfono admite 20 caracteres como mucho: cifras, espacios, `+`, `-` y paréntesis. El mensaje, 200. Si uno no vale, el modo perdido se activa sin él y el estado lo indica.
- Suena a todo volumen por el canal de alarma, aunque esté en silencio. Calla durante una llamada, en el marcador de emergencia (2 minutos como mucho) y mientras se escribe el PIN. Si se deja el PIN 1 minuto sin tocar, vuelve a sonar.
- Se quita desde Trebello, con el PIN o con el código de recuperación. Un código de un solo uso no lo quita. Después vuelven el bloqueo, los horarios, los límites o el desbloqueo que hubiera.
- Si lo quitas con el PIN, apágalo también en Trebello. Para darlo por perdido otra vez, actívalo de nuevo.
- El mensaje y el teléfono se borran del móvil al terminar. También al liberarlo o si Trebello lo desvincula.
- Sin conexión no se entera hasta que la recupere. Una vez activado, sigue sin conexión y después de reiniciar.
- El mensaje y el teléfono salen también en la pantalla de bloqueo de Android, donde pueden turnarse con otros avisos.
- Se puede apagar desde el menú de encendido. Al encenderlo vuelve a sonar y a mostrar el mensaje, aunque tenga PIN o patrón de Android y nadie lo haya escrito.
- **Hasta que se desbloquea Android, no anota el recorrido ni se entera de lo que cambies en Trebello.** Tampoco sirve el PIN de Couto: toca «Desbloquear el móvil» (en una tablet, «Desbloquear la tablet») y escribe el de Android. Después sale la pantalla normal, donde ya se puede quitar.
- El botón de inicio lleva al bloqueo de Android. Sigue sonando, y el mensaje vuelve al apagar y encender la pantalla.

## Desbloquear sin conexión

Toca «Desbloquear como administrador» en la pantalla de bloqueo y escribe el PIN.

| Opción | Qué hace |
|---|---|
| 15 min, 1 h | Pausa el bloqueo, los horarios y los límites. Después vuelven |
| Hasta el próximo horario | Quita el bloqueo y pausa el resto hasta entonces. Sin horarios, hasta medianoche |
| Hasta que vuelva a bloquear | Quita lo que bloquea ahora. Los horarios y límites posteriores se aplican |
| Pausar todas las reglas | No bloquea nada, tampoco las aplicaciones no permitidas, hasta que las reanudes |

Si has olvidado el PIN, toca «He olvidado el PIN» y usa el código de recuperación. Sirve una vez: elegirás otro PIN y tendrás un código nuevo.

### Con un código de un solo uso

Sirve para desbloquear el móvil por teléfono, sin decir el PIN. Aparece cuando el móvil está vinculado y ha enviado su clave a Trebello.

1. En el móvil, toca «Desbloquear como administrador» y «Usar un código de un solo uso». Sale un número de 6 cifras.
2. En la app Couto de Trebello, abre el dispositivo, toca «Código para desbloquear», escribe ese número y elige la duración: 15 min, 30 min, 1 h o hasta el próximo bloqueo u horario.
3. Escribe en el móvil el código de 8 cifras.

El móvil no necesita conexión. El número cambia al usarlo, a los 10 minutos o tras 5 fallos, y los fallos cuentan junto a los del PIN. El código no abre «Para padres» ni libera el móvil.

## Pedir más tiempo

Con el móvil vinculado y un límite diario, quien lo usa puede tocar «Pedir más tiempo» en el inicio de Couto o en la pantalla de límite. La petición se contesta en Trebello y la respuesta aparece en el mismo sitio. Sin conexión, se envía al volver.

## Si algo falla

| Mensaje | Qué hacer |
|---|---|
| `there are already some accounts on the device` | Quita todas las cuentas o restablece el móvil |
| `there are already several users on the device` | Quita los demás usuarios y perfiles |
| Couto dice «Falta preparar este móvil» | Repite el paso 5 y lee la respuesta |
| «Couto no puede contar el tiempo» | Toca «Abrir Ajustes» y permite el acceso al uso. Las aplicaciones con límite se liberan al momento |
| «No queda espacio» | Libera espacio. Las reglas siguen aplicándose, pero los últimos cambios de reglas se pierden si el móvil se reinicia antes. El tiempo de uso, los avisos y los intentos de PIN sí se guardan |
| «Los datos son de una versión más nueva de Couto» | Instala la última versión. Hasta entonces, los cambios se pierden al reiniciar |
| «La liberación se cortó» | Couto sigue activo. Vuelve a liberar el móvil |
| «Couto no ha podido leer sus reglas» | Desbloquea con el PIN y vuelve a crear los límites y los horarios. Si está vinculado, se recuperan de Trebello al conectar |
| El móvil sigue bloqueado después de desbloquearlo en Trebello | Un reloj muy atrasado en el equipo donde usas Trebello puede retrasar el desbloqueo. Corrige la hora y vuelve a intentarlo |
| Las órdenes fallan siempre con el error `retrasada` | El equipo donde usas Trebello tiene el reloj más de 10 minutos atrasado. Corrige la hora y repite la orden |
| «Hacer sonar» falla con el error `alarma_silenciada` | «No molestar» silencia las alarmas en ese móvil. Permítelas en sus ajustes o desactívalo |
| «Hacer sonar» falla con el error `en_llamada` | Había una llamada en curso o empezó mientras sonaba. Repite la orden cuando termine |
| El estado dice que la alarma del modo perdido no puede sonar | El móvil muestra el mensaje, pero el sonido falla. Couto lo intenta cada segundo. Si sigue así, reinícialo |
| El estado dice que «No molestar» silencia la alarma del modo perdido | El móvil muestra el mensaje, pero no suena. Couto no puede cambiar «No molestar» |
| «Ubicar» falla con el error `sin_permiso`, o el estado dice que falta la ubicación | El sistema no ha dejado que Couto se conceda el permiso. Dáselo en los ajustes de la aplicación, con «Permitir siempre». Couto también lo vuelve a intentar solo |
| «Ubicar» falla con el error `ubicacion_apagada` | El sistema no ha dejado encender la ubicación. Actívala en los ajustes rápidos |
| «Ubicar» falla con el error `sin_posicion` | El móvil no ha encontrado su posición y no recuerda ninguna. Repite la orden cerca de una ventana o con el wifi encendido |
| «No se puede sincronizar» | Comprueba la conexión. Las últimas reglas siguen activas y Couto lo reintenta solo |
| «Trebello ha desvinculado este móvil» | Las reglas y el bloqueo siguen. Vuelve a vincularlo con un código nuevo, desvincúlalo o libéralo |
| «Trebello no ha aceptado … datos de este móvil» | Los límites siguen funcionando. Actualiza la app Couto de Trebello y la del móvil |
| «No se puede leer la clave de los códigos» | Usa el PIN. Vuelve a vincular el móvil para crear otra clave |
| «Se ha perdido la clave de acceso a Trebello» | Las reglas siguen. Vuelve a vincularlo con un código nuevo |
| «No se puede leer el PIN» | Usa el código de recuperación. Si tampoco se puede leer, restablece el móvil desde el menú de recuperación |

## Quitar Couto

1. Abre Couto, entra en «Para padres» y toca «Liberar este móvil». Reactiva las aplicaciones, quita las restricciones, borra los datos de Couto y deja de ser administrador.
2. Desinstala Couto como cualquier otra aplicación.
3. Si estaba vinculado, desvincúlalo también en la app Couto de Trebello. Liberar borra la clave de acceso del móvil, pero no avisa a Trebello, y el dispositivo sigue apareciendo allí.

Si alguna aplicación no se reactiva, Couto se detiene antes de quitar nada, conserva el PIN y las reglas y muestra cuáles faltan. Toca «Reintentar».

Si una aplicación sigue en pausa por otra, como Bienestar digital, Couto termina y te dice cuál es. Reactívala desde esa otra.

«Liberar igualmente» termina y las deja en pausa. Después **no basta con reiniciar ni con desinstalar Couto**. Repite el paso 5 de la preparación, que exige un móvil sin cuentas, completa el asistente y vuelve a liberarlo. La otra salida es restablecer el móvil.

La variante de desarrollo y la publicada tienen el mismo identificador y distinta firma: no se puede instalar una encima de la otra.
