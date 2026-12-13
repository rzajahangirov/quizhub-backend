#!/bin/bash
set -euo pipefail
umask 077
root=/opt/quizhub-production
repo=ghcr.io/rzajahangirov/quizhub-backend
sha=${1:-}
digest=${2:-}
[[ "$sha" =~ ^[a-f0-9]{40}$ && "$digest" =~ ^sha256:[a-f0-9]{64}$ ]]
cd "$root"
[[ -f config/owner-enabled && -f config/current-release ]]
exec 9>config/deploy.lock
flock -w 20 9
image="$repo@$digest"
IFS=$'\t' read -r previous_sha previous < config/current-release
[[ "$previous" == "$repo@"* && "${previous#"$repo@"}" =~ ^sha256:[a-f0-9]{64}$ ]]
[[ "$previous_sha" =~ ^[a-f0-9]{40}$ ]]

log() {
  jq -cn --arg ts "$(date -u +%FT%TZ)" --arg revision "$sha" --arg digest "$digest" --arg event "$1" \
    '{timestamp:$ts,revision:$revision,digest:$digest,event:$event}' | tee -a config/deployment.jsonl
}

activate() {
  QUIZHUB_IMAGE="$1" scripts/compose config --quiet &&
    QUIZHUB_IMAGE="$1" scripts/compose up -d --no-deps --wait --wait-timeout 150 backend &&
    scripts/health-check.sh &&
    scripts/smoke-readonly.sh
}

label() {
  docker image inspect --format "{{index .Config.Labels \"$2\"}}" "$1"
}

log starting
if [[ -e config/recovery-required ]]; then
  log unresolved_previous_schema_change
  exit 1
fi
if [[ "$previous" == "$image" ]]; then
  scripts/health-check.sh
  scripts/smoke-readonly.sh
  log already_current
  exit 0
fi
scripts/preflight.sh
docker pull --platform linux/amd64 "$image"
test "$(label "$image" org.opencontainers.image.revision)" = "$sha"
test "$(label "$previous" org.opencontainers.image.revision)" = "$previous_sha"
current_schema=$(label "$previous" org.quizhub.migrations.sha256)
candidate_schema=$(label "$image" org.quizhub.migrations.sha256)
[[ "$current_schema" =~ ^[a-f0-9]{64}$ && "$candidate_schema" =~ ^[a-f0-9]{64}$ ]]
if [[ "$current_schema" != "$candidate_schema" ]]; then
  if [[ ! -f "config/approved-migrations/$sha" || $(<"config/approved-migrations/$sha") != "$digest" ]]; then
    log schema_approval_missing
    exit 1
  fi
fi
scripts/backup.sh
if [[ "$current_schema" != "$candidate_schema" ]]; then
  printf '%s\t%s\n' "$sha" "$image" > config/recovery-required
fi
if ! activate "$image"; then
  log readiness_or_smoke_failed
  if [[ "$current_schema" == "$candidate_schema" ]] && activate "$previous"; then
    log app_rolled_back
  else
    log manual_recovery_required
  fi
  exit 1
fi
# current-release is a single authoritative pointer; the Compose wrapper must
# read it when invoked without an explicit QUIZHUB_IMAGE.
printf '%s\t%s\n' "$sha" "$image" > config/current-release.next
mv -f config/current-release.next config/current-release
if [[ -e config/recovery-required ]]; then
  mkdir -p config/applied-migrations
  mv config/recovery-required "config/applied-migrations/$sha"
fi
log deployed
