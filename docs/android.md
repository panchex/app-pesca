# Android: compilar, firmar e instalar

App nativa en Kotlin con Jetpack Compose (MVVM). Dos módulos Gradle:

- `core`: Kotlin/JVM puro. Motor de mareas, sol y luna, normativa, spots, capturas, viajes, alertas, clima (Open-Meteo), respaldo, mapas. Pruebas JUnit sin emulador.
- `app`: interfaz Compose, Room, DataStore, WorkManager, CameraX, MapLibre Native, FusedLocationProvider, Ktor.

## Requisitos

- JDK 17.
- Android SDK con plataforma 35 y build-tools (Android Studio los instala solo).

## Comandos

```bash
# Solo el núcleo (no necesita Android SDK)
./gradlew :core:test -PskipApp=true

# APK debug (necesita Android SDK)
./gradlew :app:assembleDebug
# Resultado: app/build/outputs/apk/debug/app-debug.apk

# Instalar en un teléfono conectado por USB con depuración activada
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

El APK debug tiene el id `cl.apppesca.app.debug`, así que convive con el release.

## Mapas

La dirección del servidor de paquetes de mapa se puede fijar al compilar (`MAPS_BASE_URL=https://... ./gradlew :app:assembleDebug`) o escribirla después en la app, en Más › Mapas offline. Ver `docs/mapas.md`.

## Firma del release

1. Crea el keystore una sola vez, fuera del repo:

   ```bash
   keytool -genkeypair -v -keystore ~/app-pesca-release.jks -alias app-pesca -keyalg RSA -keysize 4096 -validity 10000
   ```

   Guarda una copia del archivo y de las claves en un lugar seguro: si se pierde, no podrás publicar actualizaciones con la misma firma.

2. Local:

   ```bash
   export ANDROID_KEYSTORE_PATH=~/app-pesca-release.jks
   export ANDROID_KEYSTORE_PASSWORD=...  ANDROID_KEY_ALIAS=app-pesca  ANDROID_KEY_PASSWORD=...
   ./gradlew :app:assembleRelease
   ```

3. GitHub Actions (`.github/workflows/android.yml`): en el repositorio, Settings › Secrets and variables › Actions, crea estos Secrets:

   | Secret | Valor |
   |---|---|
   | `ANDROID_KEYSTORE_BASE64` | salida de `base64 -w0 ~/app-pesca-release.jks` |
   | `ANDROID_KEYSTORE_PASSWORD` | clave del keystore |
   | `ANDROID_KEY_ALIAS` | `app-pesca` |
   | `ANDROID_KEY_PASSWORD` | clave de la llave |

   Y, si quieres, la variable (no secreta) `MAPS_BASE_URL`.

   - Cada push compila el APK debug y lo deja como artifact `app-pesca-debug`.
   - Al subir un tag `v*` (por ejemplo `git tag v0.1.0 && git push --tags`) además compila el release firmado (`app-pesca-release`). El keystore se decodifica en una carpeta temporal del runner y se borra al final.

## Permisos que pide la app

Ubicación (al crear un spot o una captura), cámara (al tomar una foto), notificaciones (Android 13+, desde Ajustes) e internet. No hay anuncios ni analítica.

## Decisiones técnicas

- Room guarda columnas para buscar y el modelo completo de `core` como JSON; el respaldo usa el mismo formato.
- Recordatorios y alertas con WorkManager: pueden llegar con algunos minutos de diferencia (no se usan alarmas exactas, que piden un permiso especial).
- Las fotos se vuelven a codificar en JPEG al importarlas: se pierde todo el EXIF, GPS incluido. Antes se lee la hora de la foto.
- `allowBackup=false`: los datos no se suben al respaldo de Google; el respaldo es el .zip que exporta el usuario.
