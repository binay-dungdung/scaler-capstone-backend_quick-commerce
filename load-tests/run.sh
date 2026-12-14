#!/usr/bin/env bash
# Runs the load test with a profile and keeps the results in load-tests/results/ (left out of git).
#
#   load-tests/run.sh smoke                       # 1-2 minutes, checks the scripts and the setup
#   load-tests/run.sh load -e SCALE=2             # extra arguments go to k6 run
#
# With the observability stack up (observability/compose.yaml), export
# K6_PROMETHEUS_RW_SERVER_URL=http://localhost:9090/api/v1/write to see the run live in Grafana next to the app's own
# metrics ("Quick Commerce load test" dashboard).
set -euo pipefail

cd "$(dirname "$0")"
profile="${1:-smoke}"
shift || true

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
name="${profile}-${stamp}"
mkdir -p results

outputs=()
if [[ -n "${K6_PROMETHEUS_RW_SERVER_URL:-}" ]]; then
    outputs+=(--out experimental-prometheus-rw)
    export K6_PROMETHEUS_RW_TREND_STATS="${K6_PROMETHEUS_RW_TREND_STATS:-p(50),p(95),p(99),max}"
fi

export K6_NO_USAGE_REPORT=true
set +e
k6 run -e PROFILE="$profile" --tag testid="$name" --summary-export "results/${name}.json" ${outputs[@]+"${outputs[@]}"} "$@" \
    test.js 2>&1 | tee "results/${name}.txt"
status=${PIPESTATUS[0]}
set -e
echo "Results: load-tests/results/${name}.txt and .json (k6 exit code ${status}; 99 means a threshold failed)"
exit "$status"
