#!/usr/bin/env bash
# Sincroniza el clon de despliegue con GitHub. Lo corre app-pesca-sync.timer (cada 2 min) como root;
# git y npm corren como el usuario del servicio. Solo redespliega si cambió server/, infra/ o web/.
# Si el despliegue falla (build, migración o servicios que no levantan), vuelve al commit anterior
# y recuerda el commit malo para no reintentarlo cada 2 minutos. Las migraciones NO se revierten:
# deben ser compatibles hacia atrás.
set -euo pipefail
export PATH=/usr/local/bin:$PATH  # Node 22 de infra/install-node.sh antes que el de Debian

REPO="${DEPLOY_DIR:-/srv/app-pesca/deploy}"
SVC_USER="${SVC_USER:-dev}"
BAD_FILE="${SYNC_BAD_FILE:-/srv/app-pesca/.sync-bad-commit}"
HOME_DIR="$(getent passwd "$SVC_USER" | cut -d: -f6)"
ENV_FILE="$HOME_DIR/.config/app-pesca/.env"
as() { env HOME="$HOME_DIR" runuser -u "$SVC_USER" -- "$@"; }

install_units() {
  local changed=0 u
  for u in "$REPO"/infra/systemd/*.service "$REPO"/infra/systemd/*.timer; do
    [ -e "$u" ] || continue
    if ! cmp -s "$u" "/etc/systemd/system/$(basename "$u")"; then
      install -m 644 "$u" /etc/systemd/system/
      changed=1
    fi
  done
  [ "$changed" = 1 ] && systemctl daemon-reload
  for u in "$REPO"/infra/systemd/*.timer; do
    [ -e "$u" ] || continue
    systemctl enable --now "$(basename "$u")" >/dev/null 2>&1 || true
  done
  return 0
}

healthy() {
  set -a; . "$ENV_FILE"; set +a
  local i
  for i in $(seq 1 15); do
    if curl -fsS -o /dev/null "http://${API_HOST:-127.0.0.1}:${API_PORT:-8080}/api/health" 2>/dev/null &&
       [ "$(curl -s -o /dev/null -w '%{http_code}' "http://${FILES_HOST:-127.0.0.1}:${FILES_PORT:-8081}/")" != "000" ]; then
      return 0
    fi
    sleep 1
  done
  return 1
}

# La web (web/dist) la sirve la API en la raíz. Si su build falla, la API sigue con la web anterior:
# no se revierte el despliegue por la web.
build_web() {
  [ -f "$REPO/web/package.json" ] || return 0
  ( cd "$REPO/web" && as npm ci --no-audit --no-fund && as npm run build ) ||
    echo "AVISO: falló el build de web/; queda la versión anterior si había" >&2
}

build_and_restart() {
  cd "$REPO/server"
  as npm ci --no-audit --no-fund
  as npm run build
  build_web
  install_units
  systemctl restart app-pesca-api.service app-pesca-files.service
  systemctl try-restart app-pesca-mcp.service app-pesca-mcp-shell.service || true   # solo si están en marcha
  healthy
}

deploy_new() {
  cd "$REPO/server"
  as npm ci --no-audit --no-fund
  as npm run build
  set -a; . "$ENV_FILE"; set +a
  as env "DATABASE_URL=$DATABASE_URL" npm run migrate
  as env "FILES_ROOT=$FILES_ROOT" node dist/datos-cli.js init
  build_web
  install_units
  systemctl restart app-pesca-api.service app-pesca-files.service
  systemctl try-restart app-pesca-mcp.service app-pesca-mcp-shell.service || true   # solo si están en marcha
  healthy
}

case "${1:-}" in
  _deploy) deploy_new; exit $? ;;
  _restore) build_and_restart; exit $? ;;
esac

cd "$REPO"
as git fetch -q origin main
old=$(as git rev-parse HEAD)
new=$(as git rev-parse origin/main)
[ "$old" = "$new" ] && exit 0

# Un commit que ya falló no se reintenta hasta que llegue otro más nuevo.
if [ -f "$BAD_FILE" ] && [ "$(cat "$BAD_FILE")" = "$new" ]; then
  exit 0
fi

cambios=$(as git diff --name-only "$old" "$new" -- server infra web)

if ! as git merge -q --ff-only origin/main; then
  echo "ERROR: el clon de despliegue no avanza en fast-forward; no toco nada" >&2
  exit 1
fi
[ -z "$cambios" ] && { echo "main avanzó sin cambios en server/, infra/ ni web/"; exit 0; }
echo "cambios en server/, infra/ o web/, redespliego:"; echo "$cambios"

if "$0" _deploy; then
  rm -f "$BAD_FILE"
  echo "despliegue listo: $(as git -C "$REPO" rev-parse --short HEAD)"
else
  echo "ERROR: falló el despliegue de $new; vuelvo a $old" >&2
  echo "$new" > "$BAD_FILE"
  as git -C "$REPO" reset -q --hard "$old"
  if "$0" _restore; then
    echo "rollback listo: servicios sanos en $(as git -C "$REPO" rev-parse --short HEAD)" >&2
  else
    echo "ERROR GRAVE: el rollback tampoco dejó los servicios sanos" >&2
  fi
  exit 1
fi
