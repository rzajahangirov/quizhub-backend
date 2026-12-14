#!/usr/bin/env bash
set -euo pipefail

migration_dir=src/main/resources/db/migration
v2_seed=326ffa4533bf8fa4ebef6cfef4a59bcc91476ade
check_base() {
  local changes
  changes=$(git diff --diff-filter=DMRT --name-only "$1" HEAD -- "$migration_dir")
  if [[ -n "$changes" ]]; then
    printf 'Existing Flyway migrations changed relative to %s:\n%s\n' "$1" "$changes" >&2
    exit 1
  fi
}
check_base "$v2_seed"
if [[ ${BASE:-} =~ ^[0-9a-f]{40}$ ]] && git cat-file -e "$BASE^{commit}" 2>/dev/null; then
  check_base "$BASE"
fi
python3 - "$migration_dir" <<'PY'
from pathlib import Path
import re
import sys

files = Path(sys.argv[1]).glob('*.sql')
versions = []
for path in files:
    match = re.fullmatch(r'V([1-9][0-9]*)__.+\.sql', path.name)
    if not match:
        sys.exit(f'Invalid Flyway migration name: {path.name}')
    versions.append(int(match[1]))
if sorted(versions) != list(range(1, len(versions) + 1)):
    sys.exit('Expected unique, consecutive Flyway migration versions')
print(f'Validated V1–V{len(versions)}')
PY
