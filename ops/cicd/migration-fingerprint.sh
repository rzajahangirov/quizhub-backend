#!/bin/bash
set -euo pipefail
ref=${1:?Supply Git revision}
git ls-tree -r --full-tree "$ref" -- src/main/resources/db/migration/ | sha256sum | cut -d' ' -f1
