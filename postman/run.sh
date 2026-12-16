#!/usr/bin/env bash
# Runs the walkthroughs (folders 1 to 11 of the collection) with newman against a server on this machine and an empty
# walkthrough database, and keeps a report in postman/results/ (left out of git).
#
#   postman/run.sh                                   # http://localhost:8080, Mailpit on http://localhost:8025
#   postman/run.sh --env-var baseUrl=http://localhost:8000    # extra arguments go to newman run
#   COMPOSE_FILE=../compose.yaml postman/run.sh --env-var baseUrl=http://localhost:8000    # the stack in Docker
#   (COMPOSE_FILE may list several files, and COMPOSE_ENV_FILES may name the env file: deploy/test/run.sh does both)
#
# Needs Node.js 18 or later (newman comes through npx), Docker for the database, and PAYMENT_WEBHOOK_SECRET set to
# the server's value so the simulated gateway's webhooks can be signed.
set -euo pipefail

cd "$(dirname "$0")"
: "${PAYMENT_WEBHOOK_SECRET:?export PAYMENT_WEBHOOK_SECRET with the value the server runs with}"
admin_email="${ADMIN_EMAIL:-binay.admin@example.com}"

if command -v newman > /dev/null; then
    newman=(newman)
else
    newman=(npx --yes newman@6)
fi

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p results
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

run() {
    local collection="$1" name="$2"
    shift 2
    "${newman[@]}" run "$collection" \
        --environment environments/local.postman_environment.json \
        --env-var "webhookSecret=${PAYMENT_WEBHOOK_SECRET}" \
        --env-var "adminEmail=${admin_email}" \
        --export-collection "$work/collection.json" \
        --reporters cli,json --reporter-json-export "results/${stamp}-${name}.json" \
        "$@"
}

# Folder 1 signs the admin up. The first platform admin cannot be made through the API, so the role goes in with SQL,
# as an operator would do once in production. --export-collection carries the saved variables into the second run
run quick-commerce.postman_collection.json part-1 --folder "1. Platform admin signs up" "$@"

grant_admin="INSERT INTO identity.account_roles (account_id, role)
SELECT id, 'PLATFORM_ADMIN' FROM identity.accounts WHERE email = :'email'
ON CONFLICT DO NOTHING;"
echo "$grant_admin" | COMPOSE_FILE="${COMPOSE_FILE:-compose.yaml}" docker compose exec -T postgres \
    psql -q -v ON_ERROR_STOP=1 -v email="$admin_email" -U quick_commerce -d quick_commerce

folders=()
for folder in "2. Admin sets up a store and its catalog" "3. Admin adds a store operator and a rider" \
    "4. Visitor browses" "5. Customer orders, cash on delivery" "6. Store packs the order" "7. Rider delivers it" \
    "8. Customer pays online" "9. Customer cancels a paid order and gets a refund" \
    "10. Customer manages the account" "11. Admin checks the platform"; do
    folders+=(--folder "$folder")
done
cp "$work/collection.json" "$work/after-part-1.json"
run "$work/after-part-1.json" part-2 "${folders[@]}" "$@"
echo "Reports: postman/results/${stamp}-part-1.json and -part-2.json"
