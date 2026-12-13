# Product Expansion v2 delivery status

Backend baseline `3e49eba5faa7b6b088904c6081713cfc1dd8658b` on `origin/main` was clean. Existing Flyway migrations were V1–V5. The baseline Maven verify passed 34 tests. Frontend contract handoff `653fe83` preceded backend implementation. Contract 2.0.0-rc.1 SHA-256 `73D907BB4424412F88B82358F6C45AD87B0E7ED71DC24C102DC0DE1CF80A7051`.

## B1 learner accounts and catalog

Migrations V6 and V7 add student and administrator role values, learner profiles, quiz policy snapshots, catalog moderation marker, bookmarks, ratings, and student attempt ownership. The local verify targeted Flyway V7 and passed 35 tests with zero failures, errors or skips. Existing data remains unlisted by default. Existing guest token play and teacher access are covered by the original tests.

| Acceptance | Status | Evidence or remaining work |
|---|---|---|
| V2-001 | DONE | Baselines, clean worktrees and contract recorded. |
| V2-002 | DONE | Student role and teacher API isolation tested. |
| V2-003 | DONE | Registration, ownership, login and token rotation tested. |
| V2-004 | PARTIAL | Current public publication and archive isolation tested. More filter and page edge cases pending. |
| V2-005 | DONE | Bookmarks and ratings tested with ownership and completion requirements. |
| V2-006–008 | NOT_STARTED | Bank, types and scoring. |
| V2-009 | PARTIAL | Policy storage, admission, student attempt limits and pool snapshot. Delayed review pending. |
| V2-010 | PARTIAL | Practice mode and account resume. Typed player extensions pending. |
| V2-011 | PARTIAL | Period totals, categories, streak, goals and history. Weighted readings pending. |
| V2-012–013 | NOT_STARTED | Global ranking and credits. |
| V2-014 | PARTIAL | UTC streak and goal progress. Awards pending. |
| V2-015–027 | NOT_STARTED | Classroom, live, operations, integrity, notifications, AI and moderation. |
| V2-028 | PARTIAL | Baseline Maven, frontend build, unit tests and legacy Chrome. Real v2 integration and migration upgrade pending. |
| V2-029 | PARTIAL | Frontend handoff pushed. Backend feature delivery in progress. |
