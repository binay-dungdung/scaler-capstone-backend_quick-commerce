#!/bin/bash
# Runs once, when the data volume is new: the servers get their own login role that owns the quick_commerce database
# and the schemas Flyway creates in it, but is not a superuser. The superuser (postgres) is left for backups and
# operators, through the container's local socket only: pg_hba below refuses it over the network.
set -euo pipefail

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
    -v app_password="$(cat /run/secrets/DB_PASSWORD)" <<'SQL'
CREATE ROLE quick_commerce LOGIN PASSWORD :'app_password';
CREATE DATABASE quick_commerce OWNER quick_commerce;
REVOKE ALL ON DATABASE quick_commerce FROM PUBLIC;
GRANT CONNECT, TEMPORARY ON DATABASE quick_commerce TO quick_commerce;
SQL

# Local socket: anyone who can exec into the container (root on the host already). Network: the app role with its
# password; the superuser never.
cat > "$PGDATA/pg_hba.conf" <<'HBA'
local   all   all                    trust
host    all   postgres   all         reject
host    all   all        all         scram-sha-256
HBA
