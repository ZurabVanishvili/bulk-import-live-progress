#!/usr/bin/env bash
# End-to-end API demo against the docker compose stack:
# generate 200k rows -> log in -> upload -> follow progress -> download the error CSV.
#
#   docker compose up -d --build --wait
#   ./scripts/demo.sh
#
# Needs bash, curl and node. BASE_URL defaults to the nginx frontend, which proxies /api.
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8083}"
USER_NAME="${DEMO_USER:-alice}"
PASSWORD="${DEMO_USER_PASSWORD:-demo-user-pass}"
FILE="${FILE:-data/customers-200k.csv}"
JAR="$(mktemp)"
trap 'rm -f "$JAR"' EXIT

cd "$(dirname "$0")/.."
[ -f "$FILE" ] || node scripts/generate-customers.mjs --rows 200000 --out "$FILE"

json_field() { sed -n "s/.*\"$1\":\"\{0,1\}\([^,\"}]*\).*/\1/p"; }
xsrf() { awk '$6 == "XSRF-TOKEN" { print $7 }' "$JAR"; }

curl -s -c "$JAR" -b "$JAR" "$BASE_URL/api/auth/csrf" > /dev/null
curl -s -f -c "$JAR" -b "$JAR" -H "X-XSRF-TOKEN: $(xsrf)" \
  --data-urlencode "username=$USER_NAME" --data-urlencode "password=$PASSWORD" \
  "$BASE_URL/api/auth/login" > /dev/null
echo "Logged in as $USER_NAME"

created=$(curl -s -f -c "$JAR" -b "$JAR" -H "X-XSRF-TOKEN: $(xsrf)" -F "file=@$FILE;type=text/csv" "$BASE_URL/api/imports")
job_id=$(echo "$created" | json_field jobId)
echo "Uploaded $FILE -> job $job_id ($(echo "$created" | json_field totalRows) rows)"

while true; do
  job=$(curl -s -f -b "$JAR" "$BASE_URL/api/imports/$job_id")
  status=$(echo "$job" | json_field status)
  printf '\r%-10s processed %s, failed %s   ' "$status" \
    "$(echo "$job" | json_field processedRows)" "$(echo "$job" | json_field failedRows)"
  case "$status" in COMPLETED|FAILED|CANCELLED) break ;; esac
  sleep 0.5
done
echo

curl -s -f -b "$JAR" -o "data/errors-$job_id.csv" "$BASE_URL/api/imports/$job_id/errors"
echo "Error report: data/errors-$job_id.csv ($(($(wc -l < "data/errors-$job_id.csv") - 1)) errors)"
head -n 4 "data/errors-$job_id.csv"
