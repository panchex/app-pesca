#!/usr/bin/env bash
# Sincroniza el clon de despliegue con GitHub. Lo corre app-pesca-sync.timer (cada 2 min) como root;
# git y npm corren como el usuario del servicio. Solo redespliega si cambió server/ o infra/.
set -euo pipefail

REPO="${DEPLOY_DIR:-/srv/app-pesca/deploy}"
SVC_USER="${SVC_USER:-dev}"
as() { env HOME="$(getent passwd "$SVC_USER" | cut -d: -f6)" runuser -u "$SVC_USER" -- "$@"; }

cd "$REPO"
as git fetch -q origin main
old=$(as git rev-parse HEAD)
new=$(as git rev-parse origin/main)
[ "$old" = "$new" ] && exit 0

cambios=$(as git diff --name-only "$old" "$new" -- server infra)

if ! as git merge -q --ff-only origin/main; then
  echo "ERROR: el clon de despliegue no avanza en fast-forward; no toco nada" >&2
  exit 1
fi
[ -z "$cambios" ] && { echo "main avanzó sin cambios en server/ ni infra/"; exit 0; }
echo "cambios en server/ o infra/, redespliego:"; echo "$cambios"

cd "$REPO/server"
as npm ci --no-audit --no-fund
as npm run build
set -a; . "/home/$SVC_USER/.config/app-pesca/.env"; set +a
as env DATABASE_URL="$DATABASE_URL" npm run migrate

units=0
for u in "$REPO"/infra/systemd/*.service "$REPO"/infra/systemd/*.timer; do
  [ -e "$u" ] || continue
  if ! cmp -s "$u" "/etc/systemd/system/$(basename "$u")"; then
    install -m 644 "$u" /etc/systemd/system/; units=1
  fi
done
[ "$units" = 1 ] && systemctl daemon-reload
systemctl restart app-pesca-api.service app-pesca-files.service
echo "despliegue listo: $(as git -C "$REPO" rev-parse --short HEAD)"
