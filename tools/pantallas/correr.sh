#!/usr/bin/env bash
# Corre el recorrido de pantallas de muestra (app/src/androidTest/.../PantallasTest.kt) en el emulador
# conectado y baja los PNG a ./pantallas. Lo usa el workflow "pantallas"; también sirve con un emulador local.
# Requiere: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
set -u
PKG=cl.apppesca.app.debug
adb wait-for-device
adb install -r -g app/build/outputs/apk/debug/*.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/*.apk
# Ubicación del emulador junto a los spots de ejemplo (EJEMPLO, NO REAL). Varias veces para que el GPS la tome.
for i in 1 2 3; do adb emu geo fix -72.8880 -41.4880; sleep 1; done
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb shell am instrument -w -e class cl.apppesca.app.PantallasTest "$PKG.test/androidx.test.runner.AndroidJUnitRunner" | tee instrument.log
adb logcat -d -s AppPescaPantallas:* AndroidRuntime:E > logcat.txt || true
rm -rf pantallas && mkdir -p pantallas
adb pull "/sdcard/Android/data/$PKG/files/pantallas/." pantallas/ || true
cp instrument.log logcat.txt pantallas/ 2>/dev/null || true
ls -la pantallas
