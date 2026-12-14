#!/bin/bash
set -euo pipefail
expected=${1:-}
[[ "$expected" =~ ^[1-9][0-9]*$ ]]

service=${QUIZHUB_DB_SERVICE:-db}
[[ "$service" =~ ^[a-zA-Z0-9_-]+$ ]]
receipt=$(scripts/compose exec -T "$service" sh -ec '
  export PGPASSWORD=${POSTGRES_PASSWORD:?}
  exec psql -XAt -v ON_ERROR_STOP=1 -U "${POSTGRES_USER:?}" -d "${POSTGRES_DB:?}"
' <<'SQL'
select coalesce((select version from public.flyway_schema_history where success and version is not null
                 order by installed_rank desc limit 1), '') || '|' ||
       (select count(*) from public.flyway_schema_history where not success);
SQL
)
[[ "$receipt" == "$expected|0" ]]
printf 'Flyway validated at V%s\n' "$expected"
