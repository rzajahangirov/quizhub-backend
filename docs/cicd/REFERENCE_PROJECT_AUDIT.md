# USIN and QuizHub CI/CD audit

## Scope and evidence

USIN was read at `2328f00867b39d164ce4ca2342065a771fe9907b`. Its existing local edits remained in place. The tracked workflow, Maven and wrapper settings, Dockerfile, Compose, reverse proxy, README, and deployment history were inspected. Reference configuration values and credentials were excluded. Separate provisioning scripts, protected environment settings, notifications, backup/restore automation, and deployment observability were not evidenced by the tracked files examined.

QuizHub started from backend `326ffa4533bf8fa4ebef6cfef4a59bcc91476ade` and frontend `e20bab22547ed0f89550b6d5771312478c11beed`. Both existing push workflows succeeded. References were fetched from their verified GitHub origins and separate CI/CD worktrees were created. The server-side agent reports successful restricted staging. The server commits were unavailable during initial discovery. The later bundle and patch were checksum-verified and integrated with their original IDs. The public staging endpoint was verified to deny direct unauthenticated requests over trusted HTTPS. The deployed SSM interface still requires an owner-approved dry run.

- [Prior backend CI](https://github.com/rzajahangirov/quizhub-backend/actions/runs/49174596852)
- [Prior frontend CI](https://github.com/rzajahangirov/quizhub-frontend/actions/runs/49174603570)

| Area | USIN observed | QuizHub before | Adopt / change for QuizHub |
|---|---|---|---|
| Events and promotion | Push to main always tests, publishes, then deploys. One non-cancelling concurrency group. | PRs and main/develop/feature pushes run verification. | Keep ordinary pushes read-only. Separate guarded release workflow. Serialize deployment by environment and preserve active runs. |
| Java and tests | Temurin 21 with Maven cache. Global Maven builds and tests, then Docker independently packages with tests skipped. Testcontainers dependency exists. | Java 21, Maven Wrapper, GitHub cache, Testcontainers, Google Maven mirror, Docker build. | Keep working wrapper and mirror. Build image from verified Boot JAR and pin runtime base digest. |
| Artifact and registry | GHCR seven-character SHA and mutable latest. Package write at workflow scope. | Docker build only. | Full SHA tag, optional immutable release alias, resolved digest, labels, checksummed archive and release manifest. Package write only in publish job. |
| Static and security checks | No dedicated scanner, test artifact, or coverage threshold was found in workflow. | No dedicated vulnerability or secret scan in prior CI. | Pin actionlint, Trivy and Gitleaks. Upload JUnit, SBOM and scan results. Record baseline before coverage thresholds. |
| Deployment transport | Version-tagged SSH action. Script receives server credentials, syncs repo and rewrites runtime config. Host fingerprint verification was not evident in the workflow. | Local Compose, no repository-side release workflow. | GitHub OIDC → restricted SSM document → server-owned deploy runner. App secrets remain on server. |
| Compose and reverse proxy | Loopback app/DB, app restart, bounded log files, persistent DB/uploads. Nginx body limit, forwarded headers and queryless access logging. | Loopback app, private DB network, persistent DB volume and optional nginx frontend container. | Keep private DB, Caddy managed by server owner, measured memory, runtime volume preservation and scoped recreate. |
| Database and failure | Hibernate schema update in Compose. Generic HTTP health polling after deploy. No explicit migration compatibility, preflight DB backup or rollback found. | Flyway V1–V16, Hibernate validate, readiness includes DB. | Add isolated upgrade tests, preflight backup and schema receipt on server. Restore only as a separate approved incident operation. |
| Availability | Non-cancelling deploy, restart policy and bounded health retries. Old image pruning. No versioned rollback procedure in tracked workflow. | No tracked production rollback. | Keep known-good digests and release history. Use application-only rollback after compatibility review. |
| Auth and environmental split | Main-only deployment, multiple long-lived repository secrets. | V2 feature staging now reported live, owner manages Vercel configuration. | Independent staging and production guards, required environment approvals, per-environment AWS roles, same-origin browser auth. |

### Deliberate trade-offs

- Use USIN's explicit fail-fast validation, serialized deployment, commit association, Compose health and durable data practices. Use the existing QuizHub Maven and auth contracts.
- GHCR publication and SSM invocation are separate jobs. SSH deployment, server-side Git synchronization, rewriting application secrets from CI, Hibernate automatic schema updates, mutable latest and blanket pruning are omitted.
- A pull-based signed manifest could work if OIDC or SSM is unavailable. It adds another trust channel and would duplicate the server agent's SSM design. SSH from public GitHub runners would need a permitted network path and a restricted pinned identity. Current restricted SSH policy is sufficient for operator access.
- Trivy checks OS/JAR packages and produces CycloneDX. Gitleaks checks the current tree and relevant commit ranges. Actionlint checks workflow expressions and permissions structure. npm audit covers frontend dependencies. Dependabot can review Maven, npm, Actions and Docker updates when the owner sets its target branch policy.
- JaCoCo is deferred until representative reporting can set a justified threshold. SpotBugs, Checkstyle and CodeQL require a baseline/remediation and plan review; TypeScript compilation and runtime tests are already enforced. OWASP Dependency-Check would overlap with Trivy and add data feeds. GHCR attestations are deferred pending plan and server verification policy; OCI revision, digest, CI evidence and SBOM already exist in the release contract.
