# Shared by the scripts in deploy/scripts: where things are, compose for the production project, and settings read
# from deploy/.env. Sourced, not run.

deploy_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# DEPLOY_ENV_FILE points elsewhere for the test run (deploy/test/run.sh)
env_file="${DEPLOY_ENV_FILE:-$deploy_dir/.env}"
# The name: in deploy/compose.yaml, which prefixes its volumes
project=quick-commerce-production

if [[ ! -f "$env_file" ]]; then
    echo "$env_file is missing; copy deploy/env.example to deploy/.env and fill it in" >&2
    exit 1
fi

# A setting from deploy/.env, or the default. The file is read as compose reads it, not sourced, so values with
# spaces or <> (EMAIL_FROM) are fine and nothing in it runs.
setting() {
    local name="$1" default="${2:-}" value
    value="$(sed -n "s/^${name}=//p" "$env_file" | tail -n 1)"
    value="${value%\"}"
    value="${value#\"}"
    echo "${value:-$default}"
}

# Sets or adds a line NAME=value in deploy/.env
set_setting() {
    local name="$1" value="$2"
    if grep -q "^${name}=" "$env_file"; then
        sed -i "s|^${name}=.*|${name}=${value}|" "$env_file"
    else
        echo "${name}=${value}" >> "$env_file"
    fi
}

# docker compose for the production project; COMPOSE_FILE may add files (the test run adds deploy/test/compose.yaml)
compose() {
    COMPOSE_FILE="${COMPOSE_FILE:-$deploy_dir/compose.yaml}" \
        docker compose --project-directory "$deploy_dir" --env-file "$env_file" "$@"
}

log() {
    echo "$(date -u +%Y-%m-%dT%H:%M:%SZ) $*"
}

# Writes Prometheus text from stdin to METRICS_DIR/<name>.prom in one rename, so node-exporter never reads half a file
write_metrics() {
    local name="$1" dir
    dir="$(setting METRICS_DIR /var/lib/quick-commerce/metrics)"
    mkdir -p "$dir"
    cat > "$dir/$name.prom.$$"
    chmod 644 "$dir/$name.prom.$$"
    mv "$dir/$name.prom.$$" "$dir/$name.prom"
}

# psql as the superuser inside the running Postgres container
psql_live() {
    compose exec -T -u postgres postgres psql -X -v ON_ERROR_STOP=1 -At "$@"
}
