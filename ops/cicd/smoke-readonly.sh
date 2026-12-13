#!/bin/bash
set -euo pipefail
: "${QUIZHUB_PRODUCTION_URL:?Set the production HTTPS base URL in the installed wrapper}"
base=${QUIZHUB_PRODUCTION_URL%/}
[[ "$base" == https://* ]]
curl --max-time 10 -fsS "$base/api/v1/discover/categories" | jq -e 'has("data")' >/dev/null
status=$(curl --max-time 10 -sS -o /dev/null -w '%{http_code}' "$base/api/v1/auth/me")
[[ "$status" == 401 ]]
