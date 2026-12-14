# CI/CD implementation checklist

- [x] Audit reference deployment without modifying USIN.
- [x] Verify QuizHub origins, V2 bases and dirty worktrees.
- [x] Create independent CI/CD worktrees for both repositories.
- [x] Strengthen backend verification, test migration compatibility and establish scanner baselines.
- [x] Implement guarded GHCR publication, release identity, SSM deployment and rollback.
- [x] Implement and locally verify the protected Preview relay and its CI. Document its existing Vercel integration and the owner steps.
- [x] Lint workflows and verify deployment safeguards and migrations on GitHub-hosted Linux.
- [x] Verify and incorporate the transferred EC2 commits. Retain one release workflow and document the host contract.
- [x] Push the implementation branches and retain their test run links.
- [x] Diagnose and fix the failing real-browser CI job; merge the product branch into the frontend pipeline branch (frontend CI 49186944192 green).
- [x] Write the owner activation checklist and the server-agent gateway checklist.
- [ ] Confirm a live protected Vercel Preview and the authorized SSM/GHCR release with the owner.

## Baselines

| Repository | V2 base | Main observed |
|---|---|---|
| Backend | `326ffa4533bf8fa4ebef6cfef4a59bcc91476ade` | `3e49eba5faa7b6b088904c6081713cfc1dd8658b` |
| Frontend | `e20bab22547ed0f89550b6d5771312478c11beed` | `daaf7aca42b4820156c16a2b459a95335685fc2b` |

The original V2 worktrees contain unrelated local edits. The CI/CD branches use only committed V2 source. The owner controls GitHub/Vercel activation, and the EC2 agent controls server files and deployment.
