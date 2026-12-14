# Compilar el APK

No pude compilarlo en mi entorno (no hay Android SDK y no se podía descargar). Dos caminos:

## A. GitHub Actions (recomendado)

1. Sube el repositorio a GitHub.
2. Pestaña Actions → "APK Android" → Run workflow.
3. Descarga el artefacto `app-pesca-debug-apk` e instálalo en el teléfono (permitir apps de origen desconocido).

## B. En tu equipo

Requisitos: Node 22, JDK 17, Android Studio (SDK 34).

```bash
npm ci
npm run build
cd app && npx cap sync android
cd android && ./gradlew assembleDebug
# APK: app/android/app/build/outputs/apk/debug/app-debug.apk
```

## Qué probar en el teléfono

- Permisos de ubicación, cámara y notificaciones.
- Crear un viaje a 2 días y confirmar que el aviso llega con la app cerrada (Android puede pedir permitir "alarmas exactas").
- Modo avión: abrir un spot y ver la marea (se calcula en el teléfono).
- Compartir una tarjeta y revisar que la imagen no tenga GPS (por ejemplo, con una app de EXIF).

## Firma para publicar

```bash
keytool -genkey -v -keystore app-pesca.jks -alias app-pesca -keyalg RSA -keysize 2048 -validity 10000
```

Guarda el `.jks` y las contraseñas fuera del repositorio (secretos de GitHub o un gestor de contraseñas).
