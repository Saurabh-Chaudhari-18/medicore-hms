#!/usr/bin/env bash
# Logs in a demo account and stores the cookie in /tmp/sr-<role>.jar.  Usage: login.sh <role> [base]
ROLE="$1"; BASE="${2:-http://localhost:8089}"
EMAIL="$ROLE@patilhospital.demo"; [ "$ROLE" = hb ] && EMAIL="admin@hospital-b.demo"
curl -s -c "/tmp/sr-$ROLE.jar" -H 'Content-Type: application/json' \
  -d "{\"email\":\"$EMAIL\",\"password\":\"${DEMO_PASSWORD:-Demo@12345}\"}" "$BASE/api/auth/login" -o /dev/null -w "$ROLE %{http_code}\n"
