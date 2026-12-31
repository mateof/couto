# Publicar una versión

Cada mezcla en `main` publica una versión. No hay que cambiar ningún número a mano.

## Cómo se elige la versión

`.github/scripts/next-version.mjs` busca la última etiqueta `vX.Y.Z` y las PR mezcladas desde entonces. Se aplica el nivel más alto que encuentre:

| Etiqueta de la PR | Sube |
|---|---|
| `release:major` | mayor |
| `release:minor` | minor |
| `release:fix`, `bug` o `dependencies` | fix |
| Ninguna de ellas, o un commit sin PR | minor |

- Sin etiquetas de versión previas, se publica `0.1.0`.
- `versionCode = mayor * 1000000 + minor * 1000 + fix`. Falla si minor o fix pasan de 999.
- Pon la etiqueta **antes** de mezclar: se lee al publicar.
- Si se mezclan varias PR muy seguidas, pueden salir juntas en una sola versión.
- Si una publicación falla, la siguiente incluye también sus cambios.

## Qué se publica

- `couto.apk`, firmado.
- `update.json`, con `version`, `versionCode`, `sha256` y `url`. Lo lee la actualización automática.

**No borres ni cambies esos nombres ni sus ficheros**: los móviles los buscan en `releases/latest/download/update.json`. Tampoco marques una versión como *pre-release* si quieres que llegue a los móviles.

## Cómo se actualizan los móviles

1. Couto lee `update.json` cada 6 horas, o al tocar «Buscar actualizaciones» en «Para padres», «Actualizaciones».
2. Si `versionCode` es mayor que el instalado, descarga `couto.apk`, de 64 MB como mucho. Por su cuenta, con una red sin límite de datos, o con cualquiera si pasan 3 días sin ella. Con «Actualizar ahora», o si se pide desde Trebello, con cualquiera.
3. Comprueba el SHA-256, el paquete, que la versión sea la anunciada y que la firma sea la misma que la de la aplicación instalada. Si algo no cuadra, borra el fichero.
4. Instala sin preguntar, con la pantalla apagada y sin llamadas en curso. Si lo pide un adulto, no espera a la pantalla. Si hay una llamada, la deja descargada y se instala sola después, ya con la pantalla apagada. En modo perdido no descarga ni instala nada hasta que termina.
5. Couto se cierra, se sustituye y vuelve a arrancar solo. Las reglas, los bloqueos y el vínculo se conservan.

Si una versión falla, se vuelve a intentar a la hora, a las 2, a las 4 y así hasta cada 3 días. Los fallos de red o de espacio se reintentan antes, a partir de 15 minutos, y una descarga cortada sigue donde se quedó. Una versión nueva empieza de cero. El motivo se ve en «Actualizaciones».

### Si una versión falla al arrancar

Si Couto se cierra por un fallo 2 veces en menos de 1 hora, al volver a arrancar busca una versión nueva antes de iniciar lo demás, sin esperar las 6 horas. Si la hay, la descarga con cualquier red y la instala sin esperar a la pantalla apagada, solo a que no haya una llamada. Es lo único que se instala también en modo perdido. Lo repite como mucho cada 15 minutos, mientras siga fallando. Si Android rechaza esa versión, espera cada vez más, como en una actualización normal. Si nada lo arranca antes, Android vuelve a intentarlo entre 15 y 30 minutos después.

Couto no vigila mientras tanto, 4 segundos como mucho: con 5, Android avisa de que no responde. Si la descarga no cabe en ese tiempo y Couto vuelve a caer, sigue donde se quedó en el siguiente intento. Con una red lenta puede necesitar varios. La versión nueva empieza su propia cuenta de fallos, así que el bloqueo vuelve con ella.

No cubre estos casos:

- La versión falla en la propia actualización, en lo que usa para actualizarse o antes de llegar a ella.
- Los cierres están más separados, o la aplicación se queda colgada sin cerrarse.
- El móvil no tiene conexión o espacio, o la versión nueva tampoco se puede instalar.

### Retirar y probar versiones

- **Para retirar una versión**, borra su *release*. Los móviles que aún no la hayan instalado la olvidan en la siguiente comprobación. Los demás necesitan una versión con un número mayor: Android no permite volver a una anterior.
- Una versión instalada no admite `adb`. **Si una versión rompe la actualización, no hay forma de arreglarla a distancia**: prueba antes a actualizar desde la anterior.
- `update.json` y `couto.apk` deben salir de la misma publicación. Cambiar la clave de firma impide actualizar.

## Clave de firma

Sin la clave, el workflow falla y dice qué secreto falta. Créala una sola vez, fuera del repositorio:

```bash
keytool -genkeypair -v \
  -keystore couto-release.jks \
  -alias couto \
  -keyalg RSA -keysize 4096 -validity 10000
```

**Guarda una copia segura fuera de GitHub.** Si se pierde la clave, los móviles no podrán actualizarse y habrá que restablecerlos.

En **Settings > Environments**, crea el environment `release`, limítalo a la rama `main` y añade estos secretos:

| Secreto | Valor |
|---|---|
| `KEYSTORE_BASE64` | El fichero `.jks` en base64 (`base64 < couto-release.jks`) |
| `KEYSTORE_PASSWORD` | Contraseña del almacén |
| `KEY_ALIAS` | `couto` |
| `KEY_PASSWORD` | Contraseña de la clave |

## Firmar en local

```bash
export KEYSTORE_FILE=/ruta/a/couto-release.jks
export KEYSTORE_PASSWORD=... KEY_ALIAS=couto KEY_PASSWORD=...
VERSION_NAME=0.1.0 VERSION_CODE=1000 ./gradlew assembleRelease
```

También valen las propiedades `-PversionName` y `-PversionCode`. Sin versión se usa `0.0.0-dev`, y sin `KEYSTORE_FILE` el APK sale sin firmar.
