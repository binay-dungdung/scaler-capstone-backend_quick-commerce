#!/bin/sh
# Runs wal-g with its secrets read from the files compose mounts in /run/secrets, so the storage keys and the
# encryption key are never in the container's environment (docker inspect shows the environment). Postgres calls it
# for every WAL segment (archive_command, restore_command); the backup scripts call it for base backups.
#
#   wal-g-env backup-list
#   wal-g-env wal-push pg_wal/000000010000000000000001
set -eu

for name in WALG_LIBSODIUM_KEY AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY; do
    if [ -s "/run/secrets/$name" ]; then
        export "$name=$(cat "/run/secrets/$name")"
    fi
done

# Base backups talk to the server over the local socket, as the superuser, which the image trusts locally only
export PGHOST="${PGHOST:-/var/run/postgresql}"
export PGUSER="${PGUSER:-postgres}"
export PGDATABASE="${PGDATABASE:-postgres}"

exec wal-g "$@"
