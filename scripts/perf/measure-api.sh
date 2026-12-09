#!/usr/bin/env bash
# Times representative API calls (server-side + HTTP on localhost). Each request runs once as warm-up and then
# RUNS times; min/median/max of curl's time_total are printed in milliseconds.
#
#   BASE=http://localhost:8080 scripts/perf/measure-api.sh
#
# Ids below refer to the full dataset generated with the default seed (scripts/generate-data.sh full).
set -euo pipefail

BASE="${BASE:-http://localhost:8080}"
RUNS="${RUNS:-7}"
PUBLISHER_ATTRIBUTE="${PUBLISHER_ATTRIBUTE:-17}"
BRAND_ATTRIBUTE="${BRAND_ATTRIBUTE:-1}"

measure() {
  local label="$1" path="$2"
  curl -sf -o /dev/null "$BASE$path"
  local times=()
  for _ in $(seq "$RUNS"); do
    times+=("$(curl -sf -o /dev/null -w '%{time_total}' "$BASE$path")")
  done
  printf '%s\n' "${times[@]}" | sort -n | awk -v label="$label" -v path="$path" '
    { t[NR] = $1 * 1000 }
    END { printf "%-48s min %6.1f  median %6.1f  max %6.1f ms   %s\n", label, t[1], t[int((NR + 1) / 2)], t[NR], path }'
}

measure "list: first page (default sort)" "/api/products"
measure "list: sort by name" "/api/products?sort=name,asc"
measure "list: deep page (offset 100k)" "/api/products?page=4000&size=25"
measure "list: last page (offset 199,975)" "/api/products?page=7999&size=25"
measure "search: name substring" "/api/products?search=silent"
measure "search: rare name substring" "/api/products?search=xyzzy"
measure "search: EAN prefix" "/api/products?search=4006"
measure "filter: root category subtree" "/api/products?categoryId=2"
measure "filter: status + category subtree" "/api/products?categoryId=9&status=DRAFT"
measure "filter: popular dictionary value" "/api/products?attributeId=$BRAND_ATTRIBUTE&dictionaryValueId=50001"
measure "filter: rare publisher value" "/api/products?attributeId=$PUBLISHER_ATTRIBUTE&dictionaryValueId=2001"
measure "combined: search + category + dictionary" "/api/products?search=the&categoryId=1&attributeId=$PUBLISHER_ATTRIBUTE&dictionaryValueId=1"
measure "product details" "/api/products/123456"
measure "category tree" "/api/categories"
measure "effective attributes (deep category)" "/api/categories/15/attributes"
measure "autocomplete: 2-char prefix (50k dict)" "/api/dictionaries/1/values?query=lo&size=20"
measure "autocomplete: multi-word prefix" "/api/dictionaries/1/values?query=lotus%20ar&size=20"
measure "autocomplete: infix" "/api/dictionaries/1/values?query=verse&size=20"
measure "autocomplete: no query (first page)" "/api/dictionaries/1/values?size=20"
