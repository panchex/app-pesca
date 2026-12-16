#!/usr/bin/env bash
# Espeja en $FILES_ROOT/updates/<canal>/ el update.json y el APK de las Releases de GitHub.
#   debug  <- pre-release con tag debug-latest
#   stable <- última Release publicada (v*)
# Variables (en el .env, fuera de git): FILES_ROOT, UPDATES_REPO ("owner/nombre"),
# GITHUB_TOKEN opcional (solo lectura, solo Contents; necesario si el repo es privado).
# Orden de publicación: primero el APK y al final update.json, cada uno con rename atómico.
set -euo pipefail

: "${FILES_ROOT:?falta FILES_ROOT}"
: "${UPDATES_REPO:?falta UPDATES_REPO}"
ROOT="$FILES_ROOT/updates"
API="https://api.github.com/repos/$UPDATES_REPO"
auth=()
[ -n "${GITHUB_TOKEN:-}" ] && auth=(-H "Authorization: Bearer $GITHUB_TOKEN")

gh_json() { curl -fsSL --max-time 30 "${auth[@]}" -H "Accept: application/vnd.github+json" "$1"; }
gh_asset() { curl -fsSL --max-time 900 "${auth[@]}" -H "Accept: application/octet-stream" -o "$2" "$API/releases/assets/$1"; }

mkdir -p "$ROOT"
TMP=$(mktemp -d "$ROOT/.tmp.XXXXXX")
trap 'rm -rf "$TMP"' EXIT

mirror() {
  local canal="$1" url="$2" rel uid apk sha size aid dir
  dir="$ROOT/$canal"
  if ! rel=$(gh_json "$url"); then echo "[$canal] sin release disponible"; return 0; fi
  uid=$(jq -r '[.assets[]|select(.name=="update.json")|.id][0] // empty' <<<"$rel")
  [ -n "$uid" ] || { echo "[$canal] la release no tiene update.json"; return 0; }

  gh_asset "$uid" "$TMP/update.json"
  jq -e '.schema=="app-pesca/update-v1"
         and (.apk|test("^[A-Za-z0-9._-]{1,120}\\.apk$"))
         and (.sha256|test("^[0-9a-f]{64}$"))
         and (.sizeBytes|type=="number" and .>0)
         and (.versionCode|type=="number")' "$TMP/update.json" >/dev/null \
    || { echo "[$canal] update.json inválido; no publico nada"; return 0; }

  apk=$(jq -r .apk "$TMP/update.json"); sha=$(jq -r .sha256 "$TMP/update.json"); size=$(jq -r .sizeBytes "$TMP/update.json")
  mkdir -p "$dir"

  # Ya publicado con el mismo APK: solo refrescar update.json si cambió (por ejemplo las notas).
  if [ -f "$dir/update.json" ] && [ -f "$dir/$apk" ] && [ "$(jq -r .sha256 "$dir/update.json")" = "$sha" ]; then
    cmp -s "$TMP/update.json" "$dir/update.json" || { mv "$TMP/update.json" "$dir/update.json"; echo "[$canal] update.json actualizado"; }
    return 0
  fi

  aid=$(jq -r --arg n "$apk" '[.assets[]|select(.name==$n)|.id][0] // empty' <<<"$rel")
  [ -n "$aid" ] || { echo "[$canal] la release no tiene $apk"; return 0; }
  gh_asset "$aid" "$TMP/$apk"
  [ "$(stat -c %s "$TMP/$apk")" = "$size" ] || { echo "[$canal] tamaño distinto al declarado; no publico"; return 0; }
  [ "$(sha256sum "$TMP/$apk" | cut -d' ' -f1)" = "$sha" ] || { echo "[$canal] sha256 distinto al declarado; no publico"; return 0; }

  chmod 644 "$TMP/$apk" "$TMP/update.json"
  mv "$TMP/$apk" "$dir/$apk"
  mv "$TMP/update.json" "$dir/update.json"
  echo "[$canal] publicado $(jq -r .versionName "$dir/update.json") ($apk)"

  # Conserva los 3 APK más nuevos.
  (cd "$dir" && ls -1t -- *.apk 2>/dev/null | tail -n +4 | xargs -r rm -f --)
}

mirror debug "$API/releases/tags/debug-latest"
mirror stable "$API/releases/latest"

# Estado para /api/health (última sincronización exitosa)
STATE="${STATE_DIR:-$FILES_ROOT/../state}/jobs"
mkdir -p "$STATE"
now=$(date -u +%Y-%m-%dT%H:%M:%SZ)
printf '{"ultimaEjecucion":"%s","ultimoOk":"%s","fallasSeguidas":0,"ultimoError":null,"ultimoMensaje":"ok","alertado":false}\n' "$now" "$now" > "$STATE/.updates-mirror.tmp"
mv "$STATE/.updates-mirror.tmp" "$STATE/updates-mirror.json"
