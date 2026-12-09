#!/usr/bin/env bash
# Dump every SecureFlow database to backups/secureflow-<date>.sql.gz and keep the last 7 days.
# Runs nightly from cron (see server-setup.sh). Restore with:
#   gunzip -c backups/secureflow-<date>.sql.gz | docker exec -i secureflow-postgres psql -U <POSTGRES_USER> -d postgres
#
# The dumps stay on the same disk as the database: they protect against mistakes (a bad deploy,
# a deleted row), not against losing the server. Copy them off the server for that (e.g. S3).
set -euo pipefail

APP_DIR=$(cd "$(dirname "$0")/.." && pwd)
BACKUP_DIR="$APP_DIR/backups"
DB_USER=$(grep '^POSTGRES_USER=' "$APP_DIR/.env" | cut -d= -f2)
DB_USER=${DB_USER:-secureflow}
FILE="$BACKUP_DIR/secureflow-$(date +%Y-%m-%d_%H%M).sql.gz"

mkdir -p "$BACKUP_DIR"
# --clean: the dump drops and recreates objects, so a restore replaces the current data
docker exec secureflow-postgres pg_dumpall -U "$DB_USER" --clean --if-exists | gzip > "$FILE.partial"
mv "$FILE.partial" "$FILE"
find "$BACKUP_DIR" -name 'secureflow-*.sql.gz' -mtime +7 -delete

echo "$(date -Is) backup ok: $(basename "$FILE") ($(du -h "$FILE" | cut -f1))"
