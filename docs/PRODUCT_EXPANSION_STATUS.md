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
| V2-006 | PARTIAL | Owner-scoped bank editing and atomic copy-on-use tested. Bank import pending. |
| V2-007 | DONE | Seven question types, server validation and scoring, backward-compatible guest option payload. |
| V2-008 | DONE | Exact threshold, weighted score and grading isolation verified. |
| V2-009 | PARTIAL | Policy storage, admission, student attempt limits and pool snapshot. Delayed review gate implemented. Boundary tests pending. |
| V2-010 | PARTIAL | Practice mode and account resume. Typed autosave and persisted flags. Immediate practice feedback pending. |
| V2-011 | PARTIAL | Period totals, categories, streak, goals and history. Weighted finalized attempt readings added. |
| V2-012 | PARTIAL | Six global metrics, deterministic SQL sort, consent, period, minimum samples and own rank. Full tie/property matrix pending. |
| V2-013 | DONE | Unique logical quiz credits, concurrent finalization, guest exclusion and moderation filtering. |
| V2-014 | PARTIAL | UTC streak, goal progress and six deduplicated personal awards. Classroom/live awards pending. |
| V2-015 | DONE | Invite rotation, approval, idempotent join, owner/student isolation and historical grades. |
| V2-016 | DONE | Pinned version, recipient snapshot, optional late cutoff and concurrent admission tested. |
| V2-017 | PARTIAL | Manual scoring, revision and reasoned grade history tested. Gradebook, BEST/LATEST, excused and CSV available. Direct notification pending. |
| V2-018 | DONE | Owner lobby, unique PIN, bounded join, roster privacy and credential reconnect. |
| V2-019 | DONE | Round locking, persisted answer, duplicate retry, deadline and reveal gates. |
| V2-020 | PARTIAL | Polling snapshots and persisted deterministic podium tested on PostgreSQL. Browser integration pending. |
| V2-021–027 | NOT_STARTED | Advanced operations, integrity, notifications, AI and moderation. |
| V2-028 | PARTIAL | Baseline Maven, frontend build, unit tests and legacy Chrome. Real v2 integration and migration upgrade pending. |
| V2-029 | PARTIAL | Frontend handoff pushed. Backend feature delivery in progress. |

## B2 typed questions and grading

Migrations V8 and V9 add versioned question content, per-attempt typed answers and flags, weighted scoring, grading history and teacher question banks. Stable option identifiers use a private random namespace per question. Flyway V9 Maven verify passed 38 tests with zero failures, errors or skips. PostgreSQL covers typed bank copy isolation, grading rights, revision conflicts, pending exclusion and regrade.

## B3 ranked credits and personal awards

V10 persists score facts once per learner and logical quiz. Rankings use high-precision PostgreSQL arithmetic, terminal grades, current consent and moderation. Personal badges are reconciled idempotently when the owner opens their achievements. Flyway V10 Maven verify passed 39 tests with zero failures, errors or skips. The concurrent test submits two separate attempts for the same quiz and confirms one credit.

## B4 classrooms and assignments

V11 stores classrooms, enrolment, assignment recipient snapshots and assignment attempts. The recipient and assignment rows are locked during start, with a partial unique index for active attempts. Assignment results are excluded from public quiz standings and catalog activity. Maven verify passed 40 tests with zero failures, errors or skips. The classroom test covers two concurrent starts, final grade persistence after leaving and formula-safe CSV output.

## B5 live sessions

V12 stores live sessions, rounds, participant token hashes and immutable submissions. HTTP polling is the selected realtime transport. Teacher controls use the latest persisted sequence. The backend rejects stale commands, late answers and foreign credentials. Maven verify passed 41 tests with zero failures, errors or skips, including a two-participant PostgreSQL sequence and reconnect test.
