# Infraestructura del LXC

- `sync.sh` + `systemd/app-pesca-sync.{service,timer}`: cada 2 min hace `git fetch`; si `server/` o `infra/` cambiaron, hace `merge --ff-only`, `npm ci`, build, migraciones y reinicia los servicios. No hay runner de GitHub.
- `systemd/app-pesca-api.service`: API Fastify (`/api/*`, puerto `API_PORT`).
- `systemd/app-pesca-files.service`: archivos estáticos con rangos (`/mapas`, `/updates`, puerto `FILES_PORT`).
- El clon de despliegue (`/srv/app-pesca/deploy`) es distinto del clon de trabajo. Variables y secretos van en `.env` fuera de git, nunca aquí.

## Respaldo y assets de mapas
- `backup.sh` + `systemd/app-pesca-backup.{service,timer}`: respaldo diario de PostgreSQL con prueba de restauración (ver `docs/server.md`).
- `fetch-map-assets.sh`: instala glyphs y sprites de Protomaps en `/mapas/fonts` y `/mapas/sprites`.
- `install-node.sh`: instala Node 22 desde nodejs.org con verificación sha256 (Debian solo trae 20).
