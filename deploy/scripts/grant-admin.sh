#!/usr/bin/env bash
# Makes an account a platform admin. The first admin can't be made through the API (only an admin can grant roles),
# so after the first deploy the owner signs up through the API as anyone would, then an operator runs this once on
# the server. Later admins are granted through PUT /api/v1/admin/accounts/{id}/roles/PLATFORM_ADMIN.
#
#   deploy/scripts/grant-admin.sh binay.dungdung@binaydungdung.example
set -euo pipefail
source "$(dirname "$0")/lib.sh"

email="${1:?usage: $0 <email of an account that has signed up>}"

granted="$(psql_live -d quick_commerce -v email="$email" <<'SQL'
WITH account AS (SELECT id FROM identity.accounts WHERE lower(email) = lower(:'email') AND status = 'ACTIVE'),
     granted AS (INSERT INTO identity.account_roles (account_id, role)
                 SELECT id, 'PLATFORM_ADMIN' FROM account
                 ON CONFLICT DO NOTHING RETURNING account_id),
     -- The role history has every grant; with no admin to name, the first one is recorded as given by itself
     recorded AS (INSERT INTO identity.role_changes (id, account_id, role, change, changed_by, changed_at)
                  SELECT gen_random_uuid(), account_id, 'PLATFORM_ADMIN', 'GRANTED', account_id, now() FROM granted)
SELECT (SELECT count(*) FROM account) || ' ' || (SELECT count(*) FROM granted);
SQL
)"
case "$granted" in
    "0 0") echo "No active account with email $email; sign up first" >&2; exit 1 ;;
    "1 0") echo "$email is already a platform admin" ;;
    *) echo "$email is now a platform admin; it takes effect at the next login" ;;
esac
