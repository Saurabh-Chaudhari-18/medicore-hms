#!/usr/bin/env bash
# Sets up MediCore on a fresh Ubuntu server (22.04 or 24.04) in one go:
# Docker, a firewall, swap, the code from GitHub, fresh secrets, HTTPS and nightly backups.
#
#   curl -fsSL https://raw.githubusercontent.com/Saurabh-Chaudhari-18/medicore-hms/main/deploy/setup-server.sh \
#     | sudo bash -s -- --email you@example.com [--domain hms.example.in]
#
# Without --domain the server gets <ip>.sslip.io, which works with HTTPS straight away.
# Safe to run again: it keeps an existing deploy/.env and only updates the code.
set -euo pipefail

REPO="https://github.com/Saurabh-Chaudhari-18/medicore-hms.git"
DIR="/opt/medicore-hms"
DOMAIN=""
EMAIL=""

while [ $# -gt 0 ]; do
  case "$1" in
    --domain) DOMAIN="$2"; shift 2 ;;
    --email) EMAIL="$2"; shift 2 ;;
    --dir) DIR="$2"; shift 2 ;;
    *) echo "Unknown option: $1"; exit 1 ;;
  esac
done

say() { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }

if [ "$(id -u)" -ne 0 ]; then echo "Run this with sudo."; exit 1; fi
if ! grep -qi ubuntu /etc/os-release; then echo "This script is written for Ubuntu."; exit 1; fi

say "Updating the system and installing tools"
export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -y -q git curl ca-certificates openssl ufw unattended-upgrades
# Security updates install themselves.
dpkg-reconfigure -f noninteractive unattended-upgrades || true

if ! command -v docker >/dev/null 2>&1; then
  say "Installing Docker"
  curl -fsSL https://get.docker.com | sh
fi
systemctl enable --now docker

# Building the backend and the web app needs more memory than a small server has.
if [ "$(swapon --show | wc -l)" -eq 0 ] && [ "$(awk '/MemTotal/ {print $2}' /proc/meminfo)" -lt 3800000 ]; then
  say "Adding 2 GB of swap"
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile >/dev/null && swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

say "Opening only SSH, HTTP and HTTPS"
ufw allow OpenSSH >/dev/null
ufw allow 80/tcp >/dev/null
ufw allow 443/tcp >/dev/null
ufw allow 443/udp >/dev/null
ufw --force enable >/dev/null

say "Getting the code"
if [ -d "$DIR/.git" ]; then
  git -C "$DIR" pull --ff-only
else
  git clone "$REPO" "$DIR"
fi
cd "$DIR"
# The scripts come from a Windows computer, so make them runnable here without Git seeing a change.
git config core.fileMode false
chmod +x deploy/*.sh

ENV_FILE="deploy/.env"
if [ ! -f "$ENV_FILE" ]; then
  say "Writing deploy/.env with new secrets"
  if [ -z "$DOMAIN" ]; then
    IP=$(curl -fsS https://checkip.amazonaws.com | tr -d '[:space:]')
    DOMAIN="${IP//./-}.sslip.io"
  fi
  if [ -z "$EMAIL" ]; then echo "Give an email for HTTPS certificate notices: --email you@example.com"; exit 1; fi
  DEMO_PASSWORD="Mc-$(openssl rand -base64 12 | tr -dc 'A-Za-z0-9' | head -c 10)"
  umask 077
  cat > "$ENV_FILE" <<CONF
DOMAIN=$DOMAIN
ACME_EMAIL=$EMAIL
DB_PASSWORD=$(openssl rand -hex 24)
JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')
DEMO_PASSWORD=$DEMO_PASSWORD
SPRING_PROFILES=demo
BACKEND_MEMORY=640m
BACKUP_KEEP_DAYS=14
CONF
  chmod 600 "$ENV_FILE"
fi
mkdir -p deploy/backups
DOMAIN=$(grep '^DOMAIN=' "$ENV_FILE" | cut -d= -f2)

say "Building and starting MediCore (the first build takes 10 to 20 minutes)"
docker compose -f deploy/docker-compose.prod.yml --env-file "$ENV_FILE" up -d --build

say "Waiting for https://$DOMAIN to answer"
for _ in $(seq 1 60); do
  if curl -fsS -o /dev/null "https://$DOMAIN/login"; then
    READY=1
    break
  fi
  sleep 10
done

echo
if [ "${READY:-0}" = 1 ]; then
  echo "MediCore is running at:   https://$DOMAIN"
  echo "Patient booking page:     https://$DOMAIN/book/PHC"
else
  echo "MediCore is starting but https://$DOMAIN does not answer yet."
  echo "Check that the domain points to this server and that ports 80 and 443 are open in the cloud firewall,"
  echo "then look at: docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env logs caddy"
fi
echo "Demo password (all demo accounts): $(grep '^DEMO_PASSWORD=' "$ENV_FILE" | cut -d= -f2)"
echo "Update later with:        sudo bash $DIR/deploy/update.sh"
