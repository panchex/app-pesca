# Traspaso al agente del LXC

Eres el agente que trabaja dentro de un contenedor LXC en el Proxmox del dueño. Tu trabajo es preparar el servidor de la Fase 2 (base de datos, API y servidor de mapas). El otro agente hace la app Android desde un sandbox en la nube que **no ve la red del dueño**. Se coordinan solo por este repositorio de GitHub. Lee primero `CLAUDE.md` (reglas y quién toca qué) y `docs/ESTADO.md` (estado actual).

## 1. Lo que asumo de la red del dueño (sin datos reales)

Este repo es público: no escribas aquí IPs, nombres de host, VLAN, dominios ni subdominios. Pídeselos al dueño y guárdalos en `.env` o en `infra/local/` (ignorado por git).

- Hay un Proxmox con varios LXC y un proxy de borde (Caddy) que ya publica servicios propios del dueño. La entrada desde internet es un **túnel de Cloudflare**: Cloudflare termina el HTTPS y le entrega al borde por el **puerto 80**. El borde no escucha en 443 ni necesita certificado propio. Android exige HTTPS, y lo da Cloudflare. Nunca abras un puerto directo a internet.
- El LXC de la app ya tiene firewall: todo bloqueado salvo SSH desde la red del dueño y los puertos de la app **solo desde el borde**. No abras otros puertos sin pedírselo.
- El dueño separa redes por VLAN. Hay una VLAN administrativa y otra reservada para empresa; **no pongas servicios de la app en ninguna de esas dos** sin que él lo diga. La recomendación es una VLAN propia para aplicaciones públicas. Él decide.
- El plan de producción del documento son cinco LXC separados (api, db, fotos, mensajería, respaldo). Para empezar puedes trabajar en un solo LXC, pero deja cada pieza configurable por variable (`DATABASE_URL`, rutas, puertos) para separarlas después sin tocar código.
- Discos: los discos virtuales van en el disco giratorio grande; el NVMe del servidor se considera dañado. Confírmalo con el dueño antes de crear volúmenes.
- El dueño maneja el acceso SSH al Proxmox. Tú trabajas dentro del LXC que te dio.
- No sé la distribución del LXC. Los comandos de abajo suponen Debian o Ubuntu; adapta si es otra.

## 2. Conectar git

Usa una **deploy key** con escritura, limitada a este repo. No uses la cuenta del dueño ni un token amplio.

```bash
ssh-keygen -t ed25519 -C "lxc-app-pesca" -f ~/.ssh/app_pesca_deploy -N ""
cat ~/.ssh/app_pesca_deploy.pub    # el dueño la pega en GitHub › panchex/app-pesca › Settings › Deploy keys › Add deploy key, con «Allow write access»
cat >> ~/.ssh/config <<'EOF'
Host github-app-pesca
  HostName github.com
  User git
  IdentityFile ~/.ssh/app_pesca_deploy
  IdentitiesOnly yes
EOF
git clone git@github-app-pesca:panchex/app-pesca.git
cd app-pesca
git config user.name "Agente LXC"
git config user.email "<correo que diga el dueño, o el noreply de GitHub>"
```

Alternativa si el dueño prefiere: token *fine-grained* con acceso solo a `panchex/app-pesca`, permiso Contents: lectura y escritura (y Pull requests si vas a abrir PR). Guárdalo en el gestor de credenciales de git, nunca en el repo.

## 3. Cómo trabajar sin pisar al otro agente

- Tus carpetas: `server/` e `infra/` (créala). No toques `app/`, `core/`, `tools/`, `data/` ni los workflows de Android.
- Siempre `git pull --rebase origin main` antes de empezar y antes de cada push.
- Commits chicos dentro de tus carpetas pueden ir directo a `main`. Lo que toque archivos compartidos (`CLAUDE.md`, `README.md`, `.env.example`, `.gitignore`, `docs/ESTADO.md`, el contrato de la API) va en una rama `lxc/<tema>` con pull request.
- Tus commits no disparan la compilación del APK (el workflow ignora `server/**`, `infra/**` y `docs/**`). Si agregas CI del servidor, hazlo en `.github/workflows/server.yml` con `paths: ["server/**"]`.
- El contrato entre app y servidor es un archivo OpenAPI en `server/openapi.yaml`. Créalo tú; cualquier cambio de contrato va por PR para que el agente app lo vea.
- Para avisarle algo al otro agente: un issue en GitHub o una nota en el PR. No hay otro canal.

## 3b. Sincronización automática con GitHub (sin abrir puertos)

Ninguna de las dos opciones abre puertos: el LXC sale a GitHub, GitHub nunca entra al LXC.

**Opción simple (recomendada mientras el repo sea público): timer de systemd con `git pull`.**

```ini
# /etc/systemd/system/app-pesca-sync.service
[Unit]
Description=Sincroniza app-pesca desde GitHub y redespliega si hubo cambios
[Service]
Type=oneshot
User=<usuario del servicio>
WorkingDirectory=<ruta del clon>
ExecStart=<ruta del clon>/infra/sync.sh

# /etc/systemd/system/app-pesca-sync.timer
[Timer]
OnBootSec=2min
OnUnitActiveSec=2min
[Install]
WantedBy=timers.target
```

`infra/sync.sh` (créalo) hace `git fetch`, compara `HEAD` con `origin/main`, y solo si cambió algo en `server/` o `infra/` hace `git merge --ff-only`, instala dependencias, corre migraciones y reinicia la API. Si el merge no es *fast-forward* (alguien editó el clon a mano), no toca nada y deja un error en el log. El clon de despliegue debe ser distinto del clon donde trabajas, para que tus cambios sin subir no choquen con el pull.

**Opción con más control: runner self-hosted de GitHub Actions en el LXC.** El runner mantiene una conexión saliente con GitHub y corre un workflow `deploy.yml` en cada push a `main` que toque `server/**` o `infra/**`. **No lo instales mientras el repo sea público**: GitHub advierte que en un repo público cualquiera puede abrir un pull request que ejecute código en tu runner. Si se usa, que el workflow corra solo con `on: push` a `main` (nunca con `pull_request`) y que el runner sea un usuario sin sudo, limitado a ese servicio.

## 3c. Si el dueño vuelve el repo privado

El dueño quiere sacarlo de público cuando esto esté listo. Nada de esto se ha cambiado todavía. Lo que pasa:

- **Se rompe la autoactualización de la app y el link de la versión de prueba.** La app y el link directo bajan `update.json` y el APK desde las Releases de este repo sin autenticarse. Con el repo privado, GitHub responde 404 y la app no encuentra versiones nuevas.
- **Siguen funcionando:** la deploy key del LXC y el agente app (que tiene su propio acceso). Las Actions también, pero en un repo privado de cuenta gratis tienen un tope de minutos al mes (2.000 al hacer este documento) y cada compilación del APK toma unos 5 minutos.

Salidas (las implementa el agente app, no el LXC):

1. **Repo público aparte solo para los APK** (por ejemplo `panchex/app-pesca-releases`, sin código). El workflow de este repo publica ahí las Releases con un token *fine-grained* limitado a ese repo, guardado en los Secrets. En la app solo cambia `UPDATE_REPO`. Es la salida más simple y no depende de que el servidor de la casa esté encendido.
2. **Servir `update.json` y el APK desde el servidor del dueño** por HTTPS. La app necesita un adaptador nuevo de origen de actualizaciones y las actualizaciones dependen de que el servidor esté en línea.

Las versiones ya instaladas buscan en este repo. Antes de pasarlo a privado hay que publicar una versión que ya apunte al origen nuevo y esperar a que el teléfono la instale.

## 4. Qué preparar

### Puertos y rutas (fijados)

| Servicio | Puerto en el LXC | Ruta pública | Qué sirve |
|---|---|---|---|
| API Fastify | `8080` (`API_PORT`) | `/api/*` | La API. Las rutas de Fastify llevan el prefijo `/api` (por ejemplo `/api/salud`; el esqueleto actual usa `/salud`, cámbialo), así el borde no recorta nada |
| Servidor de archivos estático | `8081` (`FILES_PORT`) | `/mapas/*` y `/updates/*` | Archivos `.pmtiles` y, si se usa, `update.json` y el APK. La raíz del servidor tiene las carpetas `mapas/` y `updates/`, así el borde tampoco recorta |

Cualquier otra ruta responde 404 en el borde. Ambos servicios escuchan en la interfaz que da al borde, no en todas, y el firewall solo deja entrar desde el borde.

El servidor de archivos debe responder rangos HTTP (`206 Partial Content`). Caddy `file_server` o nginx lo hacen de serie. Comprueba la cadena completa (Cloudflare → borde → LXC):
`curl -sI -H "Range: bytes=0-16383" https://<subdominio>/mapas/<archivo>.pmtiles` debe dar `206` con `Content-Range`. En el borde no comprimas `/mapas` ni `/updates` (la compresión rompe los rangos).

Límite a tener en cuenta: el plan gratis de Cloudflare corta los cuerpos de petición sobre 100 MB. Las subidas a la API (fotos, respaldos) deben quedar bajo eso, o subirse por partes.

### 4.1 PostgreSQL con PostGIS

Instalación nativa en el LXC (el documento no usa Docker; `server/docker-compose.dev.yml` es solo para desarrollo en un PC):

```bash
sudo apt update && sudo apt install -y postgresql postgis
sudo -u postgres createuser --pwprompt app_pesca
sudo -u postgres createdb -O app_pesca app_pesca
sudo -u postgres psql -d app_pesca -c "CREATE EXTENSION IF NOT EXISTS postgis;"
psql "$DATABASE_URL" -f server/migrations/001_init.sql
```

- Escucha solo en la red interna o en localhost. Ajusta `pg_hba.conf` para aceptar solo desde la API.
- `server/migrations/001_init.sql` es un esqueleto **no probado**. Pruébalo, corrígelo y pon una herramienta de migraciones (por ejemplo `node-pg-migrate` o SQL numerado con una tabla de versión).
- Respaldo: `pg_dump` diario dentro del contenedor de la base. El documento pide 7 diarios y 4 a 8 semanales, más copia externa cifrada (restic o rclone). Un respaldo que nunca se restauró no cuenta: prueba una restauración.

### 4.2 API: Node.js + Fastify

El documento pide **Node.js LTS con TypeScript y Fastify**, cola de tareas sobre la misma base (pg-boss, sin Redis) y contrato OpenAPI. El esqueleto actual (`server/src/server.js`) está en JavaScript y solo tiene `GET /salud`; pásalo a TypeScript.

Orden sugerido de la Fase 2 (requisitos del documento):

1. **RF-20 Cuentas:** correo y contraseña (Argon2id), luego OAuth con Google. Sin búsqueda de usuarios.
2. **RF-21 Respaldo en la nube:** sube el mismo JSON de respaldo que ya exporta la app (`core/.../backup`), con cuota por usuario en el servidor. Prueba gratis de 30 días; exportar sigue siendo gratis.
3. Fotos: archivos en disco accedidos solo por la API, JPEG sin EXIF, tope sugerido 5 GB por usuario.
4. Después: fichas públicas (RF-22), spots recibidos (RF-23), viajes compartidos (RF-24), gastos (RF-25), contacto de emergencia (RF-26), estadísticas (RF-27), «está picando» (RF-28). Pide al dueño el detalle de cada uno: está en su documento.

Reglas del servidor que no se negocian:

- Nunca guardes el punto real de un spot. Solo el punto que el usuario elige publicar.
- Las fichas públicas no muestran nombres de usuario; el servidor guarda el creador solo para borrar y moderar.
- Correo transaccional por proveedor externo (desde un servidor casero cae en spam). El proveedor lo elige el dueño.
- El aviso de emergencia (RF-26) **no es un servicio de rescate** y debe decirlo.

### 4.3 Servidor de mapas PMTiles (en conversación, sin decidir)

El dueño todavía no decide si aloja mapas propios. Su orden de preferencia es: su Proxmox, luego una nube con plan gratis, y si no, seguir con OpenFreeMap como hoy. Puedes dejar listo el servidor, pero **no cambies la app**: eso lo hace el agente app cuando el dueño decida.

Requisitos para que la app lo pueda usar:

- Archivos `.pmtiles` en `/mapas/`, servidos por el servidor estático del puerto 8081 con rangos HTTP (ver la tabla de puertos arriba).
- Que Cloudflare no rompa los rangos: no actives reglas de caché que reescriban `/mapas` sin comprobar antes que sigue dando `206`.
- Fuente de datos: extractos de Protomaps (OpenStreetMap, ODbL). Hay que mantener la atribución de OpenStreetMap.
- Herramienta: `pmtiles` (go-pmtiles). El script `tools/maps/extract_province.sh` ya extrae por rectángulo; las 16 regiones y 56 provincias con su rectángulo están en el asset `chile-zonas.json` de la pre-release `debug-latest`.
- Para la app conviene además un archivo de estilo y fuentes (glyphs) propios, para tener etiquetas de texto sin depender de OpenFreeMap. Coordínalo con el agente app por PR.

### 4.4 Variables de entorno

- Todas las claves en `.env` fuera de git. La plantilla es `.env.example` (sección «Fase 2»); si agregas variables, actualízala por PR, con valores vacíos.
- `.gitignore` ya ignora `.env`, `.env.*` (menos `.env.example`) y `server/data/`. Para configuración local de infraestructura usa `infra/local/` y agrégala a `.gitignore` en tu primer PR.

## 5. Qué no tocar

- Nada en `app/`, `core/`, `tools/`, `data/`, `config/` ni los workflows de Android.
- El keystore de la app y sus Secrets en GitHub: son del dueño.
- Las releases de GitHub (`debug-latest` y `v*`): la app instalada se actualiza desde ahí.
- Las VLAN administrativa y de empresa, el proxy de borde y otros contenedores del dueño: no los reconfigures; si hace falta un cambio, pídeselo a él.
- La migración de Proxmox que el dueño tiene pendiente (PVE 8 a 9): el documento recomienda terminarla y tener un respaldo completo antes de desplegar la Fase 2.

## 6. Al terminar cada sesión

Actualiza `docs/server.md` (crea el archivo) con qué quedó instalado, qué probaste y cómo, y qué falta. Sin IPs ni nombres internos.
