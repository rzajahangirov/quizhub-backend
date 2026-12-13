# CI/CD implementation checklist

- [x] Audit reference deployment without modifying USIN.
- [x] Verify QuizHub origins, V2 bases and dirty worktrees.
- [x] Create independent CI/CD worktrees for both repositories.
- [ ] Strengthen backend verification, test migration compatibility and establish scanner baselines.
- [ ] Implement guarded GHCR publication, release identity, SSM deployment and rollback.
- [ ] Verify frontend CI and document its existing Vercel integration.
- [ ] Lint workflows, exercise deployment guards locally and validate available integration checks.
- [ ] Record local and GitHub evidence, document EC2 handoff and push reviewed commits.

## Baselines

| Repository | V2 base | Main observed |
|---|---|---|
| Backend | `326ffa4533bf8fa4ebef6cfef4a59bcc91476ade` | `3e49eba5faa7b6b088904c6081713cfc1dd8658b` |
| Frontend | `e20bab22547ed0f89550b6d5771312478c11beed` | `daaf7aca42b4820156c16a2b459a95335685fc2b` |

The original V2 worktrees contain unrelated local edits. The CI/CD branches use only committed V2 source. The owner controls GitHub/Vercel activation, and the EC2 agent controls server files and deployment.
