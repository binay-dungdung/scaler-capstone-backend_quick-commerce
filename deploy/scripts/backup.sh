#!/usr/bin/env bash
# Base backups and their status. WAL archiving runs inside Postgres all the time; this adds the nightly base backup
# a restore starts from, deletes the ones past the retention, and reports the state to Prometheus. The systemd
# timers in deploy/systemd run it; it can also be run by hand on the server.
#
#   deploy/scripts/backup.sh base      # base backup now, then retention and status (nightly, and before each deploy)
#   deploy/scripts/backup.sh status    # writes the backup metrics for node-exporter (every five minutes)
#   deploy/scripts/backup.sh list      # the base backups kept, oldest first
set -euo pipefail
source "$(dirname "$0")/lib.sh"

pgdata=/var/lib/postgresql/data

status() {
    compose exec -T -u postgres postgres backup-status | write_metrics quick_commerce_backup
}

base() {
    local keep_days keep_min after started
    keep_days="$(setting BACKUP_KEEP_DAYS 14)"
    keep_min="$(setting BACKUP_KEEP_MIN 7)"
    started="$(date +%s)"
    # The status is written whatever happens, so a failed backup shows as an old one in Prometheus
    trap status EXIT

    log "base backup starting"
    compose exec -T -u postgres postgres wal-g-env backup-push "$pgdata"
    log "base backup finished in $(( $(date +%s) - started ))s"

    # Keeps every backup newer than the window and at least keep_min in all; WAL older than the oldest kept backup
    # goes with them
    after="$(date -u -d "-${keep_days} days" +%Y-%m-%dT%H:%M:%SZ)"
    log "deleting base backups older than $after, keeping at least $keep_min"
    compose exec -T -u postgres postgres wal-g-env delete retain FULL "$keep_min" --after "$after" --confirm
}

case "${1:-}" in
    base) base ;;
    status) status ;;
    list) compose exec -T -u postgres postgres wal-g-env backup-list --detail ;;
    *) echo "usage: $0 base | status | list" >&2; exit 2 ;;
esac
