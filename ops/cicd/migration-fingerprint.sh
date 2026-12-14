#!/bin/bash
set -euo pipefail
ref=${1:?Supply Git revision}
tree=$(git ls-tree -r --full-tree "$ref" -- src/main/resources/db/migration/)
[[ -n "$tree" ]]
printf '%s\n' "$tree" | sha256sum | cut -d' ' -f1
