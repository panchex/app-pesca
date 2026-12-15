# App de pesca (Android)

App de pesca recreativa para el sur de Chile: spots privados, capturas con entorno automático (marea, luna, viento y oleaje), normativa con fecha, viajes, alertas y respaldo local. Kotlin + Jetpack Compose, local first, sin servidor en Fase 1.

- `core/`: lógica pura en Kotlin con pruebas JUnit (`./gradlew :core:test -PskipApp=true`).
- `app/`: interfaz Android (`./gradlew :app:assembleDebug`, necesita Android SDK).
- `tools/`: pipeline Python de marea (UTide, UHSLC 684), candidatos de spots desde OpenStreetMap, normativa y mapas.
- `data/`: datos empaquetados. Todo lo que no es real está marcado "EJEMPLO, NO REAL" o "POR VALIDAR".
- `docs/`: marea, mapas, Android, licencias, correo al SHOA.

Versiones: `git tag -a v0.2.0 -m "…" && git push origin v0.2.0` publica una GitHub Release firmada; la app instalada la baja sola al abrirse y abre el instalador (ver `docs/android.md`).

Ver `ENTREGA.md` para el estado, lo pendiente y lo que no se pudo probar.

Avisos: no es un servicio de rescate; la marea es una predicción, no ayuda a la navegación; verifica la norma vigente de Sernapesca.
