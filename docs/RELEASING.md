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
- `update.json`, con `version`, `versionCode`, `sha256` y `url`. Lo usará la actualización automática, que está prevista.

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
