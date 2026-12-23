#!/usr/bin/env bash
# Puts the database back to a backup. Everything entered after that backup is lost.
#   sudo deploy/restore.sh deploy/backups/medicore-2026-12-24-0230.sql.gz
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE/.."
file="${1:-}"
if [ -z "$file" ] || [ ! -f "$file" ]; then
  echo "Give a backup file, for example:"; ls -1t deploy/backups/*.sql.gz 2>/dev/null | head -5; exit 1
fi
COMPOSE=(docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env)
read -r -p "Replace the current database with $file? Everything after that backup is lost. Type yes: " answer
[ "$answer" = "yes" ] || { echo "Nothing changed."; exit 1; }
echo "==> Safety copy of the current database"
bash "$HERE/backup-now.sh"
"${COMPOSE[@]}" stop backend
gunzip -c "$file" | "${COMPOSE[@]}" exec -T postgres psql -q -v ON_ERROR_STOP=1 -U medicore -d medicore
"${COMPOSE[@]}" start backend
echo "Restored from $file"
