#!/usr/bin/env bash
# Regenerates the catalog dataset inside the Docker Compose stack.
#
#   scripts/generate-data.sh small            # ~5k products (same as the Compose default seed)
#   scripts/generate-data.sh full             # 200k products, ~4M attribute values
#   scripts/generate-data.sh full --if-empty  # only if the catalog has no data
#
# Default mode is "reset": ALL catalog data (including bulk jobs) is deleted first.
# The running backend is stopped during generation and started again afterwards.
set -euo pipefail

profile="${1:-}"
mode="reset"
if [[ "${2:-}" == "--if-empty" ]]; then
  mode="if-empty"
fi
if [[ "$profile" != "small" && "$profile" != "full" ]]; then
  echo "usage: $0 small|full [--if-empty]" >&2
  exit 1
fi

cd "$(dirname "$0")/.."

if [[ "$mode" == "reset" ]]; then
  echo "This deletes all catalog data in the Compose database and generates the '$profile' dataset."
  if [[ "${CONFIRM:-}" != "yes" ]]; then
    read -r -p "Type 'yes' to continue: " answer
    [[ "$answer" == "yes" ]] || { echo "Aborted."; exit 1; }
  fi
fi

docker compose up -d --wait postgres
docker compose stop backend >/dev/null 2>&1 || true

docker compose run --rm --no-deps \
  -e GENERATOR_ENABLED=true \
  -e GENERATOR_PROFILE="$profile" \
  -e GENERATOR_MODE="$mode" \
  -e GENERATOR_EXIT=true \
  -e BULK_WORKER_ENABLED=false \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  backend

docker compose up -d --wait backend frontend
echo "Done. Invariant check: docker compose exec -T postgres psql -U catalog -d catalog < scripts/sql/verify-invariant.sql"
