#!/usr/bin/env bash
# Administra el acceso del MCP de solo lectura SIN clave: cada conexión nueva desde claude.ai muestra un código corto
# y queda esperando; el dueño lo aprueba aquí, en una terminal del servidor.
#   sudo bash infra/mcp-config.sh aprobar          lista las solicitudes pendientes y pide el código a aprobar
#   sudo bash infra/mcp-config.sh rechazar [COD]   rechaza una solicitud (o todas si no das código)
#   sudo bash infra/mcp-config.sh revocar          revoca todos los tokens (los conectores deberán volver a pedir aprobación)
#   sudo bash infra/mcp-config.sh estado           resumen (tokens, clientes, solicitudes pendientes)
# 'aprobar' solo corre en una terminal interactiva: la aprobación la da una persona, no un script ni una herramienta.
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "corre con sudo"; exit 1; }
CLI="/usr/local/bin/node /srv/app-pesca/deploy/server/dist/mcp/cli.js"
# Como el usuario del servicio, para no dejar archivos de root en su directorio de estado.
cli() { runuser -u app-pesca-mcp -- env MCP_STATE_DIR=/var/lib/app-pesca-mcp $CLI "$@"; }

case "${1:-}" in
  aprobar)
    [ -t 0 ] && [ -t 1 ] || { echo "este comando solo corre en una terminal interactiva (ssh -t ...): la aprobación la da una persona"; exit 1; }
    cli pendientes || { echo "Abre la conexión desde Claude (Ajustes → Conectores) y vuelve a correr este comando."; exit 0; }
    echo
    read -r -p "Código que ves en la pantalla de Claude (Enter = cancelar): " COD
    [ -n "$COD" ] || { echo "cancelado"; exit 0; }
    cli aprobar "$COD"
    ;;
  rechazar)
    cli rechazar "${2:-todas}"
    ;;
  revocar)
    cli revocar-todo
    ;;
  estado)
    cli estado
    ;;
  *) echo "uso: aprobar | rechazar [CODIGO] | revocar | estado"; exit 1 ;;
esac
