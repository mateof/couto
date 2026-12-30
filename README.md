# Couto

[English](README.en.md)

Control parental para Android que la familia gestiona desde [Trebello](docs/PRIVACY.md#trebello). «Poñer couto» es poner límites en gallego.

> **Estado: en desarrollo.** Esta versión solo prepara el móvil y comprueba que Couto es su administrador. Todavía no aplica límites. No la instales en el móvil de tu hija o hijo.

## Qué hace hoy

- Se instala como administrador del dispositivo (*Device Owner*), sin root. Así no se puede desinstalar desde el móvil.
- Muestra si el móvil está preparado, en castellano, gallego e inglés.
- Mantiene un servicio con una notificación visible, también después de reiniciar.

El código ya incluye la suspensión de aplicaciones, la pantalla de bloqueo y la liberación del móvil, pero en esta versión solo se pueden usar desde la variante de desarrollo.

## Previsto

- Límite diario total y por aplicación, y horarios.
- PIN para padres y aviso por intentos fallidos.
- Gestión de varios dispositivos desde una app de Trebello.
- Bloqueo remoto, petición de más tiempo, ubicación y mensajes.
- Actualización automática desde las versiones publicadas.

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

La variante de desarrollo acepta órdenes por `adb`. Ninguna otra aplicación puede enviarlas:

```bash
adb shell am broadcast -a lock -n io.github.mateof.couto/.debug.DebugCommandReceiver
```

Órdenes: `status`, `essentials`, `suspend` y `resume` (con `--es packages uno,dos`), `restrict`, `lock`, `unlock` y `release`. Con `--ei delaySeconds 10` se retrasan. El resultado sale en `adb logcat -s CoutoDebug`.

Las versiones se publican solas al mezclar en `main`: [docs/RELEASING.md](docs/RELEASING.md).

## Licencia

[GPL-3.0](LICENSE).
