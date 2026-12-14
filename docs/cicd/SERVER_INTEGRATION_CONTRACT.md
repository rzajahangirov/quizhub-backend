# Unified QuizHub EC2 deployment contract

The owner confirmed restricted staging on `https://quizhub-api.duckdns.org` with Caddy and trusted TLS. A direct unauthenticated request to the public API returned 403. Preserve the staging gateway. Production uses a different host and a separate stack. This repository contains the agreed deployment interface and helper scripts for review. It has not installed them on EC2, invoked AWS SSM, or changed any live service.

## Handoff provenance and workflow ownership

Bundle prerequisite `326ffa4533bf8fa4ebef6cfef4a59bcc91476ade`. Original server commits are `91d4633aa012f96cbf06420ab1bbbf7569348e16` and `edad0c8d25e67a5a621913e92243c780795c726f`. SHA-256 checksums matched the transferred manifest, and both patch diffs matched the corresponding bundle commits. The original commits are retained as merge ancestry. The combined implementation keeps only `.github/workflows/backend-release.yml` and the single `ops/cicd` deployment runner. The handoff `release-main.yml` workflow was superseded during integration, so there is no second trigger.

## GitHub settings and AWS authorization

- Protected GitHub environments are `release-publication`, `quizhub-staging` and `quizhub-production`. Restrict them to main and required reviewers. The automatic production variable `PRODUCTION_AUTO_DEPLOY_ENABLED` remains false or unset. The release workflow must be reachable from reviewed main after V2. The workflow checks main freshness before SSM and refuses production deployment to the current staging instance.
- Set `QUIZHUB_RELEASE_ENABLED`, `QUIZHUB_ACTIVE_ENVIRONMENT`, `STAGING_DEPLOY_ENABLED`, `PRODUCTION_DEPLOY_ENABLED`, `PRODUCTION_AUTO_DEPLOY_ENABLED` as documented in the workflow guide. Activating staging does not activate production.
- In each deployment environment, set `AWS_DEPLOY_ROLE_ARN`, `SSM_INSTANCE_ID`, `SSM_DOCUMENT_NAME` and `SSM_DOCUMENT_VERSION`. Names are exactly `QuizHubDeployStaging` and `QuizHubDeployProduction`; pin the reviewed numeric version. Set `API_HTTPS_ORIGIN` for production. For staging it is optional when public unauthenticated smoke is intentionally blocked. In that case SSM relies on the mandatory host-side TLS smoke.
- GitHub OIDC subject is `repo:rzajahangirov/quizhub-backend:environment:quizhub-staging` or the `quizhub-production` equivalent. Audience is `sts.amazonaws.com`. Use separate roles in `eu-central-1` and restrict each role's `ssm:SendCommand` to its own approved document and EC2 instance. Allow `ssm:GetCommandInvocation` for monitoring results at the narrowest supported scope. Do not grant IAM modification, instance shell access or the generic `AWS-RunShellScript` document to the workflow role. The EC2 managed-node profile is separate from both GitHub roles.
- Publish GHCR image `ghcr.io/rzajahangirov/quizhub-backend` with trusted Actions package write. If private, configure read-only registry credentials in a root-only credential store on the managed host. AWS identity, GHCR read credentials and application secrets have separate lifetimes.
- Install the reviewed document body from `ops/cicd/ssm-document.yaml` for the corresponding environment. Require an SSM agent supporting `interpolationType: ENV_VAR`. For each document, configure the Environment parameter's `allowedValues` to its single assigned environment before registering it. Set the numeric version in the matching GitHub environment. Confirm that the IAM role cannot dispatch another document or instance. [AWS Run Command](https://docs.aws.amazon.com/systems-manager/latest/userguide/run-command-setting-up.html), [SSM parameters](https://docs.aws.amazon.com/systems-manager/latest/userguide/documents-syntax-data-elements-parameters.html)

## Server installation contract

| Component | Staging | Production |
|---|---|---|
| Root | `/opt/quizhub` | `/opt/quizhub-production` |
| Root marker | `config/deployment-environment` contains `staging` | Contains `production` |
| Gateway | Caddy restricts public API access and admits a protected Vercel Preview relay using the agreed server-only credential | Separate Caddy HTTPS origin after owner approval |
| Local network | Keep the existing private Compose network | Separate Compose project, DB/volumes, network and runtime secrets |

Keep the files root-owned and restrict app/registry secrets. Install `deploy-image.sh`, `smoke-readonly.sh` and `verify-migrations.sh` beneath the environment root's `scripts/` directory only when the server agent completes its own dry run. Maintain the existing host-owned `scripts/compose`, `scripts/preflight.sh`, `scripts/backup.sh` and `scripts/health-check.sh`. The Compose wrapper accepts an explicit `QUIZHUB_IMAGE` digest. If absent, it reads the second TSV field of `config/current-release`. The backend service is `backend`. The database service defaults to `db`, or can be set in the server configuration with `QUIZHUB_DB_SERVICE`. PostgreSQL service exposes its existing `POSTGRES_DB`, `POSTGRES_USER`, and `POSTGRES_PASSWORD` internally for the read-only Flyway check. Maintain the private Spring datasource URL, JWT secret, exact `APP_ALLOWED_ORIGINS`, and `APP_AUTH_COOKIE_SECURE=true`.

Initialize the previous healthy release as `<sha> TAB <image-reference>` in `config/current-release` after establishing known-good metadata and running image identity. Existing locally built images with missing OCI labels must be bootstrapped by the server operator with a verified baseline and recorded evidence. The unlabelled image is deliberately ineligible for rotation by this runner. The owner-only `config/owner-enabled` file is installed only after review.

The SSM document passes six quoted values to `scripts/deploy-image.sh`.

```text
<revision> <sha256:digest> <staging|production> <deploy|rollback>
<20-digit-epoch>-<20-digit-run-id> <none|expected-current-sha256:digest>
```

A production manual rollback and staging rollback use the same interface: a known healthy target digest, exact current digest precondition, unchanged migration fingerprint and protected GitHub environment. Do not invoke production rollback with a guessed previous SHA or schema.

## Verification, backup and failure behavior

- The runner uses the local file lock, validates the generation and running image, and rejects stale or unapproved input. The candidate is pulled by immutable digest. Revision, source and migration labels are checked. `config/verified-releases/` is populated only from known-good current or verified releases.
- `scripts/preflight.sh` checks memory, disk, Compose, PostgreSQL and registry readiness. `scripts/backup.sh` verifies archive checksum and catalog readability and creates a durable backup record. A failure stops replacement. Restore rehearsal targets only an isolated DB.
- If the Git-derived migration fingerprint changes, the operator must first place the exact candidate digest in `config/approved-migrations/<sha>`. The runner leaves `config/recovery-required` if activation is interrupted or a changed schema fails. `verify-migrations.sh` checks expected Flyway version and failed entries read-only after the application starts.
- Only the backend is recreated with `--no-deps --no-build`. Confirm private readiness and liveness through the host health script, exact Docker image identity, Flyway version, and read-only API status. For staging, the owner can set `QUIZHUB_SMOKE_URL` to a server-local HTTPS origin and `QUIZHUB_SMOKE_CA_FILE` to its trusted CA where applicable. Never disable certificate checks. Host smoke calls `/api/v1/discover/categories` and expects 401 from `/api/v1/auth/me` without an app credential.
- Same-fingerprint readiness/validation failure attempts an application-only rollback. A changed fingerprint, interrupted replacement, or failed rollback leaves the recovery marker for operator review. The runner never restores a database or downgrades schema. It records events as JSONL and replaces the current pointer atomically.
- SSM sends one bounded command with a 120-second delivery timeout and 720-second execution timeout. Workflow polling ends after approximately 15 minutes. A workflow timeout does not prove the remote operation stopped. Check the server receipt and SSM command status before retrying.
- Exit code 0 means verified activation or identical verified retry. Codes 10, 20, 30 and 31 represent rejected input/stale state, preflight/backup failure, failed activation with compatible app recovery or unchanged image, and manual recovery respectively. Unexpected shell/runtime failures also remain nonzero and must be investigated.

## Vercel staging gateway

Use only the exact protected Preview HTTPS origin supplied by its Vercel deployment. Confirm the existing dedicated Caddy header name and coordinate it with `QUIZHUB_STAGING_GATEWAY_HEADER` plus `QUIZHUB_STAGING_GATEWAY_SECRET` in Preview-only server configuration. Never publish the value. Keep direct API access denied without the credential. At Caddy, validate the relay credential and remove that header before proxying to Spring. Preserve app `Authorization`, `Cookie`, `Origin`, status codes, `Set-Cookie`, multipart and binary bodies. Add the exact approved Preview HTTPS origin to the Spring trusted origins. Internal health smoke may use private TLS and a trusted CA. Do not make actuator or PostgreSQL publicly reachable.

### Optional staging demo data

Builds from `feature/product-expansion-v2` merged here contain `DemoDataInitializer`. To show sample data on staging, add `APP_DEMO_DATA_ENABLED=true` and `APP_DEMO_DATA_PASSWORD` (12–72 bytes, root-only, never in Git or logs) to the staging runtime configuration and start the new image once. The initializer creates one teacher and three `@demo.test` students with quizzes, attempts, a classroom, essays and live sessions in a single transaction, logs only the emails, and does nothing when any demo account exists. Turn the flag off again after `Demo data created` appears. Never set it on production.

### Preview gateway handoff checklist for the server agent

The frontend relay (`server/quizhub-staging-relay.ts` on the frontend `feature/cicd-production-pipeline`) fixes these points. The live Caddyfile was not available to the CI/CD agent, so the snippet below is a sketch to adapt, not the deployed configuration.

- **Header name.** The relay only sends a header whose name matches `^x-quizhub-[a-z0-9-]{1,50}$` (case-insensitive), for example `X-QuizHub-Staging-Gateway`. If Caddy already checks a differently named header, rename it there or agree on a new one; the relay will not send another form.
- **Credential.** 16–512 printable ASCII characters, stored as a Sensitive Preview-only Vercel variable and in root-only server configuration. Never in Git, query strings, logs or CLI arguments.
- **Caddy behavior.** Admit `/api/v1/*` only when the header matches, delete it before `reverse_proxy`, keep everything else returning 403. Example shape:

  ```caddyfile
  quizhub-api.duckdns.org {
      @relay {
          path /api/v1/*
          header X-QuizHub-Staging-Gateway {$QUIZHUB_STAGING_GATEWAY_SECRET}
      }
      handle @relay {
          request_header -X-QuizHub-Staging-Gateway
          reverse_proxy backend:8080
      }
      respond 403
  }
  ```

- **Spring.** Add the exact Preview origin (`https://<deployment>.vercel.app`, no path or port) to `APP_ALLOWED_ORIGINS`; keep `APP_AUTH_COOKIE_SECURE=true`. Each new Preview deployment URL is a new origin unless the owner assigns a stable Preview domain.
- **Relay limits to keep in mind.** The relay waits 55 seconds for the backend (function `maxDuration` 60). AI drafting of more than about 10 questions can exceed this and returns 504 `STAGING_UPSTREAM_TIMEOUT` on Preview only. Request bodies above about 4.5 MB return 413 unless the owner enables `VERCEL_SUPPORT_LARGE_REQUEST_BODY`.
- **Client IP.** The relay drops forwarded headers, so Spring cannot tell Preview users apart. `RateLimits` keys on `getRemoteAddr()`, so all Preview logins share one 5-per-15-minutes budget until a trusted-proxy IP strategy is designed.
- **Acceptance.** After the change: a request to `https://quizhub-api.duckdns.org/api/v1/discover/categories` without the header still returns 403, the Preview catalog loads, and login, reload refresh, logout (then 401 on refresh), guest play, upload, export and live polling work through the Preview.
