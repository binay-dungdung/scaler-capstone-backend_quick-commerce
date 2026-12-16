#!/bin/bash
# Prints the state of the backups in Prometheus' text format: the newest base backup, how many are kept, and whether
# WAL archiving keeps up. deploy/scripts/backup.sh status runs it every five minutes and hands the output to
# node-exporter, whose alerts are in deploy/monitoring/backup-alerts.yml.
set -euo pipefail

# Base backups as JSON, read by psql (the image has no JSON tool): how many, the newest and the oldest finish time,
# and the newest one's compressed size
backups="$(wal-g-env backup-list --detail --json 2> /dev/null || echo '[]')"
read -r count newest_finish oldest_finish newest_size < <(psql -XAt -F ' ' -U postgres -d postgres \
    -v backups="$backups" <<'SQL'
SELECT count(*),
       coalesce(extract(epoch FROM max((b ->> 'finish_time')::timestamptz))::bigint, 0),
       coalesce(extract(epoch FROM min((b ->> 'finish_time')::timestamptz))::bigint, 0),
       coalesce((array_agg((b ->> 'compressed_size')::bigint ORDER BY (b ->> 'finish_time')::timestamptz DESC))[1], 0)
FROM json_array_elements(nullif(:'backups', '')::json) AS b
WHERE b ->> 'backup_name' LIKE 'base_%'
SQL
)

# The archiver's own counters, and the segments Postgres finished but has not archived yet (each .ready file)
read -r archived_at failed_count failed_at < <(psql -XAt -F ' ' -U postgres -d postgres -c \
    "SELECT coalesce(extract(epoch FROM last_archived_time)::bigint, 0),
            failed_count,
            coalesce(extract(epoch FROM last_failed_time)::bigint, 0)
     FROM pg_stat_archiver")
pending="$(find "$PGDATA/pg_wal/archive_status" -name '*.ready' | wc -l)"

cat <<METRICS
# HELP quick_commerce_backup_base_backups Base backups kept in the backup storage.
# TYPE quick_commerce_backup_base_backups gauge
quick_commerce_backup_base_backups ${count}
# HELP quick_commerce_backup_last_success_timestamp_seconds When the newest base backup finished.
# TYPE quick_commerce_backup_last_success_timestamp_seconds gauge
quick_commerce_backup_last_success_timestamp_seconds ${newest_finish}
# HELP quick_commerce_backup_oldest_timestamp_seconds When the oldest kept base backup finished: the earliest moment a restore can reach.
# TYPE quick_commerce_backup_oldest_timestamp_seconds gauge
quick_commerce_backup_oldest_timestamp_seconds ${oldest_finish}
# HELP quick_commerce_backup_last_size_bytes Compressed size of the newest base backup.
# TYPE quick_commerce_backup_last_size_bytes gauge
quick_commerce_backup_last_size_bytes ${newest_size}
# HELP quick_commerce_wal_archive_last_success_timestamp_seconds When Postgres last archived a WAL segment.
# TYPE quick_commerce_wal_archive_last_success_timestamp_seconds gauge
quick_commerce_wal_archive_last_success_timestamp_seconds ${archived_at}
# HELP quick_commerce_wal_archive_failures_total WAL segments that failed to archive since the statistics were reset.
# TYPE quick_commerce_wal_archive_failures_total counter
quick_commerce_wal_archive_failures_total ${failed_count}
# HELP quick_commerce_wal_archive_last_failure_timestamp_seconds When archiving last failed.
# TYPE quick_commerce_wal_archive_last_failure_timestamp_seconds gauge
quick_commerce_wal_archive_last_failure_timestamp_seconds ${failed_at}
# HELP quick_commerce_wal_archive_pending_segments Finished WAL segments waiting to be archived.
# TYPE quick_commerce_wal_archive_pending_segments gauge
quick_commerce_wal_archive_pending_segments ${pending}
# HELP quick_commerce_backup_status_timestamp_seconds When this status was taken.
# TYPE quick_commerce_backup_status_timestamp_seconds gauge
quick_commerce_backup_status_timestamp_seconds $(date -u +%s)
METRICS
