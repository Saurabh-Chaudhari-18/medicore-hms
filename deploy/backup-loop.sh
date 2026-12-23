#!/usr/bin/env bash
# Runs inside the backup container: one compressed database dump a night at 02:30 India time
# (21:00 UTC), kept for KEEP_DAYS days in deploy/backups on the server.
set -u
mkdir -p /backups
echo "Backups go to deploy/backups at 02:30 every night, kept ${KEEP_DAYS} days."
while true; do
  now=$(date +%s)
  next=$(date -u -d "today 21:00" +%s)
  if [ "$next" -le "$now" ]; then next=$(date -u -d "tomorrow 21:00" +%s); fi
  sleep $((next - now))
  file="/backups/medicore-$(date +%Y-%m-%d-%H%M).sql.gz"
  if pg_dump --no-owner --clean --if-exists | gzip > "$file.part"; then
    mv "$file.part" "$file"
    echo "$(date '+%F %T') backup written: $file ($(du -h "$file" | cut -f1))"
  else
    rm -f "$file.part"
    echo "$(date '+%F %T') BACKUP FAILED" >&2
  fi
  find /backups -name 'medicore-*.sql.gz' -mtime +"${KEEP_DAYS}" -delete
done
