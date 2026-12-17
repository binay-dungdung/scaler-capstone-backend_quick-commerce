#!/usr/bin/env bash
# Starts the stack, or upgrades it to another release without stopping the API.
#
#   deploy/scripts/deploy.sh               # first start, or apply a changed deploy/.env or compose.yaml
#   deploy/scripts/deploy.sh 1.4.0         # upgrade (or roll back) the servers to that image tag
#   deploy/scripts/deploy.sh 1.4.0 --no-backup
#
# An upgrade takes a base backup first (the way back if a migration goes wrong), then replaces each server one at a
# time: a container of the new release starts next to the old one, and only when it is healthy is the old one
# stopped. Caddy sends requests to whichever is up (deploy/caddy/Caddyfile), so callers see no gap; open live update
# streams reconnect with Last-Event-ID. The main server goes first because it runs the migrations, which therefore
# must work with the release still running (add before use, drop only in a later release; docs/deployment.md). If the
# new container never gets healthy it is removed, the old one keeps running, and IMAGE_TAG goes back.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

tag="${1:-}"
backup=true
[[ "${2:-}" == --no-backup ]] && backup=false
servers=(quick-commerce-server search-server tracking-server)
history="$deploy_dir/.deploy-history"

health() {
    docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$1" 2> /dev/null \
        || echo gone
}

# Starts one container of the new release next to the running one, waits for it, then stops the old one
replace() {
    local service="$1" old new status
    old="$(compose ps -q "$service")"
    if [[ -z "$old" ]]; then
        return
    fi
    log "$service: starting the new release next to the old one"
    compose up -d --no-deps --no-recreate --scale "$service=2" "$service"
    new="$(compose ps -q "$service" | grep -v -x -F "$old" | head -n 1)"

    for _ in $(seq 1 120); do
        status="$(health "$new")"
        [[ "$status" == healthy || "$status" == unhealthy || "$status" == exited || "$status" == gone ]] && break
        sleep 5
    done
    if [[ "$status" != healthy ]]; then
        log "$service: the new container is $status; keeping the old one" >&2
        docker logs --tail 50 "$new" >&2 || true
        docker rm -f "$new" > /dev/null
        return 1
    fi

    # Caddy finds the new container within 5 seconds; the old one then finishes its requests and stops
    sleep 6
    log "$service: new container healthy, stopping the old one"
    docker stop -t 40 "$old" > /dev/null
    docker rm "$old" > /dev/null
}

previous="$(setting IMAGE_TAG)"
if [[ -n "$tag" ]]; then
    set_setting IMAGE_TAG "$tag"
fi
log "pulling images for $(setting IMAGE_TAG)"
# PULL_POLICY=missing for images built on this machine (the test run); a server always asks the registry
compose pull --quiet --ignore-buildable --policy "${PULL_POLICY:-always}"

if [[ -z "$(compose ps -q postgres)" ]]; then
    log "first start"
    compose up -d --wait --wait-timeout 600
else
    if [[ "$backup" == true ]]; then
        "$(dirname "$0")/backup.sh" base
    fi
    for service in "${servers[@]}"; do
        if ! replace "$service"; then
            set_setting IMAGE_TAG "$previous"
            log "upgrade stopped; IMAGE_TAG is back to $previous" >&2
            exit 1
        fi
    done
    # Everything else whose settings or image changed (Caddy, monitoring); the servers already match
    compose up -d --wait --wait-timeout 600 --remove-orphans
fi

echo "$(date -u +%Y-%m-%dT%H:%M:%SZ) $(setting IMAGE_TAG)" >> "$history"
api="$(setting API_DOMAIN)"
# Caddy's HTTPS port on this host: 443, apart from deploy/test, which moves it
port="$(setting EDGE_HTTPS_PORT 443)"
ca=()
if [[ -n "$(setting CADDY_LOCAL_CERTS)" ]]; then
    # Test runs: the certificate comes from Caddy's own authority, so curl is given its root
    compose cp caddy:/data/caddy/pki/authorities/local/root.crt "$deploy_dir/.caddy-root.crt" > /dev/null 2>&1
    ca=(--cacert "$deploy_dir/.caddy-root.crt")
fi
for _ in $(seq 1 12); do
    if curl -fsS --max-time 10 --resolve "$api:$port:127.0.0.1" "${ca[@]}" "https://$api:$port/.well-known/jwks.json" \
        > /dev/null 2>&1; then
        log "deployed $(setting IMAGE_TAG); https://$api answers"
        exit 0
    fi
    sleep 5
done
log "deployed $(setting IMAGE_TAG), but https://$api does not answer (certificate, DNS or firewall?)" >&2
exit 1
