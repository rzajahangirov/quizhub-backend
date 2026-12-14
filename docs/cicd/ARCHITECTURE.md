# QuizHub delivery architecture

```mermaid
flowchart LR
    A["Feature push or pull request"] --> CI["Backend CI: migrations, tests, build, scan"]
    A --> FE["Frontend CI: npm, types, mock browser"]
    FE --> B["Owner-controlled Vercel Git integration"]
    M["Approved commit / enabled main"] --> R["Release selection"]
    R --> CI
    CI --> G["Protected GHCR publication"]
    G --> P["Staging or production environment approval"]
    P --> O["GitHub OIDC to restricted AWS role"]
    O --> S["SSM fixed deployment document"]
    S --> E["EC2 deploy runner: lock, backup, migrate, verify"]
    E --> H["GitHub HTTPS smoke and release summary"]
    L["Approved rollback digest"] --> P
```

CI runs for PRs and feature, develop and main pushes. It has no package-write or deployment permission. Release control comes from main only after the owner adds and protects the workflow there. Staging uses an exact V2 SHA on the approved branch. Production selects the main tip, requires the V2 floor commit and rechecks its freshness immediately before triggering SSM. The active-environment selector protects staging and the deployment policy refuses the known staging instance for production. Production requires its own provisioned host.

The release runs the Maven Wrapper and fresh plus historical PostgreSQL tests. It packages the verified JAR in an amd64 non-root runtime image. The archive and archive checksum are passed from verification to publication. Publication records an image digest, source, full revision, and OpenAPI SHA-256 with an optional immutable version alias. Manual production promotion uses the successful staging release manifest for the exact current main SHA and skips rebuild and publication. A different merge SHA is verified and published as its own artifact. A release refusal due to identity drift is investigated before promotion.

Protected environments are `release-publication`, `quizhub-staging` and `quizhub-production`. Set required reviewers, disallow self-review where available, restrict them to main, and protect approval and workflow changes. The registry package is expected at `ghcr.io/rzajahangirov/quizhub-backend`; publication permissions require confirmation at first owner-approved run. The server pulls only its digest and has separate read-only registry credentials if private.

Separate repositories use an identical checked-in OpenAPI file, canonicalized to LF. A manual frontend workflow checks exact contract bytes against the chosen backend SHA and tests an isolated API. Release order for additive changes is backend first, then an owner-approved compatible frontend SHA using the existing Vercel Git integration. Keep the last compatible frontend production deployment during staging. For breaking changes maintain both interfaces during transition or plan an approved coordination window and pin both rollback targets. A difference in OpenAPI bytes is a conscious release decision with explicit review.

Single-instance Compose recreation can cause brief downtime. Linux configuration, Caddy, DNS, AWS policies and database operational scripts remain the EC2 agent's responsibility.
