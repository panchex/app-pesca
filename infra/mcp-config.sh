#!/usr/bin/env bash
# Administra la clave de acceso del MCP de solo lectura. La clave se genera AQUÍ, se muestra una sola vez en la
# terminal y en el servidor solo queda su hash (scrypt) en /etc/app-pesca-mcp/mcp.env.
#   sudo bash infra/mcp-config.sh clave   genera una clave nueva (o rota la anterior), reinicia el servicio y revoca los tokens
#   sudo bash infra/mcp-config.sh ver     muestra la configuración (sin la clave ni el hash completo)
# 'clave' solo corre en una terminal interactiva: así la clave no pasa por logs ni por herramientas automáticas.
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "corre con sudo"; exit 1; }
ENV=/etc/app-pesca-mcp/mcp.env
CLI="/usr/local/bin/node /srv/app-pesca/deploy/server/dist/mcp/cli.js"

poner() { # poner CLAVE VALOR  (el valor entra por variable de entorno, no por argumentos visibles)
  K="$1" V="$2" python3 - "$ENV" <<'PY'
import os, sys, re
p = sys.argv[1]; k = os.environ["K"]; v = os.environ["V"]
if "\n" in v or "\r" in v: raise SystemExit("valor inválido")
lineas = open(p, encoding="utf-8").read().splitlines()
hecho = False
for i, l in enumerate(lineas):
    if re.match(rf"^{re.escape(k)}=", l):
        lineas[i] = f"{k}={v}"; hecho = True
if not hecho: lineas.append(f"{k}={v}")
open(p, "w", encoding="utf-8").write("\n".join(lineas) + "\n")
PY
  chmod 600 "$ENV"
}

case "${1:-}" in
  clave)
    [ -t 1 ] && [ -t 0 ] || { echo "este comando solo corre en una terminal interactiva (ssh -t ...): la clave se muestra una vez"; exit 1; }
    SALIDA=$(python3 - <<'PY'
import base64, hashlib, secrets
clave = secrets.token_urlsafe(24)          # 32 caracteres, 192 bits
salt = secrets.token_bytes(16)
N, r, p = 32768, 8, 1
h = hashlib.scrypt(clave.encode(), salt=salt, n=N, r=r, p=p, maxmem=128 * N * r * 2, dklen=32)
b = lambda x: base64.urlsafe_b64encode(x).decode().rstrip("=")
print(clave); print(f"scrypt:{N}:{r}:{p}:{b(salt)}:{b(h)}")
PY
)
    CLAVE=$(echo "$SALIDA" | sed -n 1p); HASH=$(echo "$SALIDA" | sed -n 2p)
    poner MCP_PASSWORD_HASH "$HASH"
    sed -i -E '/^(GOOGLE_CLIENT_ID|GOOGLE_CLIENT_SECRET|MCP_ALLOWED_GOOGLE_SUB|MCP_ALLOWED_EMAIL)=/d' "$ENV"   # restos del login con Google
    systemctl restart app-pesca-mcp.service
    runuser -u app-pesca-mcp -- env MCP_STATE_DIR=/var/lib/app-pesca-mcp $CLI revocar-todo >/dev/null   # como el usuario del servicio, para no dejar archivos de root
    echo
    echo "  Clave de acceso (se muestra UNA vez; guárdala en tu gestor de contraseñas):"
    echo
    echo "      $CLAVE"
    echo
    echo "  Servicio reiniciado y tokens anteriores revocados."
    ;;
  ver)
    sed -E 's/^(MCP_PASSWORD_HASH)=(.{14}).*/\1=\2… (definido)/' "$ENV"
    ;;
  *) echo "uso: clave | ver"; exit 1 ;;
esac
