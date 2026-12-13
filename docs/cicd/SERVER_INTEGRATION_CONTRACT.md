# EC2 handoff for the server-side Codex agent

**Current status** The owner reports that restricted V2 staging is running. Do not change it merely to adopt this repository contract. Reconcile it with `91d4633aa012f96cbf06420ab1bbbf7569348e16` and `edad0c8d25e67a5a621913e92243c780795c726f` when those commits are provided. The runner below is an interface proposal. Keep the existing server-side implementation when it satisfies the same requirements and adjust the repository boundary to its verified interface.

## Target and ownership

- Owner-provided target is EC2 `my-server`, instance `i-0e730e5906cee732c`, Ubuntu 24.04 on `t3.small`, `eu-central-1a`, security group `sg-0e2fc6de8509c7227`. Confirm account, active environment, EIP, Caddy route and HTTPS hostname with the owner before changing deployment.
- SSH stays owner-IP-only. Caddy exposes 80/443. Spring Boot is loopback-bound or private. PostgreSQL stays on its private Docker network and has no public port. Keep the configured media, DB volumes, app/JWT secrets, backups and unrelated services.
- The server builds no Maven artifact. It pulls `ghcr.io/rzajahangirov/quizhub-backend@sha256:<64 lowercase hex>`. OCI labels must match the source repo and 40-character approved Git revision. Treat optional version tags as display aliases only.

## Command interface to reconcile

Suggested root-owned fixed wrapper with no shell input from GitHub.

```text
/usr/local/sbin/quizhub-deploy --environment staging --operation deploy \
  --image ghcr.io/rzajahangirov/quizhub-backend@sha256:<digest> \
  --commit <40-hex-commit> --generation <20-digit-epoch>-<20-digit-run-id> \
  --expected-current-digest none
```

| SSM document key | Allowed value |
|---|---|
| Environment | Exact `staging` or `production` assigned to the document and role |
| Operation | `deploy` or `rollback` |
| Image | Exact QuizHub GHCR namespace plus immutable lowercase SHA-256 digest |
| Commit | Lowercase hexadecimal 40-character backend revision |
| Generation | Zero-padded creation epoch and GitHub run ID, ordered lexicographically |
| ExpectedCurrentDigest | `none` for deploy. Current running `sha256:…` is mandatory for rollback |

Use a custom Linux SSM **Command** document, schema 2.2, pinned numeric version, and parameter `allowedPattern` values. Use `interpolationType: ENV_VAR` with a supporting agent version. Run one quoted argument vector to the fixed root-owned wrapper. No raw commands, compose paths, backup filenames, AWS credentials, tokens or database arguments come from workflow inputs. Reject missing environment variables before dispatching. Set document execution timeout to 720 seconds. The workflow allows 900 seconds for delivery and observes the invocation for up to approximately 15 minutes once sent.

## AWS access

1. Confirm the EC2 instance is an online managed node in the correct account/region using an EC2 instance role with required SSM managed-node permissions and outbound HTTPS to the SSM service. The EC2 role is separate from the GitHub deployment roles.
2. Keep separate GitHub OIDC roles for `staging` and `production`. In the role trust policy require audience `sts.amazonaws.com` and exact subject `repo:rzajahangirov/quizhub-backend:environment:staging` or `repo:rzajahangirov/quizhub-backend:environment:production`. Branch restrictions are enforced through GitHub environments, because an environment-based OIDC subject names the environment.
3. Scope `ssm:SendCommand` to the exact account-specific custom document ARN and instance ARN in `eu-central-1`. Consider an instance tag and dedicated document per environment. Grant `ssm:GetCommandInvocation` only for reading result status, at the scope AWS supports. Exclude SSM document changes, IAM writes, Session Manager shell access and `AWS-RunShellScript` from the GitHub roles.
4. Use a registry token that can only pull the private GHCR image when required. Store it using a limited registry credential mechanism on EC2 and rotate it separately from AWS OIDC and application secrets. Public package access is an owner decision.
5. Send the repository agent the document name and numeric version, target instance, environment identifier, approved HTTPS API hostname, configurable role ARN, success/error behavior and migration compatibility evidence. Share no secret values.

## Server runner invariants

- Obtain a server lock covering the active instance and database before changing runtime. Hold it through release receipt. Verify configured environment, digest, OCI source/revision, known expected predecessor for rollback, deployment generation and current state before modifying anything.
- Store state and append-only structured history outside the container. A generation at or below the last accepted one is stale, except for an identical completed activation that can return an idempotent success. Recheck under lock. Include UTC timestamp, operation, environment, generation, requested and previous digests, revision, backup ID, Flyway start/end versions and outcome. Log summaries without process environment or private response bodies.
- Before schema change, obtain a verified restorable PostgreSQL logical backup with protected storage and retain the backup ID. Confirm disk capacity and verify backup integrity. Exercise restore into a disposable database. Record backup validation and the previous image reference before starting the replacement.
- Validate migration history. Start only the backend service using the pinned digest, for example a server-managed Compose file using `docker compose ... pull backend` and `docker compose ... up -d --no-deps --no-build backend`. Maintain the existing network, DB/media volumes, and environment. Never run automated Flyway clean, database restore, schema downgrade, image prune disrupting rollback, or compose down with volumes.
- Fail closed if migrations fail, the DB is unavailable, expected schema changes are not completed, or readiness fails. Readiness is `/actuator/health/readiness`, liveness `/actuator/health/liveness`. Check both at the private Spring Boot endpoint with bounded retries. Readiness includes DB. Inspect Flyway history and verify that the running image identity equals the approved digest.
- GitHub separately checks HTTPS `GET /api/v1/discover/categories` and unauthenticated `GET /api/v1/quizzes` returning 401 at the approved origin. Keep this Caddy route accessible from the approved smoke runner or discuss a replacement. Production smoke should not write test data. Use dedicated isolated staging identities for full auth, protected actions and bounded rate-limit verification.
- Recovery may restore the previous application digest only when it can read/write the migrated schema safely. The operator must verify this for the exact digest pair. If unknown or incompatible, record manual intervention and stop. Database rollback is separate and requires owner approval, recovery point and explicit acceptance of data loss. Prefer a forward fix when viable.
- Suggested exit codes are 0 for verified success, 10 invalid input or stale generation, 20 backup/preflight failure, 30 application/migration/readiness failure, and 31 manual intervention required. Return the actual nonzero code via SSM. Reconcile any existing server-specific code mapping.

References [GitHub OIDC on AWS](https://docs.github.com/en/actions/how-tos/secure-your-work/security-harden-deployments/oidc-in-aws), [SSM Run Command IAM](https://docs.aws.amazon.com/systems-manager/latest/userguide/run-command-setting-up.html), [SSM document parameters](https://docs.aws.amazon.com/systems-manager/latest/userguide/documents-syntax-data-elements-parameters.html)
