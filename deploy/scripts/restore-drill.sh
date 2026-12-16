#!/usr/bin/env bash
# Proves the backups restore: fetches the newest base backup and replays all archived WAL into a throwaway Postgres
# next to the live one, checks the result against the live database, then deletes it. A backup that was never
# restored is not known to work, so the weekly timer in deploy/systemd runs this and Prometheus alerts when it fails
# or has not passed for a week. The live database and the backups are only read.
#
#   deploy/scripts/restore-drill.sh
#
# Needs free disk for one more copy of the database while it runs. Its time is the restore time to expect in a
# real recovery (quick_commerce_restore_drill_duration_seconds).
set -euo pipefail
source "$(dirname "$0")/lib.sh"

volume="quick-commerce-restore-drill"
container="quick-commerce-restore-drill"
started="$(date +%s)"
success=0

finish() {
    docker rm -fv "$container" > /dev/null 2>&1 || true
    docker volume rm "$volume" > /dev/null 2>&1 || true
    local now
    now="$(date +%s)"
    {
        echo "# HELP quick_commerce_restore_drill_success Whether the last restore drill passed (1) or failed (0)."
        echo "# TYPE quick_commerce_restore_drill_success gauge"
        echo "quick_commerce_restore_drill_success $success"
        echo "# HELP quick_commerce_restore_drill_duration_seconds How long the last restore drill took, restore and checks."
        echo "# TYPE quick_commerce_restore_drill_duration_seconds gauge"
        echo "quick_commerce_restore_drill_duration_seconds $(( now - started ))"
        echo "# HELP quick_commerce_restore_drill_last_run_timestamp_seconds When the last restore drill ended."
        echo "# TYPE quick_commerce_restore_drill_last_run_timestamp_seconds gauge"
        echo "quick_commerce_restore_drill_last_run_timestamp_seconds $now"
        if (( success == 1 )); then
            echo "# HELP quick_commerce_restore_drill_last_success_timestamp_seconds When a restore drill last passed."
            echo "# TYPE quick_commerce_restore_drill_last_success_timestamp_seconds gauge"
            echo "quick_commerce_restore_drill_last_success_timestamp_seconds $now"
        else
            # Keeps the time of the last drill that passed
            sed -n '/restore_drill_last_success/p' \
                "$(setting METRICS_DIR /var/lib/quick-commerce/metrics)/quick_commerce_restore_drill.prom" 2> /dev/null || true
        fi
    } | write_metrics quick_commerce_restore_drill
    log "restore drill $( (( success == 1 )) && echo passed || echo FAILED ) in $(( now - started ))s"
}
trap finish EXIT

fail() {
    log "check failed: $*" >&2
    exit 1
}

# A run that died half-way leaves these behind
docker rm -fv "$container" > /dev/null 2>&1 || true
docker volume rm "$volume" > /dev/null 2>&1 || true
docker volume create "$volume" > /dev/null

# The postgres service's image, settings and secrets, but its own data directory, no service name on the network
# (nothing can connect to it by mistake) and archiving off, so it never writes to the backup storage. Settings a
# replica must match (max_connections) are as on the live server, or recovery refuses to start; DeploySetupTest
# checks they agree with compose.yaml.
run_postgres() {
    compose run --no-deps -e PGDATA=/restore/data -v "$volume:/restore" "$@"
}

log "restoring the newest base backup into $volume"
run_postgres --rm -u root --entrypoint sh postgres -c \
    'mkdir -p /restore/data && chown postgres:postgres /restore/data && chmod 700 /restore/data'
run_postgres --rm -u postgres postgres restore-data-dir latest

log "replaying the archived WAL"
run_postgres -d --name "$container" postgres \
    postgres -c archive_mode=off -c max_connections=200 -c shared_buffers=256MB > /dev/null

drill_psql() {
    docker exec "$container" psql -X -v ON_ERROR_STOP=1 -At -U postgres "$@"
}

# Recovery ends when the archive runs out; Postgres then opens for writes on a new timeline
for _ in $(seq 1 720); do
    if [[ "$(drill_psql -c 'SELECT pg_is_in_recovery()' 2> /dev/null)" == f ]]; then
        break
    fi
    if ! docker inspect -f '{{.State.Running}}' "$container" 2> /dev/null | grep -q true; then
        docker logs --tail 30 "$container" >&2 || true
        fail "the restored Postgres stopped during recovery"
    fi
    sleep 5
done
[[ "$(drill_psql -c 'SELECT pg_is_in_recovery()')" == f ]] || fail "recovery did not finish within an hour"
log "recovery finished after $(( $(date +%s) - started ))s"

# 1. Every schema's migrations are there and none failed, the same as live (a deploy in the last minute can be
#    ahead of the archive; run the drill again then)
migrations() {
    local query="$1" schemas schema summary=""
    shift
    schemas="$("$@" -d quick_commerce -c "SELECT table_schema FROM information_schema.tables
        WHERE table_name = 'flyway_schema_history' ORDER BY table_schema")"
    for schema in $schemas; do
        summary+="$schema:$("$@" -d quick_commerce -c "$(printf "$query" "$schema")") "
    done
    echo "$summary"
}
latest="SELECT coalesce(max(version::int), 0) || '/' || count(*) FILTER (WHERE NOT success)
        FROM %s.flyway_schema_history WHERE version IS NOT NULL"
live_migrations="$(migrations "$latest" psql_live)"
drill_migrations="$(migrations "$latest" drill_psql)"
[[ -n "$drill_migrations" ]] || fail "the restored database has no Flyway history"
[[ "$drill_migrations" == "$live_migrations" ]] \
    || fail "migrations differ: restored [$drill_migrations], live [$live_migrations]"
[[ "$drill_migrations" != */[1-9]* ]] || fail "failed migrations in the restored database: $drill_migrations"
log "migrations match live (schema:latest version/failed): $drill_migrations"

# 2. The data is there: the restored counts trail live by at most the last minute of writes
for table in identity.accounts ordering.orders payment.payments; do
    live="$(psql_live -d quick_commerce -c "SELECT count(*) FROM $table")"
    restored="$(drill_psql -d quick_commerce -c "SELECT count(*) FROM $table")"
    log "$table: restored $restored, live $live"
    if (( live > 0 && restored == 0 )); then
        fail "$table is empty in the restored database"
    fi
done

# 3. Tables and indexes are readable and consistent: amcheck reads every page of every table and B-tree index
log "checking every table and index with pg_amcheck"
docker exec "$container" pg_amcheck -U postgres --install-missing --heapallindexed -d quick_commerce \
    || fail "pg_amcheck found corruption"

success=1
