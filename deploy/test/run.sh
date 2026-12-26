#!/usr/bin/env bash
# Runs the production setup of deploy/ end to end on this machine, as CI does: builds the images, starts the stack
# with deploy/scripts/deploy.sh behind Caddy on HTTPS, runs the Postman walkthroughs through it, takes a base backup,
# upgrades the servers with a rolling deploy while a client keeps calling the API (no request may fail), runs the
# restore drill, then makes a bad change and restores the database to the second before it.
#
#   deploy/test/run.sh                 # one app
#   deploy/test/run.sh split           # three servers
#   SKIP_BUILD=1 deploy/test/run.sh    # images already built (CI builds them from the tested jars first)
#   KEEP=1 deploy/test/run.sh          # leave the stack running afterwards
#
# Needs Docker, Node.js (newman), curl, ports 18080 and 18443 free for Caddy (EDGE_HTTP_PORT and EDGE_HTTPS_PORT in
# test.env), and the *.localhost names in /etc/hosts (added with sudo when missing). It uses its own settings and
# secrets in a temporary folder; deploy/.env is never read or changed.
set -euo pipefail

layout="${1:-one-app}"
deploy="$(cd "$(dirname "$0")/.." && pwd)"
root="$(dirname "$deploy")"
work="${TEST_WORK:-$(mktemp -d)}"
mkdir -p "$work"

export DEPLOY_ENV_FILE="$work/deploy.env"
# The images are built here, not in a registry
export PULL_POLICY=missing
export COMPOSE_FILE="$deploy/compose.yaml:$deploy/test/compose.yaml"
cp "$deploy/test/test.env" "$DEPLOY_ENV_FILE"
{
    echo "SECRETS_DIR=$work/secrets"
    echo "METRICS_DIR=$work/metrics"
    if [[ "$layout" == split ]]; then
        echo "COMPOSE_PROFILES=split"
        echo "SEARCH_ENABLED=false"
        echo "TRACKING_ENABLED=false"
        echo "PROXY_LAYOUT=split"
    fi
} >> "$DEPLOY_ENV_FILE"
source "$deploy/scripts/lib.sh"

step() {
    echo
    log "=== $*"
}

check() {
    local what="$1"
    shift
    if "$@"; then
        log "ok: $what"
    else
        log "FAILED: $what" >&2
        exit 1
    fi
}

# Everything a run leaves: the stack's volumes, and the database volumes restore.sh keeps (the first one and each
# restored one)
remove_stack() {
    compose down -v --remove-orphans > /dev/null 2>&1 || true
    docker volume ls -q --filter "name=${project}_postgres-data" --filter "name=quick-commerce-postgres-" \
        | xargs -r docker volume rm > /dev/null || true
}

cleanup() {
    local status=$?
    if (( status != 0 )); then
        compose ps -a || true
        df -h / || true
        # The end of each unhealthy container's log goes to the output too, so a CI failure can be read on its page
        for id in $(docker ps -q --filter "label=com.docker.compose.project=$project" --filter health=unhealthy); do
            log "last lines of $(docker inspect -f '{{.Name}}' "$id")"
            docker logs --tail 20 "$id" 2>&1 | cut -c 1-600 || true
        done
        compose logs --no-color --tail 200 > "$work/compose-logs.txt" 2>&1 || true
        log "logs in $work/compose-logs.txt"
    fi
    if [[ -z "${KEEP:-}" ]]; then
        remove_stack
        # Only the extra tags; the images keep their :local tag
        docker image ls --format '{{.Repository}}:{{.Tag}}' --filter "reference=$(setting IMAGE_REGISTRY)/*:local-next" \
            | xargs -r docker rmi > /dev/null || true
    fi
    exit "$status"
}
trap cleanup EXIT

step "a clean start"
remove_stack

# Made here, by the user running the test; Docker would create the missing mount folder as root, and backup.sh could
# not write its metrics there
mkdir -p "$work/metrics"

step "secrets and host names"
"$deploy/scripts/create-secrets.sh" > /dev/null
printf '%s' "test-$(openssl rand -hex 8)" > "$work/secrets/backup-access-key-id"
printf '%s' "$(openssl rand -hex 24)" > "$work/secrets/backup-secret-access-key"
for name in "$(setting API_DOMAIN)" "$(setting GRAFANA_DOMAIN)"; do
    if ! grep -qE "^127\.0\.0\.1[[:space:]]+$name\$" /etc/hosts; then
        echo "127.0.0.1 $name" | { if [[ $EUID -eq 0 ]]; then tee -a /etc/hosts; else sudo tee -a /etc/hosts; fi; } > /dev/null
    fi
done

if [[ -z "${SKIP_BUILD:-}" ]]; then
    step "building the images"
    (cd "$root" && COMPOSE_FILE=compose.yaml docker compose build --quiet quick-commerce-server search-server tracking-server)
    compose build --quiet postgres
fi

api="https://$(setting API_DOMAIN):$(setting EDGE_HTTPS_PORT)"
grafana="https://$(setting GRAFANA_DOMAIN):$(setting EDGE_HTTPS_PORT)"
step "first deploy ($layout)"
"$deploy/scripts/deploy.sh"
# deploy.sh copies Caddy's root certificate here; the test keeps its own copy, as deploy.sh writes it again later
ca="$work/caddy-root.crt"
cp "$deploy/.caddy-root.crt" "$ca"
export NODE_EXTRA_CA_CERTS="$ca"
https() { curl -fsS --max-time 10 --cacert "$ca" "$@"; }

step "HTTPS at the edge"
check "HTTP redirects to HTTPS" \
    bash -c "curl -s -o /dev/null -w '%{http_code} %{redirect_url}' http://$(setting API_DOMAIN):$(setting EDGE_HTTP_PORT)/ | grep -q '^308 https://'"
check "API sends HSTS" bash -c "curl -fsS -D - -o /dev/null --cacert '$ca' $api/.well-known/jwks.json | grep -qi '^strict-transport-security: max-age=31536000'"
check "Grafana answers" bash -c "curl -fsS --cacert '$ca' $grafana/api/health | grep -q '\"database\": *\"ok\"'"
check "management port is not public" bash -c "! curl -fsS --cacert '$ca' $api/actuator/prometheus > /dev/null 2>&1"
check "CORS allows the listed origin" bash -c "curl -fsS -D - -o /dev/null --cacert '$ca' -H 'Origin: $(setting CORS_ALLOWED_ORIGINS)' '$api/api/v1/products/search?q=amul' | grep -qi '^access-control-allow-origin: $(setting CORS_ALLOWED_ORIGINS)'"
check "CORS refuses other origins" bash -c "test \"\$(curl -s -o /dev/null -w '%{http_code}' --cacert '$ca' -H 'Origin: https://elsewhere.example' '$api/api/v1/products/search?q=amul')\" = 403"

step "first base backup"
"$deploy/scripts/backup.sh" base
"$deploy/scripts/backup.sh" status
metrics="$(setting METRICS_DIR)/quick_commerce_backup.prom"
check "status lists one base backup" grep -q '^quick_commerce_backup_base_backups 1$' "$metrics"
check "WAL is being archived" bash -c "! grep -q '^quick_commerce_wal_archive_last_success_timestamp_seconds 0$' '$metrics'"

step "Postman walkthroughs through Caddy"
PAYMENT_WEBHOOK_SECRET="$(cat "$work/secrets/payment-webhook-secret")" COMPOSE_ENV_FILES="$DEPLOY_ENV_FILE" \
    "$root/postman/run.sh" --env-var "baseUrl=$api"

step "rolling deploy while a client keeps calling"
probe_paths=(/.well-known/jwks.json "/api/v1/products/search?q=amul")
: > "$work/probe.txt"
(
    while [[ ! -f "$work/probe.stop" ]]; do
        for path in "${probe_paths[@]}"; do
            curl -s -o /dev/null -w '%{http_code}\n' --max-time 15 --cacert "$ca" "$api$path" >> "$work/probe.txt" || true
        done
    done
) &
probe=$!
# The same images under a new tag, so the deploy really switches tags as a release does
for image in quick-commerce-server search-server tracking-server; do
    docker tag "$(setting IMAGE_REGISTRY)/$image:local" "$(setting IMAGE_REGISTRY)/$image:local-next"
done
"$deploy/scripts/deploy.sh" local-next --no-backup
touch "$work/probe.stop"
wait "$probe"
requests="$(wc -l < "$work/probe.txt")"
failed="$(grep -cv '^200$' "$work/probe.txt" || true)"
log "$requests requests during the deploy, $failed not 200"
check "no request failed during the deploy" test "$failed" -eq 0
check "one container per server afterwards" \
    test "$(compose ps -q quick-commerce-server | wc -l)" -eq 1
check "the servers run the new tag" \
    test "$(compose ps --format '{{.Image}}' | grep -c ':local-next$')" -eq "$( [[ "$layout" == split ]] && echo 3 || echo 1)"

step "restore drill"
"$deploy/scripts/restore-drill.sh"
check "drill reported success" grep -q '^quick_commerce_restore_drill_success 1$' "$(setting METRICS_DIR)/quick_commerce_restore_drill.prom"

step "point-in-time restore after a bad change"
products_before="$(psql_live -d quick_commerce -c "SELECT string_agg(name, ',' ORDER BY id) FROM catalog.products")"
accounts_before="$(psql_live -d quick_commerce -c "SELECT count(*) FROM identity.accounts")"
sleep 2
target="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
sleep 2
psql_live -d quick_commerce -c "UPDATE catalog.products SET name = 'oops'" > /dev/null
psql_live -c "SELECT pg_switch_wal()" > /dev/null
sleep 5
"$deploy/scripts/restore.sh" "$target" --yes
check "product names are back" \
    test "$(psql_live -d quick_commerce -c "SELECT string_agg(name, ',' ORDER BY id) FROM catalog.products")" == "$products_before"
check "accounts are all there" \
    test "$(psql_live -d quick_commerce -c "SELECT count(*) FROM identity.accounts")" == "$accounts_before"
check "the API answers on the restored database" https -o /dev/null "$api/.well-known/jwks.json"
indexed() {
    compose exec -T elasticsearch sh -c \
        'curl -fsS -u "elastic:$(cat /run/secrets/elasticsearch-password)" http://localhost:9200/products/_count' \
        2> /dev/null | grep -qv '"count":0'
}
for _ in $(seq 1 36); do
    indexed && break
    sleep 5
done
check "the search index was rebuilt from the database" indexed
check "search finds products" bash -c "curl -fsS --cacert '$ca' '$api/api/v1/products/search?q=amul' | grep -q '\"products\":\[{'"
check "the restored database is backed up" \
    test "$(compose exec -T -u postgres postgres wal-g-env backup-list 2> /dev/null | grep -c '^base_')" -ge 2

step "all passed ($layout)"
