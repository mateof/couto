# Preparar un móvil

> **Restablecer el móvil borra todo su contenido**: fotos, mensajes, aplicaciones y cuentas. Haz antes una copia de seguridad.

> **La versión publicada todavía no incluye un botón para liberar el móvil.** Una vez preparado, Couto solo se quita restableciéndolo de fábrica desde los Ajustes. Por ahora, úsala solo en un emulador o en un móvil de pruebas.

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

6. Abre Couto. Debe decir «Couto gestiona este móvil».
7. Desactiva la depuración USB y añade las cuentas que necesites.

## Si algo falla

| Mensaje | Qué hacer |
|---|---|
| `there are already some accounts on the device` | Quita todas las cuentas o restablece el móvil |
| `there are already several users on the device` | Quita los demás usuarios y perfiles |
| Couto dice «Falta preparar este móvil» | Repite el paso 5 y lee la respuesta |

## Quitar Couto

- **Versión publicada:** restablece el móvil de fábrica. Está previsto un botón «Liberar» protegido con PIN.
- **Variante de desarrollo:** quita las restricciones, reactiva las aplicaciones y deja de ser administrador con esta orden. Después se puede desinstalar.

  ```bash
  adb shell am broadcast -a release -n io.github.mateof.couto/.debug.DebugCommandReceiver
  adb uninstall io.github.mateof.couto
  ```

La variante de desarrollo y la publicada tienen el mismo identificador y distinta firma: no se puede instalar una encima de la otra.
