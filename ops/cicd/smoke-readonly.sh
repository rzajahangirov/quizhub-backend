#!/bin/bash
set -euo pipefail
base=${QUIZHUB_SMOKE_URL:?Set the host-managed HTTPS base URL in the installed wrapper}
base=${base%/}
[[ "$base" =~ ^https://[a-zA-Z0-9.-]+(:[0-9]{1,5})?$ ]]
common=(--max-time 10 --silent --show-error)
if [[ -n "${QUIZHUB_SMOKE_CA_FILE:-}" ]]; then common+=(--cacert "$QUIZHUB_SMOKE_CA_FILE"); fi
curl "${common[@]}" --fail "$base/api/v1/discover/categories" | jq -e '.data | type == "array"' >/dev/null
status=$(curl "${common[@]}" -o /dev/null -w '%{http_code}' "$base/api/v1/auth/me")
[[ "$status" == 401 ]]
