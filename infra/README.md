# Infraestructura del LXC

- `sync.sh` + `systemd/app-pesca-sync.{service,timer}`: cada 2 min hace `git fetch`; si `server/` o `infra/` cambiaron, hace `merge --ff-only`, `npm ci`, build, migraciones y reinicia los servicios. No hay runner de GitHub.
- `systemd/app-pesca-api.service`: API Fastify (`/api/*`, puerto `API_PORT`).
- `systemd/app-pesca-files.service`: archivos estáticos con rangos (`/mapas`, `/updates`, puerto `FILES_PORT`).
- El clon de despliegue (`/srv/app-pesca/deploy`) es distinto del clon de trabajo. Variables y secretos van en `.env` fuera de git, nunca aquí.
