# QuizHub host deployment assets

Use the [unified server integration contract](../../docs/cicd/SERVER_INTEGRATION_CONTRACT.md). These are repository-side versions for the EC2 agent to review and install. The release workflow is `.github/workflows/backend-release.yml`. The active restricted staging host is managed independently.

- `deploy-image.sh` serializes activation, backup, migration approval, health checks, release history, and rollback.
- `verify-migrations.sh` reads Flyway history in the private database container.
- `smoke-readonly.sh` validates host-side HTTPS and authenticated route enforcement.
- `migration-fingerprint.sh` computes the pinned migration label during CI.
- `ssm-document.yaml` is the fixed command interface for each separately protected environment.
