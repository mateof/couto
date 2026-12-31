# Couto

[English](README.en.md)

Control parental para Android que la familia gestiona desde [Trebello](docs/PRIVACY.md#trebello). «Poñer couto» es poner límites en gallego.

> **Estado: en desarrollo.** Couto ya aplica límites en el propio móvil, sin conexión. Recibe los límites y el bloqueo desde Trebello y le envía el estado, el uso y los avisos. Solo se ha probado en un emulador con Android 16.

## Qué hace hoy

- Se instala como administrador del dispositivo (*Device Owner*), sin root. Así no se puede desinstalar desde el móvil.
- Límite diario total y por aplicación, con valores distintos para el fin de semana. Avisa cuando quedan 5 minutos y 1 minuto.
- Horarios de descanso y de escuela, con las aplicaciones que elijas permitidas.
- Bloqueo del móvil hasta que lo desbloquees o hasta una hora. Las llamadas de emergencia siguen disponibles.
- Tiempo extra para hoy, para todo o para una sola aplicación.
- Las aplicaciones nuevas quedan bloqueadas hasta que las revises.
- Panel para padres en el propio móvil, con PIN de 6 a 12 cifras y código de recuperación. Cinco intentos fallidos dejan un aviso y obligan a esperar, como mucho 1 hora.
- Se vincula con Trebello con un QR o un código. Recibe de allí los límites, los horarios, el bloqueo y el tiempo extra aprobado, y conserva los últimos sin conexión.
- Envía a Trebello el estado, el uso diario, las aplicaciones instaladas y los avisos. Sin conexión, los guarda y los envía al volver. El detalle está en [docs/PRIVACY.md](docs/PRIVACY.md#qué-se-envía-a-trebello).
- Los cambios hechos en Trebello llegan en segundos. También acepta cinco órdenes: decir dónde está el móvil, hacerlo sonar, enviar su estado, actualizar Couto y liberarlo. El panel aún no tiene botones para ellas.
- Sigue el recorrido del móvil si se activa en Trebello, también sin conexión. Quien lo usa lo ve siempre: notificación permanente y tarjeta en el inicio. En un bloqueo o un límite lo dice la propia pantalla. El móvil guarda 7 días. El panel aún no tiene botón para activarlo.
- Modo perdido: muestra tu mensaje y tu teléfono, suena aunque esté en silencio y anota el recorrido hasta que lo quites desde Trebello o con el PIN. El panel aún no tiene botón para activarlo.
- Quien usa el móvil puede pedir más tiempo y ver la respuesta.
- Códigos de un solo uso, creados en Trebello, para desbloquear el móvil por teléfono sin decir el PIN. El móvil no necesita conexión.
- «Desbloquear como administrador» en todas las pantallas de bloqueo. Funciona sin conexión.
- Pantalla «Qué ven mis padres» para quien usa el móvil.
- Funciona sin conexión y después de reiniciar, en castellano, gallego e inglés.
- Se actualiza solo desde las versiones publicadas en GitHub, sin preguntar y conservando los límites. También desde «Para padres», «Actualizaciones». El detalle está en [docs/RELEASING.md](docs/RELEASING.md#cómo-se-actualizan-los-móviles).

## Previsto

- Mensajes.

## Límites conocidos

- Android no deja pausar algunas aplicaciones del sistema, como Google Play Store. Couto lo indica en los avisos y muestra su aviso encima cuando se abren. Lo que se instale desde ella queda bloqueado hasta que lo revises.
- Restablecer el móvil desde el menú de recuperación (*recovery*) quita Couto. Es también la única salida si se pierden el PIN y el código.
- Los navegadores incluidos en los Ajustes o en la pantalla de acceso a una red wifi no cuentan ni se bloquean.
- El tiempo solo cuenta con la aplicación en pantalla. El audio en segundo plano y los widgets no suman.
- Couto impide cambiar la hora en los Ajustes, pero confía en la hora que recibe de la red. Una red que la falsifique puede adelantar o retrasar los límites.
- Si se corta la conexión en directo con Trebello, un cambio puede tardar 1 minuto con la pantalla encendida y hasta 9 apagada, o hasta que se encienda. Si el corte no se nota al momento, unos 2 minutos con la pantalla encendida y hasta 15 apagada.
- Hacer sonar el móvil funciona en silencio, pero no si «No molestar» silencia las alarmas. Trebello lo indica como fallo. Lo mismo pasa con el modo perdido, que lo indica en el estado.
- En modo perdido se puede apagar el móvil. Al encenderlo vuelve a sonar y a mostrar el mensaje, pero si tiene PIN de Android no anota el recorrido ni recibe cambios de Trebello hasta que alguien lo escriba. No está probado en un aparato real.
- La ubicación depende de los sensores del aparato. Una tableta sin GPS solo tiene la de la red, que falla en cientos de metros o no existe. Dentro de un edificio puede tardar o no llegar.
- Con la pantalla apagada y el móvil quieto, el recorrido mira la posición cada 5 minutos. Al empezar a moverse puede perder esos primeros minutos.
- El recorrido no está probado en un aparato real: no se conoce cuánta batería gasta ni si los ahorros de batería de cada marca lo cortan.
- Ninguna aplicación puede dibujar ventanas flotantes sobre las demás. Los avisos y los mensajes emergentes normales funcionan.
- Durante un bloqueo, una aplicación permitida no puede abrir otras que no lo estén, tampoco los Ajustes. Para elegir ficheros, permite también la aplicación Archivos.
- Si hay varios lanzadores instalados, Android puede preguntar cuál usar después de un bloqueo.
- Si un teclado, un marcador o un lanzador bloqueado es el único que funciona, Couto no lo pausa para no dejar el móvil sin él. Su tiempo cuenta y se tapa al abrirlo, salvo durante una llamada. Lo mismo pasa en Android 13 o anterior con un marcador predeterminado que no sea el del sistema.
- Un teclado se puede seguir usando sobre otras aplicaciones aunque no quede otro y esté bloqueado: solo se tapa su propia pantalla.
- Sin el permiso de acceso al uso no se puede medir el tiempo. Hasta que vuelva, se bloquean las aplicaciones con límite y, si hay límite total, todas menos las siempre permitidas.
- Al actualizarse, Couto se cierra y vuelve a arrancar. Mientras tanto no cuenta el tiempo ni muestra sus pantallas, pero lo que ya estaba bloqueado sigue bloqueado.
- Si una versión publicada falla al arrancar, Couto busca antes que nada otra que la arregle. [No cubre todos los fallos](docs/RELEASING.md#si-una-versión-falla-al-arrancar), y Android no permite volver a la anterior.
- Si la aplicación falla tres veces en 5 minutos, suelta la pantalla de bloqueo durante 30 minutos para no dejar el móvil inservible. Las demás restricciones siguen y queda un aviso.

## Lo que Couto no hará

- Esconderse: siempre está visible y explica qué límites hay.
- Leer mensajes, ni grabar la pantalla, la cámara o el micrófono.
- Bloquear las llamadas de emergencia, el marcador o los Ajustes.

## Requisitos

- Android 11 o superior.
- Un móvil recién restablecido, sin cuentas, y un ordenador con `adb`.

Los pasos están en [docs/SETUP.md](docs/SETUP.md).

## Desarrollo

Hace falta un JDK 17 o superior y el SDK de Android 35.

```bash
./gradlew test lint assembleDebug
node --test .github/scripts/next-version.test.mjs
```

- `engine/`: reglas en Kotlin puro, sin dependencias de Android.
- `app/`: aplicación Android.

Cada fichero guardado lleva un número de versión. Si cambias lo que contiene, aunque solo sea un campo o un valor nuevos, añade una migración a su `Format`, que sube la versión, y un fichero real de la versión anterior en `app/src/test/resources/formats`. Una aplicación anterior a los datos los lee si puede, pero no los modifica.

La variante de desarrollo acepta órdenes por `adb`. Ninguna otra aplicación puede enviarlas:

```bash
adb shell am broadcast -a lock -n io.github.mateof.couto/.debug.DebugCommandReceiver
```

| Orden | Parámetros |
|---|---|
| `state`, `snapshot`, `notices`, `essentials`, `controllable` | |
| `setup` | `--es pin 123456 --es code ABCD-EFGH-JKLM-NPQR` |
| `total` | `--ei minutes 60` |
| `limit` | `--es app paquete --ei minutes 30` |
| `access` | `--es app paquete --es access ALWAYS`, `ALLOWED` o `BLOCKED` |
| `schedule` | `--es start 22:00 --es end 07:00 --es app uno,dos` |
| `extra` | `--ei minutes 15`, y `--es app paquete` si es para una sola |
| `receive-lock` | `--es id identificador` |
| `notices-add` | `--ei count 40`: añade avisos de intentos de PIN fallidos |
| `update-server` | `--es url http://10.0.2.2:8000`: busca las versiones en ese servidor en lugar de GitHub. Sin parámetros, vuelve a GitHub |
| `update-crash` | `--ei versionCode 2000`: esa versión falla al arrancar. Con 0, deja de fallar |
| `update-check`, `update-now`, `update-soon`, `update-status` | |
| `rules-clear`, `lock`, `unlock`, `release`, `release-status`, `crash` | |
| `locked-crash` | `--ei count 2`: falla esas veces antes del primer desbloqueo, 8 segundos después de cada arranque |
| `break-speaker` | Simula que la alarma no puede sonar. Con `--ez isBroken false`, deja de simularlo |
| `refuse-resume` | `--es app paquete`: simula que Android no la reactiva. Sin parámetros, deja de simularlo |
| `abandon` | Deja de ser administrador sin deshacer nada. Solo para pruebas |

Con `--ei delaySeconds 10` se retrasan. El resultado sale en `adb logcat -s CoutoDebug`.

Las versiones se publican solas al mezclar en `main`: [docs/RELEASING.md](docs/RELEASING.md).

## Licencia

[GPL-3.0](LICENSE).
