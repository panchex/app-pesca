# Instrucciones para agentes que trabajan en este repo

Dos agentes trabajan aquí a la vez y GitHub (`panchex/app-pesca`) es el único puente entre ellos:

- **Agente app**: trabaja en un sandbox en la nube, sin acceso a la red del dueño. Hace la app Android.
- **Agente LXC**: trabaja dentro de un contenedor LXC en el Proxmox del dueño. Hace el servidor de la Fase 2 y la infraestructura. Su guía de arranque es `docs/HANDOFF-LXC.md`.

El estado del proyecto está en `docs/ESTADO.md`. El documento de implementación (requisitos RF-1 a RF-29, arquitectura, infraestructura) es privado del dueño y no está en el repo: lo que haga falta de él se copia aquí sin datos de su red.

## Quién toca qué

| Carpeta | Dueño | El otro agente |
|---|---|---|
| `app/`, `core/`, `tools/`, `data/`, `config/`, `gradle/`, archivos Gradle, `.github/workflows/android.yml` y `ci.yml` | agente app | no toca; si necesita algo, lo pide por PR o issue |
| `server/`, `infra/`, `.github/workflows/server.yml` (si se crea), `docs/server*.md`, `docs/infra*.md` | agente LXC | no toca |
| `CLAUDE.md`, `README.md`, `.env.example`, `.gitignore`, `docs/ESTADO.md`, `docs/HANDOFF-LXC.md`, el contrato de la API (`server/openapi.yaml` cuando exista) | compartido | solo por pull request, con el cambio explicado |

## Flujo de git

1. Antes de empezar y antes de cada push: `git pull --rebase origin main`.
2. Cambios dentro de tus carpetas: commit directo a `main` está bien si son chicos y pasan las pruebas.
3. Cambios grandes o en archivos compartidos: rama `app/<tema>` o `lxc/<tema>` y pull request a `main`. No se hace merge del PR del otro agente: lo revisa o lo mergea el dueño.
4. Nunca `git push --force` a `main`. Nunca reescribas historia ya subida.
5. Mensajes de commit en español, primera línea corta que diga qué cambia para quien usa la app o el servidor.
6. Un push a `main` que toque `app/`, `core/`, `data/` u otras carpetas de la app publica una versión de prueba nueva y el teléfono del dueño la baja sola (unos 69 MB). Por eso `android.yml` ignora `server/**`, `infra/**`, `docs/**` y los `.md`. No agregues commits a carpetas de la app solo para probar.

## Reglas que no se negocian

- Sin secretos en el repo: claves, tokens, contraseñas, keystores, IPs internas, nombres de host internos y dominios privados van en `.env` u otros archivos fuera de git. El repo es **público**.
- No inventar datos. Marea, normativa, vedas, coordenadas de spots, precios y especies vienen de una fuente real o quedan marcados `EJEMPLO, NO REAL`.
- No subir tablas del SHOA.
- Privacidad: el punto real de un spot nunca sale del teléfono. El servidor solo recibe el punto que el usuario elige publicar (dentro de 200 m del real). Fotos sin EXIF. Todo privado por defecto.
- Cada fuente externa va detrás de un adaptador con la misma interfaz.
- No declarar que algo funciona sin haberlo probado. Si no se pudo probar, se dice.
- Licencia MIT, sin anuncios ni analítica.

## Comandos

```bash
./gradlew :core:test -PskipApp=true          # núcleo Kotlin, sin Android SDK
./gradlew :app:assembleDebug                 # APK (necesita Android SDK; en Actions sí)
python3 -m pytest -q tools/tests             # herramientas Python
```
