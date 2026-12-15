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

- **En línea:** OpenFreeMap (estilo liberty). Se puede apagar en Ajustes › Mapa; apagado, MapLibre no usa la red y muestra solo lo descargado. Al usarlo, el servidor ve qué zona se mira (nunca los spots, que se dibujan en el teléfono).
- **Sin conexión:** Más › Mapas sin conexión. Lista región › provincias generada en Actions desde OpenStreetMap (`tools/maps/build_zones.py`, Overpass). Cada región o provincia es una descarga iniciada por el usuario con `OfflineManager` de MapLibre, dentro del límite de OpenFreeMap (≤ 3.000 teselas, ≤ 50 MB, ≤ 4 pedidos en paralelo, User-Agent propio). El zoom máximo se calcula para no pasar el límite: una región trae menos detalle que una provincia.
- **Respaldo:** si el estilo no carga (sin red ni descargas), se usa el mapa básico de Chile incluido en el APK.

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

   - Cada push compila el APK debug y lo deja como artifact `app-pesca-debug`. En `main` además lo publica como pre-release `debug-latest`, con link directo: `https://github.com/<owner>/<repo>/releases/download/debug-latest/app-pesca-debug.apk`. El APK de prueba (`cl.apppesca.app.debug`, versión `0.1.<run>-prueba`) **sí se autoactualiza**: lee `debug-latest/update.json` y avisa de cada build nuevo. Para que una versión se instale sobre otra, el debug se firma con `config/debug-test.keystore`, una llave de prueba pública en el repo (contraseña `android`). Esa llave **no** sirve para el release, que usa la de Secrets. Quien tenga instalado un debug firmado con otra llave debe desinstalarlo una vez.
   - Al subir un tag `vX.Y.Z` (por ejemplo `git tag v0.2.0 && git push origin v0.2.0`) además compila el release firmado, crea la GitHub Release con el APK y `update.json`, y lo deja como artifact `app-pesca-release`. El keystore se decodifica en una carpeta temporal del runner y se borra al final.

## Actualización desde GitHub

La app release revisa, al abrirse (como máximo cada 6 horas) y con el botón de Ajustes, la última GitHub Release del repositorio:

1. Lee `https://github.com/<owner>/<repo>/releases/latest/download/update.json` (lo genera el job de release).
2. Compara el `versionCode` publicado con el instalado. El código sale del tag: `vMAYOR.MENOR.PARCHE` → `MAYOR*1000000 + MENOR*1000 + PARCHE` (v0.2.0 = 2000). Un tag con otro formato hace fallar el job.
3. Si es mayor, descarga el APK sola, sin preguntar y con progreso visible (se puede seguir usando la app), solo desde las releases del mismo repo; comprueba tamaño y SHA-256 y abre el instalador de Android apenas termina. Si el instalador se cancela, la próxima vez que se abre la app no se vuelve a bajar: ofrece Instalar.

Condiciones:

- **Android siempre pide confirmar la instalación.** No existe instalación silenciosa para una app fuera de Play Store. La primera vez además pide activar «Permitir de esta fuente» para App de pesca; al volver de Ajustes con el permiso dado, el instalador se abre solo.
- **El repositorio debe ser público**: sin token no se pueden descargar releases de un repo privado, y no se incrusta ningún token en el APK.
- **Todas las versiones con la misma llave.** Si cambias el keystore, Android rechaza instalar encima y hay que desinstalar (se pierden los datos locales salvo que exportes el respaldo antes).
- El build release y el APK de prueba se actualizan cada uno desde su canal: el release desde la última GitHub Release y el debug (`cl.apppesca.app.debug`) desde `debug-latest`. No se instalan uno encima del otro.
- El repo sale de `GITHUB_REPOSITORY` al compilar en Actions. Para fijarlo a mano: `updates.repo` en `config/app-config.json` (ej. `"tu-usuario/app-pesca"`) o la variable `UPDATE_REPO` al compilar.
- Las notas de la versión son el mensaje del tag anotado: `git tag -a v0.2.0 -m "Arreglos del mapa"`.

## Permisos que pide la app

Ubicación (al crear un spot o una captura), cámara (al tomar una foto), notificaciones (Android 13+, desde Ajustes), internet e «instalar apps desconocidas» (solo para instalar actualizaciones propias desde GitHub). No hay anuncios ni analítica.

## Decisiones técnicas

- Room guarda columnas para buscar y el modelo completo de `core` como JSON; el respaldo usa el mismo formato.
- Recordatorios y alertas con WorkManager: pueden llegar con algunos minutos de diferencia (no se usan alarmas exactas, que piden un permiso especial).
- Las fotos se vuelven a codificar en JPEG al importarlas: se pierde todo el EXIF, GPS incluido. Antes se lee la hora de la foto.
- `allowBackup=false`: los datos no se suben al respaldo de Google; el respaldo es el .zip que exporta el usuario.
