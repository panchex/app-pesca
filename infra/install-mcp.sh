#!/usr/bin/env bash
# Prepara el usuario y la configuración del MCP de solo lectura. Idempotente. Correr con sudo.
# No escribe secretos: crea /etc/app-pesca-mcp/mcp.env con marcadores y deja que el dueño los complete.
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "corre con sudo"; exit 1; }

id app-pesca-mcp >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin --user-group app-pesca-mcp
usermod -aG systemd-journal app-pesca-mcp   # solo lectura del journal

install -d -m 750 -o root -g app-pesca-mcp /etc/app-pesca-mcp
if [ ! -e /etc/app-pesca-mcp/mcp.env ]; then
  install -m 600 -o root -g root /dev/null /etc/app-pesca-mcp/mcp.env
  cat > /etc/app-pesca-mcp/mcp.env <<'EOF'
# Configuración del MCP de solo lectura. NO va al repositorio. Permisos 600, dueño root.
# IP de la VLAN de servicios; nunca la de administración
MCP_HOST=CAMBIAR
MCP_PORT=8082
MCP_PUBLIC_URL=https://CAMBIAR
# hash de la clave de acceso: lo escribe 'sudo bash infra/mcp-config.sh clave' (en una terminal interactiva)
MCP_PASSWORD_HASH=
FILES_ROOT=/srv/app-pesca/files
APP_STATE_DIR=/srv/app-pesca/state
EOF
  chmod 600 /etc/app-pesca-mcp/mcp.env
  echo "creado /etc/app-pesca-mcp/mcp.env: complétalo antes de arrancar el servicio"
fi
echo "ok. Siguiente: completar mcp.env y 'systemctl enable --now app-pesca-mcp'"
