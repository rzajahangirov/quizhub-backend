#!/bin/bash
set -euo pipefail
umask 077
export LC_ALL=C

repo=ghcr.io/rzajahangirov/quizhub-backend
source=https://github.com/rzajahangirov/quizhub-backend
sha=${1:-}
digest=${2:-}
environment=${3:-}
operation=${4:-}
generation=${5:-}
expected_current=${6:-}
[[ "$sha" =~ ^[a-f0-9]{40}$ && "$digest" =~ ^sha256:[a-f0-9]{64}$ && "$generation" =~ ^[0-9]{20}-[0-9]{20}$ ]] || exit 10
case "$environment" in
  staging) root=/opt/quizhub ;;
  production) root=/opt/quizhub-production ;;
  *) exit 10 ;;
esac
case "$operation" in
  deploy) [[ "$expected_current" == none ]] || exit 10 ;;
  rollback) [[ "$expected_current" =~ ^sha256:[a-f0-9]{64}$ && "$expected_current" != "$digest" ]] || exit 10 ;;
  *) exit 10 ;;
esac
cd "$root"
[[ -f config/owner-enabled && -f config/deployment-environment && -f config/current-release ]] || exit 10
[[ $(<config/deployment-environment) == "$environment" ]] || exit 10

exec 9>config/deploy.lock
flock -w 20 9 || exit 10
image="$repo@$digest"
IFS=$'\t' read -r previous_sha previous < config/current-release
[[ "$previous" == "$repo@"* && "${previous#"$repo@"}" =~ ^sha256:[a-f0-9]{64}$ ]] || exit 10
[[ "$previous_sha" =~ ^[a-f0-9]{40}$ ]] || exit 10

log() {
  jq -cn --arg ts "$(date -u +%FT%TZ)" --arg revision "$sha" --arg digest "$digest" --arg previous "$previous" \
    --arg generation "$generation" --arg env "$environment" --arg mode "$operation" --arg event "$1" \
    '{timestamp:$ts,revision:$revision,digest:$digest,previous:$previous,generation:$generation,environment:$env,operation:$mode,event:$event}' \
    | tee -a config/deployment.jsonl
}

label() {
  docker image inspect --format "{{index .Config.Labels \"$2\"}}" "$1"
}

running_image() {
  local container running expected
  container=$(QUIZHUB_IMAGE="$1" scripts/compose ps -q backend) &&
    [[ -n "$container" ]] &&
    running=$(docker inspect --format '{{.Image}}' "$container") &&
    expected=$(docker image inspect --format '{{.Id}}' "$1") &&
    [[ -n "$running" && "$running" == "$expected" ]]
}

verify_release() {
  local target="$1" version
  version=$(label "$target" org.quizhub.migrations.version) &&
    [[ "$version" =~ ^[1-9][0-9]*$ ]] &&
    running_image "$target" &&
    scripts/health-check.sh &&
    QUIZHUB_IMAGE="$target" scripts/verify-migrations.sh "$version" &&
    scripts/smoke-readonly.sh
}

activate() {
  QUIZHUB_IMAGE="$1" scripts/compose config --quiet &&
    QUIZHUB_IMAGE="$1" scripts/compose up -d --no-deps --no-build --wait --wait-timeout 150 backend &&
    verify_release "$1"
}

if [[ -e config/recovery-required ]]; then
  log unresolved_previous_activation
  exit 31
fi
if [[ -f config/deployment-generation ]]; then
  IFS=$'\t' read -r last_generation last_sha last_digest last_operation < config/deployment-generation
  [[ "$last_generation" =~ ^[0-9]{20}-[0-9]{20}$ ]] || exit 31
  if [[ "$generation" < "$last_generation" ]]; then
    log stale_generation
    exit 10
  fi
  if [[ "$generation" == "$last_generation" ]]; then
    if [[ "$sha" == "$last_sha" && "$digest" == "$last_digest" && "$operation" == "$last_operation" &&
          "$image" == "$previous" && "$sha" == "$previous_sha" ]] && verify_release "$previous"; then
      log already_current
      exit 0
    fi
    log generation_already_used
    exit 10
  fi
fi
if [[ "$operation" == rollback ]]; then
  if [[ "$previous" != "$repo@$expected_current" || ! -f "config/verified-releases/$sha" ||
        $(<"config/verified-releases/$sha") != "$image" ]]; then
    log rollback_precondition_failed
    exit 10
  fi
fi

log starting
if ! scripts/preflight.sh || ! docker pull --platform linux/amd64 "$image"; then
  log preflight_failed
  exit 20
fi
if [[ $(label "$image" org.opencontainers.image.revision) != "$sha" ||
      $(label "$previous" org.opencontainers.image.revision) != "$previous_sha" ||
      $(label "$image" org.opencontainers.image.source) != "$source" ||
      $(label "$previous" org.opencontainers.image.source) != "$source" ]] || ! running_image "$previous"; then
  log image_identity_failed
  exit 20
fi
current_schema=$(label "$previous" org.quizhub.migrations.sha256)
candidate_schema=$(label "$image" org.quizhub.migrations.sha256)
[[ "$current_schema" =~ ^[a-f0-9]{64}$ && "$candidate_schema" =~ ^[a-f0-9]{64}$ ]] || exit 20
if [[ "$current_schema" != "$candidate_schema" ]]; then
  if [[ "$operation" == rollback ]]; then
    log incompatible_rollback_schema
    exit 10
  fi
  if [[ ! -f "config/approved-migrations/$sha" || $(<"config/approved-migrations/$sha") != "$digest" ]]; then
    log schema_approval_missing
    exit 20
  fi
fi

if [[ "$image" == "$previous" ]]; then
  verify_release "$previous" || exit 30
else
  if ! scripts/backup.sh; then
    log backup_failed
    exit 20
  fi
  mkdir -p config/verified-releases
  printf '%s\n' "$previous" > "config/verified-releases/$previous_sha"
  printf '%s\t%s\t%s\n' "$generation" "$sha" "$image" > config/recovery-required
fi
printf '%s\t%s\t%s\t%s\n' "$generation" "$sha" "$digest" "$operation" > config/deployment-generation.next
mv -f config/deployment-generation.next config/deployment-generation

if [[ "$image" == "$previous" ]]; then
  log already_current
  exit 0
fi
if ! activate "$image"; then
  log readiness_migration_or_smoke_failed
  if [[ "$current_schema" == "$candidate_schema" ]] && activate "$previous"; then
    rm -f config/recovery-required
    log app_rolled_back
    exit 30
  fi
  log manual_recovery_required
  exit 31
fi

printf '%s\t%s\n' "$sha" "$image" > config/current-release.next
mv -f config/current-release.next config/current-release
printf '%s\n' "$image" > "config/verified-releases/$sha"
if [[ "$current_schema" != "$candidate_schema" ]]; then
  mkdir -p config/applied-migrations
  mv config/recovery-required "config/applied-migrations/$sha"
else
  rm -f config/recovery-required
fi
log deployed
