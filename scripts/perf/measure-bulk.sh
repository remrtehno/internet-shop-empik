#!/usr/bin/env bash
# Creates a FILTER bulk job and reports creation latency and processing time (from the job's own timestamps).
#
#   BASE=http://localhost:8080 scripts/perf/measure-bulk.sh '{"categoryId":2}' 1 50002
#
# Arguments: filter JSON, attribute id, one dictionary value id (defaults: Electronics subtree, Brand).
set -euo pipefail

BASE="${BASE:-http://localhost:8080}"
DEFAULT_FILTER='{"categoryId":2}'
FILTER="${1:-$DEFAULT_FILTER}"
ATTRIBUTE="${2:-1}"
VALUE="${3:-50002}"

body="{\"selection\":{\"mode\":\"FILTER\",\"filters\":$FILTER},\"attributeId\":$ATTRIBUTE,\"values\":[$VALUE]}"
created=$(curl -sf -w '\n%{time_total}' -X POST "$BASE/api/bulk-jobs" -H 'Content-Type: application/json' -d "$body")
job=$(echo "$created" | head -1)
echo "creation (snapshot) latency: $(echo "$created" | tail -1 | awk '{printf "%.0f ms", $1 * 1000}')"
id=$(echo "$job" | python3 -c 'import sys, json; print(json.load(sys.stdin)["id"])')

while true; do
  state=$(curl -sf "$BASE/api/bulk-jobs/$id")
  status=$(echo "$state" | python3 -c 'import sys, json; print(json.load(sys.stdin)["status"])')
  case "$status" in PENDING|RUNNING) sleep 1 ;; *) break ;; esac
done

echo "$state" | python3 -c '
import sys, json
from datetime import datetime
j = json.load(sys.stdin)
parse = lambda s: datetime.fromisoformat(s.replace("Z", "+00:00"))
secs = (parse(j["finishedAt"]) - parse(j["startedAt"])).total_seconds()
print("status %s: total %d, updated %d, skipped %d, failed %d, conflicts %d" % (j["status"], j["totalCount"],
      j["updatedCount"], j["skippedCount"], j["failedCount"], j["conflictCount"]))
print("processing time %.1f s (%.0f products/s)" % (secs, j["processedCount"] / secs if secs else 0))
'
