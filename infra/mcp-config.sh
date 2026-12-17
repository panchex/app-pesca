#!/usr/bin/env bash
# Administra la configuración del MCP de solo lectura sin pasar secretos por chat ni por argumentos.
#   sudo bash infra/mcp-config.sh google        pide el client ID y el client secret de Google (el secreto no se muestra)
#   sudo bash infra/mcp-config.sh fijar-sub     fija el "sub" de Google a partir del último intento de login (pide confirmar)
#   sudo bash infra/mcp-config.sh fijar-sub --si  igual, sin preguntar (solo si el email coincide con MCP_ALLOWED_EMAIL)
#   sudo bash infra/mcp-config.sh ver           muestra la configuración SIN secretos
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "corre con sudo"; exit 1; }
ENV=/etc/app-pesca-mcp/mcp.env
STATE=/var/lib/app-pesca-mcp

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
valor() { grep -E "^$1=" "$ENV" | head -1 | cut -d= -f2-; }

case "${1:-}" in
  google)
    read -r -p "Google client ID: " ID
    read -r -s -p "Google client secret (no se muestra): " SEC; echo
    [ -n "$ID" ] && [ -n "$SEC" ] || { echo "vacío"; exit 1; }
    poner GOOGLE_CLIENT_ID "$ID"
    poner GOOGLE_CLIENT_SECRET "$SEC"
    systemctl restart app-pesca-mcp.service
    echo "guardado y servicio reiniciado"
    ;;
  fijar-sub)
    F="$STATE/ultimo-intento.json"
    [ -f "$F" ] || { echo "no hay intento de login registrado: entra una vez al conector con tu cuenta"; exit 1; }
    SUB=$(python3 -c "import json;print(json.load(open('$F'))['sub'])")
    EM=$(python3 -c "import json;d=json.load(open('$F'));print(d['email'] if d.get('verificado') else '')")
    ESPERADO=$(valor MCP_ALLOWED_EMAIL | tr 'A-Z' 'a-z')
    echo "Último intento: email=$EM  sub=$SUB"
    [ "$EM" = "$ESPERADO" ] || { echo "el email del intento no coincide con MCP_ALLOWED_EMAIL: no se fija nada"; exit 1; }
    if [ "${2:-}" != "--si" ]; then read -r -p "¿Fijar este sub? [s/N] " R; [ "$R" = "s" ] || exit 1; fi
    poner MCP_ALLOWED_GOOGLE_SUB "$SUB"
    systemctl restart app-pesca-mcp.service
    echo "sub fijado y servicio reiniciado"
    ;;
  ver)
    grep -vE '^(GOOGLE_CLIENT_SECRET)=' "$ENV" | sed -E 's/^(GOOGLE_CLIENT_ID)=(.{6}).*/\1=\2…/'
    echo "GOOGLE_CLIENT_SECRET=$( [ -n "$(valor GOOGLE_CLIENT_SECRET)" ] && echo '(definido)' || echo '(vacío)')"
    ;;
  *) echo "uso: google | fijar-sub [--si] | ver"; exit 1 ;;
esac
