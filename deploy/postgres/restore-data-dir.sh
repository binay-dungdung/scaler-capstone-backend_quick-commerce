#!/bin/bash
# Fills an empty data directory from the backups and sets it up to replay the archived WAL when Postgres next starts.
# deploy/scripts/restore.sh and restore-drill.sh run it in a one-off container of this image, as the postgres user,
# with a new volume at $PGDATA.
#
#   restore-data-dir latest                    # newest base backup, then every archived segment: the last second kept
#   restore-data-dir 2026-12-13T04:30:00Z      # newest base backup finished by then, replayed up to that moment (UTC)
#
# Postgres then starts in recovery, fetches each segment with restore_command, stops at the target (or the end of the
# archive), and opens on a new timeline. Nothing here touches the backups themselves.
set -euo pipefail

target="${1:?usage: restore-data-dir latest | <UTC time, e.g. 2026-12-13T04:30:00Z>}"
pgdata="${PGDATA:?PGDATA is not set}"

if [[ -n "$(ls -A "$pgdata" 2>/dev/null)" ]]; then
    echo "$pgdata is not empty; restore into a new volume" >&2
    exit 1
fi

# backup-list --detail prints one line per base backup, oldest first, with its finish time in UTC (RFC 3339). Times
# in the same format and zone compare correctly as text.
backups="$(wal-g-env backup-list --detail | awk 'NR > 1 && $1 ~ /^base_/ { print $1, $6 }')"
if [[ -z "$backups" ]]; then
    echo "no base backups in the storage" >&2
    exit 1
fi

if [[ "$target" == latest ]]; then
    backup="$(tail -n 1 <<< "$backups" | cut -d ' ' -f 1)"
else
    if ! [[ "$target" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$ ]]; then
        echo "give the time in UTC as YYYY-MM-DDTHH:MM:SSZ, not '$target'" >&2
        exit 1
    fi
    backup="$(awk -v target="$target" '$2 <= target { name = $1 } END { print name }' <<< "$backups")"
    if [[ -z "$backup" ]]; then
        echo "no base backup finished before $target; the oldest kept is $(head -n 1 <<< "$backups")" >&2
        exit 1
    fi
fi

echo "restoring base backup $backup"
wal-g-env backup-fetch "$pgdata" "$backup"

# Recovery settings for this start only: restore.sh resets them once the database is open
{
    echo "# Written by restore-data-dir for the recovery from $backup"
    echo "restore_command = 'wal-g-env wal-fetch \"%f\" \"%p\"'"
    echo "recovery_target_timeline = 'latest'"
    if [[ "$target" != latest ]]; then
        # Postgres reads "2026-12-13 04:30:00+00", not the T and Z of RFC 3339
        echo "recovery_target_time = '$(sed 's/T/ /; s/Z$/+00/' <<< "$target")'"
        echo "recovery_target_inclusive = true"
    fi
    echo "recovery_target_action = 'promote'"
} >> "$pgdata/postgresql.auto.conf"
touch "$pgdata/recovery.signal"
chmod 0700 "$pgdata"
echo "ready: Postgres replays the archive up to ${target} when it starts"
