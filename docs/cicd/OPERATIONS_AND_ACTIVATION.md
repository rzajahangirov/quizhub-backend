# Workflow guide, activation and recovery

## Development and release

1. Work on a feature branch. Open a PR against the owner-approved target. Review exact diff including migrations and OpenAPI. Required checks are **Backend CI / Verify backend** and **Frontend CI / Verify frontend** in their respective repos. Keep repository rules for approving workflow changes.
2. Use `./mvnw -B -ntp --settings .github/maven-settings.xml verify`. Use `npm ci && npm test && npm run build` in the frontend. For an exact pairing, pass `--against` to `scripts/ci/check_contract.py` with the backend spec. Use the workflow's test artifacts and annotations to inspect failures.
3. Preserve V1–V16 checksums and add the next migration. Review backup requirements and compatibility of the previous app before an additive schema release. The migration tests start fresh PostgreSQL, upgrade seeded V5 and V13, and validate persisted data and pending migrations.
4. Reconcile the server-side branch and SSM wrapper first. Once the owner reviews and makes the release workflow available on default main, dispatch `Backend Release` from main. For a registry-only rehearsal choose `publish` and a full approved V2 SHA. It cannot invoke SSM. For an approved staging deployment choose `staging`. Choose a version alias only when needed. Review the digest artifact and deployment summary.
   To deploy an already published image to staging, use `target=staging`, `operation=deploy`, the exact approved SHA and the `source_run_id` of its successful publish-only release. Leave `version` and the rollback inputs empty. The workflow verifies the source artifact and registry digest before requesting `quizhub-staging` approval.
5. Production remains disabled by default. Only the owner reassigns the single instance from staging to production after V2 and migration acceptance. The workflow requires V2 commit ancestry. If V2 is integrated by squash, review and deliberately adapt the V2 floor SHA based on migration and contract equivalence before activating. Main verification runs before registry publication or deployment. The published artifact is protected from branch-age regressions by a main-tip check and server generation handling.
6. To promote the exact staged main commit without rebuilding, dispatch with `target=production`, `operation=promote`, the commit and `source_run_id` of its successful staging release. The workflow validates the previously published staging manifest and deploys the same digest with production approval. A different main SHA requires its own build.
7. Verify GitHub result, SSM command ID, server receipt, final image digest, Flyway history, private readiness and public API smoke. Confirm frontend and backend commit pairing. Keep manual browser checks on approved staging with synthetic accounts. Read special cases from the server contract.

## Configuration to be set by the owner

| Scope | Setting | Expected behavior |
|---|---|---|
| Backend repository variables | `QUIZHUB_RELEASE_ENABLED` | Set `true` only when the owner wants release jobs available. Missing means disabled. |
| Backend repository variables | `QUIZHUB_ACTIVE_ENVIRONMENT` | `staging` for the current restricted host. `production` only at the coordinated handoff. |
| Backend repository variables | `STAGING_DEPLOY_ENABLED` | `true` only after staging SSM integration is verified. |
| Backend repository variables | `STAGING_APPROVED_BRANCH` | Defaults to `feature/product-expansion-v2`. Set only to an owner-protected approved source ref. |
| Backend repository variables | `PRODUCTION_DEPLOY_ENABLED` | Missing/false until production is approved. Enables manual production after the active-environment guard. |
| Backend repository variables | `PRODUCTION_AUTO_DEPLOY_ENABLED` | Missing/false until the owner authorizes automatic main releases. |
| Backend environments | `release-publication`, `quizhub-staging`, `quizhub-production` | Protect with reviewers and main-only deployment branches. Avoid duplicate approval groups if protection policy already meets owner requirements. |
| Staging/production environment variables | `AWS_DEPLOY_ROLE_ARN`, `SSM_INSTANCE_ID`, `SSM_DOCUMENT_NAME`, `SSM_DOCUMENT_VERSION`, `API_HTTPS_ORIGIN` | Use document names `QuizHubDeployStaging` and `QuizHubDeployProduction`. Keep `API_HTTPS_ORIGIN` unset for the restricted staging gateway so GitHub uses mandatory host-side smoke without a direct public API request. Production requires its approved public HTTPS origin. |
| GitHub package | `ghcr.io/rzajahangirov/quizhub-backend` | Grant repository GitHub Actions write to publish. Grant EC2 read-only package access if private. Verify visibility and package ownership before first rollout. |
| GitHub Actions secrets | None required for the GitHub-side release flow | Built-in `GITHUB_TOKEN` writes GHCR after approval. AWS uses OIDC. Application credentials stay in server-managed runtime config. |
| Vercel | Production/preview Git refs, HTTPS rewrite, no-store, approved origin, mock false | Review current Git integration before enabling any new release. Existing deployment is active by owner report. |

Configure protected PR checks, approval policy for workflows and deployment branch restrictions in GitHub. Grant only the pinned per-environment SSM permissions in AWS. Rotate a private GHCR pull credential on EC2 using a new read-only credential, verify pull of a known-good digest, then revoke the previous credential. No long-lived AWS keys are used in CI. Change JWT secrets only under an explicit session migration or expiry plan.

## Rollback and investigation

- Use GitHub's build/test scan reports and SSM command ID. Review server history for attempt status, last healthy digest, backup ID and schema state. An edge smoke failure marks the GitHub deployment unsuccessful. Review server readiness and the receipt before deciding to roll back. A timeout in GitHub is not evidence that the server command stopped. Verify the command through SSM and server history before retrying.
- For intended application rollback, select the exact previously verified commit/digest from server history and confirm it can use the current schema. Dispatch `Backend Release` with `operation=rollback`, the previous commit and digest and the current digest as `expected_current_digest`. The server compares the predecessor under lock and rejects stale requests or unknown digests. No rebuild or publish occurs.
- Do not override a failed migration or restore a backup in the app rollback. Recover a backup to a separate database for analysis, obtain owner approval for any restore and document the recovery point. Treat an incompatible rollback target as manual intervention.
- Deployment concurrency does not cancel the running deploy job. GitHub may replace a pending job. The server mutex and recorded generation are authoritative across retries and manual operations. Each new command has bounded execution and a specific receipt. On this single instance a short restart is expected.
- Keep scan tooling and the base image updated through reviewed immutable changes. Trivy blocks critical vulnerabilities with an available fix and reports high/critical findings. Review scan findings on each release. Keep patch decisions and intentionally deferred work in pull requests. The scan feed may surface a new vulnerability on an unchanged source revision.
- External notifications are optional. Inspect GitHub job summaries, environment deployment status, artifacts and SSM state. Integrate an approved notification provider separately only when the owner supplies a destination and retention policy.

See [server contract](SERVER_INTEGRATION_CONTRACT.md), [architecture](ARCHITECTURE.md), and [verification evidence](TEST_EVIDENCE.md).
