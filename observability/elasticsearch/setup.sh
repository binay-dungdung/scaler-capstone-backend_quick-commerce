#!/bin/sh
# Log retention and the Kibana data view. Runs once when the stack starts and can be run again safely.
set -eu
ES=http://elasticsearch:9200
KIBANA=http://kibana:5601

# Logs roll over to a new backing index every day (or at 10 GB) and are deleted 14 days after rolling over
curl -fsS -X PUT "$ES/_ilm/policy/quickcommerce-logs" -H 'Content-Type: application/json' -d '{
  "policy": {
    "phases": {
      "hot": { "actions": { "rollover": { "max_age": "1d", "max_primary_shard_size": "10gb" } } },
      "delete": { "min_age": "14d", "actions": { "delete": {} } }
    }
  }
}'
echo

# Elasticsearch's built-in logs-*-* template uses the logs@custom component when it exists; one replica is pointless
# on one node
curl -fsS -X PUT "$ES/_component_template/logs@custom" -H 'Content-Type: application/json' -d '{
  "template": {
    "settings": { "index.lifecycle.name": "quickcommerce-logs", "index.number_of_replicas": 0 }
  }
}'
echo

# The data view waits for Kibana, which starts after Elasticsearch
for attempt in $(seq 1 60); do
  if curl -fs "$KIBANA/api/status" > /dev/null 2>&1; then
    break
  fi
  sleep 5
done
curl -fsS -X POST "$KIBANA/api/data_views/data_view" -H 'kbn-xsrf: true' -H 'Content-Type: application/json' -d '{
  "override": true,
  "data_view": {
    "id": "quickcommerce-logs",
    "name": "Quick Commerce logs",
    "title": "logs-quickcommerce-*",
    "timeFieldName": "@timestamp"
  }
}' > /dev/null
echo "Kibana data view quickcommerce-logs is ready"
