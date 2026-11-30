#!/usr/bin/env bash
set -euo pipefail

CONNECT_URL="${CONNECT_URL:-http://localhost:8093}"
MODE="${1:-per-service}" # Use 'per-service' (production) or 'unified' (dev/staging)

echo "Waiting for Debezium Kafka Connect at ${CONNECT_URL}..."
until curl -sf "${CONNECT_URL}/connectors" > /dev/null; do
  sleep 3
done

if [ "${MODE}" = "unified" ]; then
  FILES=("debezium/connectors/wms-unified-outbox-connector.json")
else
  FILES=(
    "debezium/connectors/wms-inbound-outbox-connector.json"
    "debezium/connectors/wms-order-outbox-connector.json"
    "debezium/connectors/wms-inventory-outbox-connector.json"
    "debezium/connectors/wms-rules-outbox-connector.json"
    "debezium/connectors/wms-shipping-outbox-connector.json"
  )
fi

for f in "${FILES[@]}"; do
  echo "Registering connector from ${f}..."
  curl -sS -X POST "${CONNECT_URL}/connectors"     -H "Content-Type: application/json"     -d @"${f}" | sed 's/^/  /'
  echo ""
done

echo "Active connectors:"
curl -sS "${CONNECT_URL}/connectors?expand=status"
echo ""
