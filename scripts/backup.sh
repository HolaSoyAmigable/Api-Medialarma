#!/usr/bin/env bash
# Respaldo diario de la base de datos de MediAlarma (pg_dump comprimido).
# Uso manual:  ~/medialarma/scripts/backup.sh
# Uso diario:  lo ejecuta cron (ver docs/DESPLIEGUE.md, seccion de respaldos).
#
# Variables opcionales:
#   PROJECT_DIR       carpeta del proyecto en el servidor (por defecto ~/medialarma)
#   BACKUP_DIR        donde se guardan los respaldos (por defecto $PROJECT_DIR/backups)
#   KEEP_DAYS         dias de retencion (por defecto 7)
#   BACKUP_S3_BUCKET  si se define y existe el comando "aws", copia tambien el respaldo a ese bucket
set -euo pipefail

PROJECT_DIR="${PROJECT_DIR:-$HOME/medialarma}"
BACKUP_DIR="${BACKUP_DIR:-$PROJECT_DIR/backups}"
KEEP_DAYS="${KEEP_DAYS:-7}"

# Los respaldos contienen datos de salud: solo el dueno puede leerlos.
umask 077
mkdir -p "$BACKUP_DIR"
cd "$PROJECT_DIR"

FILE="$BACKUP_DIR/db-$(date +%F_%H%M).sql.gz"
PARTIAL="$FILE.partial"
trap 'rm -f "$PARTIAL"' EXIT

# pipefail hace que el script falle si pg_dump falla, aunque gzip termine bien.
docker compose exec -T db pg_dump -U medialarma --no-owner medialarma | gzip > "$PARTIAL"

# Un respaldo vacio o corrupto es peor que ninguno: se verifica antes de aceptarlo.
gzip -t "$PARTIAL"
[ "$(wc -c < "$PARTIAL")" -gt 500 ] || { echo "ERROR: el respaldo es sospechosamente pequeno" >&2; exit 1; }
mv "$PARTIAL" "$FILE"
echo "Respaldo creado: $FILE ($(du -h "$FILE" | cut -f1))"

# Retencion: borra los respaldos de mas de KEEP_DAYS dias.
find "$BACKUP_DIR" -name 'db-*.sql.gz' -mtime +"$KEEP_DAYS" -delete

if [ -n "${BACKUP_S3_BUCKET:-}" ]; then
  if command -v aws >/dev/null 2>&1; then
    aws s3 cp "$FILE" "s3://$BACKUP_S3_BUCKET/" --only-show-errors && echo "Copiado a s3://$BACKUP_S3_BUCKET/"
  else
    echo "AVISO: BACKUP_S3_BUCKET esta definido pero no esta instalado aws-cli; no se copio a S3" >&2
  fi
fi
