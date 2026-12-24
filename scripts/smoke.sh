#!/usr/bin/env bash
set -euo pipefail
export APP_PORT="${APP_PORT:-18080}"
base="http://127.0.0.1:$APP_PORT"
java -jar target/procureguard-1.0.0.jar > target/runtime.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true' EXIT
for i in {1..60}; do
  if curl --silent --fail "$base/actuator/health" >/dev/null; then break; fi
  sleep 1
done
curl --fail --silent "$base/actuator/health" | grep -q 'UP'
key="smoke-$(date +%s)-$RANDOM"
payload='{"item":"Demo marker packs","quantity":3,"purpose":"Synthetic classroom supplies"}'
response=$(curl --fail --silent -X POST -H "Authorization: Bearer $DEMO_ALICE_KEY" -H "Idempotency-Key: $key" -H 'Content-Type: application/json' -d "$payload" "$base/api/requests")
id=$(printf '%s' "$response" | python3 -c 'import json,sys; print(json.load(sys.stdin)["id"])')
code=$(curl --silent -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $DEMO_BOB_KEY" "$base/api/requests/$id")
test "$code" = 404
curl --fail --silent -X POST -H "Authorization: Bearer $DEMO_REVIEWER_KEY" -H 'Content-Type: application/json' -d '{"expectedVersion":0,"decision":"APPROVED","reason":"Approved synthetic request"}' "$base/api/requests/$id" | python3 -c 'import json,sys; data=json.load(sys.stdin); assert data["status"]=="APPROVED" and data["version"]==1'
curl --fail --silent -H "Authorization: Bearer $DEMO_AUDITOR_KEY" "$base/api/requests/$id/history" | python3 -c 'import json,sys; events=json.load(sys.stdin); assert [x["eventType"] for x in events] == ["CREATED","APPROVED"]'
echo "Packaged HTTP smoke: health, create, ownership denial, decision, audit PASS"
