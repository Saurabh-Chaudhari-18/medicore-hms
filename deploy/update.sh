#!/usr/bin/env bash
# Brings the server up to the latest code on GitHub. The database and settings stay as they are;
# database changes (Flyway migrations) run by themselves when the backend starts.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE/.."
COMPOSE=(docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env)
echo "==> Backing up the database first"
bash "$HERE/backup-now.sh"
echo "==> Getting the latest code"
git pull --ff-only
chmod +x deploy/*.sh
echo "==> Rebuilding and restarting"
"${COMPOSE[@]}" up -d --build
docker image prune -f >/dev/null
"${COMPOSE[@]}" ps
