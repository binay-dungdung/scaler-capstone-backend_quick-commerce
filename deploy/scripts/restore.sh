#!/usr/bin/env bash
# Restores the production database from the backups, to the last archived second or to a moment before a mistake,
# and brings the stack back on it. docs/deployment.md, "Restore the database", says when to use which.
#
#   deploy/scripts/restore.sh latest                       # after losing the volume, or on a new server
#   deploy/scripts/restore.sh 2026-12-13T04:30:00Z         # back to just before a bad change (UTC)
#
# What it does:
#   1. stops the servers, so nothing writes while it works (Caddy answers 502 meanwhile)
#   2. restores into a NEW volume and points POSTGRES_VOLUME in deploy/.env at it; the old volume is kept as it was
#   3. starts Postgres, which replays the WAL up to the target and opens on a new timeline
#   4. asks the outbox to send again the events of the last hour before that point, because Kafka is started empty:
#      events after the point describe changes the database no longer has. Consumers skip events they had already
#      handled (processed_events is restored with everything else). The search index is rebuilt from the database.
#   5. starts everything, then takes a base backup of the restored database
set -euo pipefail
source "$(dirname "$0")/lib.sh"

target="${1:?usage: $0 latest | <UTC time, e.g. 2026-12-13T04:30:00Z> [--yes]}"
servers=(quick-commerce-server search-server tracking-server)
republish_window="${RESTORE_REPUBLISH_WINDOW:-1 hour}"
old_volume="$(setting POSTGRES_VOLUME "${project}_postgres-data")"
new_volume="quick-commerce-postgres-$(date -u +%Y%m%dT%H%M%SZ)"

if [[ "${2:-}" != --yes ]]; then
    echo "This stops the servers and restores the database to: $target"
    echo "The current volume $old_volume is kept; the restored one will be $new_volume."
    read -r -p "Type the API domain ($(setting API_DOMAIN)) to go on: " answer
    [[ "$answer" == "$(setting API_DOMAIN)" ]] || { echo "Stopped; nothing changed."; exit 1; }
fi

log "1/5 stopping the servers and Postgres"
compose stop "${servers[@]}" postgres

log "2/5 restoring into $new_volume (from $target)"
set_setting POSTGRES_VOLUME "$new_volume"
compose run --rm --no-deps -u root --entrypoint sh postgres -c \
    'chown postgres:postgres /var/lib/postgresql/data && chmod 700 /var/lib/postgresql/data'
if ! compose run --rm --no-deps -u postgres postgres restore-data-dir "$target"; then
    set_setting POSTGRES_VOLUME "$old_volume"
    echo "Restore failed; POSTGRES_VOLUME is back on $old_volume. Start it again with: deploy/scripts/deploy.sh" >&2
    exit 1
fi

log "3/5 replaying the WAL"
compose up -d --no-deps --force-recreate postgres
for _ in $(seq 1 720); do
    if [[ "$(psql_live -c 'SELECT pg_is_in_recovery()' 2> /dev/null)" == f ]]; then
        break
    fi
    sleep 5
done
[[ "$(psql_live -c 'SELECT pg_is_in_recovery()')" == f ]] \
    || { echo "Postgres is still in recovery after an hour; see docker compose logs postgres" >&2; exit 1; }
# The recovery settings were for that one start
psql_live -c "ALTER SYSTEM RESET restore_command" -c "ALTER SYSTEM RESET recovery_target_time" \
    -c "ALTER SYSTEM RESET recovery_target_inclusive" -c "ALTER SYSTEM RESET recovery_target_action" \
    -c "ALTER SYSTEM RESET recovery_target_timeline" -c "SELECT pg_reload_conf()" > /dev/null
log "database open at $(psql_live -d quick_commerce -c "SELECT coalesce(max(published_at)::text, 'no events') FROM messaging.outbox_events")"

log "4/5 Kafka and the search index start empty; events of the last $republish_window are sent again"
compose rm -sf kafka-data-owner kafka elasticsearch redis
# Not there on a new server
docker volume rm "${project}_kafka-data" "${project}_search-data" > /dev/null 2>&1 || true
resent="$(psql_live -d quick_commerce -c "WITH last AS (SELECT max(published_at) AS at FROM messaging.outbox_events),
    resend AS (UPDATE messaging.outbox_events e SET published_at = NULL
               FROM last WHERE e.published_at > last.at - interval '$republish_window' RETURNING 1)
    SELECT count(*) FROM resend")"
log "$resent events will be sent again"

log "5/5 starting everything"
compose up -d --wait --wait-timeout 600
"$(dirname "$0")/backup.sh" base
log "restored to $target. The old database is still in volume $old_volume; remove it with"
log "  docker volume rm $old_volume   once the restored data has been checked."
