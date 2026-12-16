#!/usr/bin/env bash
# Instala Node.js (tarball oficial de nodejs.org) en /opt y lo enlaza en /usr/local/bin.
# Debian 13 solo trae Node 20; el servidor usa la línea 22 LTS. Verifica el sha256 contra SHASUMS256.txt.
# Uso (root): install-node.sh [v22.24.0]   (sin argumento: última v22)
set -euo pipefail
LINE=v22
VER=${1:-$(curl -fsS https://nodejs.org/dist/index.json | jq -r "[.[]|select(.version|startswith(\"$LINE.\"))][0].version")}
case "$VER" in v22.*.*) ;; *) echo "versión no válida: $VER" >&2; exit 1;; esac
NAME=node-$VER-linux-x64
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
cd "$W"
curl -fsSO "https://nodejs.org/dist/$VER/$NAME.tar.xz"
curl -fsSO "https://nodejs.org/dist/$VER/SHASUMS256.txt"
grep " $NAME.tar.xz\$" SHASUMS256.txt | sha256sum -c -
if [ ! -d "/opt/$NAME" ]; then tar -xJf "$NAME.tar.xz" -C /opt; fi
for b in node npm npx; do ln -sfn "/opt/$NAME/bin/$b" "/usr/local/bin/$b"; done
echo "Node instalado: $(/usr/local/bin/node -v), npm $(/usr/local/bin/npm -v)"
