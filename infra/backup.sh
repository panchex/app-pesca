#!/usr/bin/env bash
# Respaldo diario de la base de datos + prueba de restauración.
# Corre como root desde app-pesca-backup.timer. Sin secretos en el repo.
set -euo pipefail
ENV_FILE=/home/dev/.config/app-pesca/.env
BACKUP_DIR=${BACKUP_DIR:-/srv/app-pesca/backups}
KEEP_DAYS=${KEEP_DAYS:-14}
set -a; . "$ENV_FILE"; set +a
install -d -o dev -g dev -m 750 "$BACKUP_DIR"

STAMP=$(date +%Y%m%d-%H%M%S)
TMP="$BACKUP_DIR/.en-curso.dump"
OUT="$BACKUP_DIR/app_pesca-$STAMP.dump"

runuser -u dev -- env DATABASE_URL="$DATABASE_URL" pg_dump --format=custom --file="$TMP" "$DATABASE_URL"
mv "$TMP" "$OUT"
chown dev:dev "$OUT"; chmod 640 "$OUT"
echo "respaldo creado: $OUT ($(stat -c %s "$OUT") bytes)"

# Prueba de restauración en una base temporal; si falla, el respaldo no sirve.
TESTDB=app_pesca_restore_test
trap 'runuser -u postgres -- psql -qc "DROP DATABASE IF EXISTS app_pesca_restore_test" >/dev/null 2>&1 || true' EXIT
runuser -u postgres -- psql -v ON_ERROR_STOP=1 -qc "DROP DATABASE IF EXISTS $TESTDB" -c "CREATE DATABASE $TESTDB"
runuser -u postgres -- pg_restore --no-owner --dbname=$TESTDB < "$OUT"
ORIG=$(runuser -u postgres -- psql -Atq -d app_pesca -c "SELECT count(*) FROM information_schema.tables WHERE table_schema='public'")
REST=$(runuser -u postgres -- psql -Atq -d $TESTDB -c "SELECT count(*) FROM information_schema.tables WHERE table_schema='public'")
runuser -u postgres -- psql -qc "DROP DATABASE $TESTDB"
if [ "$ORIG" != "$REST" ]; then echo "RESTAURACION DISTINTA: tablas $ORIG vs $REST" >&2; exit 1; fi
echo "restauración verificada ($REST tablas)"

# Respaldo de /datos (versiones inmutables + índices), /mareas y estado de los trabajos
FILES=${FILES_ROOT:-/srv/app-pesca/files}
DOUT="$BACKUP_DIR/datos-$STAMP.tgz"
tar -czf "$BACKUP_DIR/.datos.tmp" -C "$FILES" datos mareas -C "$(dirname "$FILES")" state
mv "$BACKUP_DIR/.datos.tmp" "$DOUT"; chown dev:dev "$DOUT"; chmod 640 "$DOUT"
tar -tzf "$DOUT" >/dev/null || { echo "RESPALDO DE DATOS ILEGIBLE: $DOUT" >&2; exit 1; }
echo "respaldo de datos verificado: $DOUT ($(stat -c %s "$DOUT") bytes)"

# Retención
find "$BACKUP_DIR" -maxdepth 1 \( -name 'app_pesca-*.dump' -o -name 'datos-*.tgz' \) -mtime +"$KEEP_DAYS" -delete
