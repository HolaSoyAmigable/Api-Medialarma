#!/usr/bin/env bash
# Prueba de restauracion: carga un respaldo en una base TEMPORAL (medialarma_restore_test) y compara
# con la base real. No toca la base de produccion y borra la temporal al terminar.
# Uso:  ~/medialarma/scripts/restore-test.sh [archivo.sql.gz]   (sin argumento usa el respaldo mas reciente)
set -euo pipefail

PROJECT_DIR="${PROJECT_DIR:-$HOME/medialarma}"
BACKUP_DIR="${BACKUP_DIR:-$PROJECT_DIR/backups}"
TEST_DB="medialarma_restore_test"
cd "$PROJECT_DIR"

FILE="${1:-$(ls -1t "$BACKUP_DIR"/db-*.sql.gz 2>/dev/null | head -n1 || true)}"
[ -n "$FILE" ] && [ -f "$FILE" ] || { echo "ERROR: no hay respaldo que restaurar" >&2; exit 1; }
echo "Restaurando: $FILE"

psql_db() { docker compose exec -T db psql -U medialarma -v ON_ERROR_STOP=1 -q -t -A "$@"; }

# Cuenta las filas de cada tabla del esquema public (una linea "tabla|filas" por tabla).
COUNTS_SQL="SELECT table_name || '|' || (xpath('/row/c/text()', query_to_xml(format('SELECT count(*) AS c FROM %I.%I', table_schema, table_name), false, true, '')))[1]::text
            FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' ORDER BY table_name"

cleanup() { psql_db -d postgres -c "DROP DATABASE IF EXISTS $TEST_DB" >/dev/null 2>&1 || true; }
trap cleanup EXIT

psql_db -d postgres -c "DROP DATABASE IF EXISTS $TEST_DB" -c "CREATE DATABASE $TEST_DB" >/dev/null
gunzip -c "$FILE" | psql_db -d "$TEST_DB" >/dev/null

RESTORED="$(psql_db -d "$TEST_DB" -c "$COUNTS_SQL")"
LIVE="$(psql_db -d medialarma -c "$COUNTS_SQL")"

echo "--- Filas por tabla (restaurada | real) ---"
paste -d' ' <(echo "$RESTORED") <(echo "$LIVE") | sed 's/|/: /g'

# Las tablas deben ser las mismas. Los conteos pueden diferir si hubo trafico despues del respaldo.
if [ "$(echo "$RESTORED" | cut -d'|' -f1)" != "$(echo "$LIVE" | cut -d'|' -f1)" ]; then
  echo "FALLO: las tablas de la base restaurada no coinciden con las de la real" >&2
  exit 1
fi
if [ "$RESTORED" = "$LIVE" ]; then
  echo "OK: la restauracion funciona y los conteos coinciden."
else
  echo "OK: la restauracion funciona. Los conteos difieren porque hubo cambios despues del respaldo (normal)."
fi
