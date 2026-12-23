#!/usr/bin/env bash
# Takes a database backup right now, next to the nightly ones in deploy/backups.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p deploy/backups
file="deploy/backups/medicore-$(date +%Y-%m-%d-%H%M)-manual.sql.gz"
docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env exec -T backup \
  pg_dump --no-owner --clean --if-exists | gzip > "$file.part"
mv "$file.part" "$file"
echo "Backup written: $file ($(du -h "$file" | cut -f1))"
