# QuizHub — Product Expansion Specification v2.0

**Məhsul:** QuizHub · Online Assessment, Learning & Live Quiz Platform  
**Tarix:** 13 dekabr 2026 · **Status:** development üçün təklif olunan vahid genişləndirmə planı  
**İcra:** Frontend first → Backend → End-to-end integration → Review  
**Repository-lər:** `rzajahangirov/quizhub-frontend`, `rzajahangirov/quizhub-backend`  
**Release branch (hər repo):** `feature/product-expansion-v2`  
**Əsas prinsip:** Mövcud işlək məhsulu qorumaq; yeni funksiyalar additive şəkildə əlavə olunur; `main` dəyişdirilmir.

---

## 0. Sənədin istifadəsi, mənbələr və sərhədlər

Bu sənəd yeni release üçün məhsul tələblərinin əsas mənbəyidir. Əvvəlki `QuizHub_Product_Technical_Specification_v1.0.md` sənədinin qüvvədə qalan tələblərini əvəz etmir: burada açıq dəyişdirilən hissələr istisna olmaqla həmin baseline, repository-də mövcud işlək davranış, Flyway migration-ları və API müqaviləsi qorunur. Yeni funksiyalar v2 genişləndirməsidir; hazır implementasiya kimi təqdim edilmir.

Mənbələr:
- Onlayn Viktorina Tətbiqi — BRD və Layihə Planı: quiz yaratmaq, cavablandırmaq, nəticələr və best/average; sadə PIN/SQLite yanaşması.
- Online Quiz App: müəllim hesabı, guest code join, draft/publish, sual izahı, timer, shuffle, CSV, QR, analytics, AI bonusu.
- QuizHub Product & Technical Specification v1.0: Java/Spring Boot, PostgreSQL, React/TS, immutable published versions, server-side scoring, autosave, 8 əsas cədvəl, `/api/v1`, guest attempt token, archive.
- Əvvəlki GitHub baxışında README, seçilmiş source və commit hesabatlarında Java 21, Flyway, JWT/refresh, rate limits, quiz lifecycle, attempts, analytics, CSV/QR, Docker/CI və testlər görünürdü. Bu, bütün source-un təkrar auditi və ya cari branch-in tam yoxlanması deyil. Codex icradan əvvəl real kodu, branch-ləri, migration-ları və contract-ı oxumalıdır.
- İstifadəçinin yeni istəyi: məhsulu genişləndirmək, scoreboard/global sıralama, daha çox statistika, əvvəl frontend sonra backend, ayrıca branch, mərhələli commit/push, merge yalnız sahibin review-sundan sonra.

Yeni dizayn qərarları (məsələn ranked eligibility, optional student account, points, live protocol, manual grading) bu sənədin təklifidir; əvvəlki sənədlərdə hazır şəkildə təsdiqlənmiş tələb deyil. Codex mövcud kodla ziddiyyətləri `docs/PRODUCT_EXPANSION_DECISIONS.md` faylında qeydə alır; səssizcə baseline funksiyasını dəyişmir. Major scope dəyişiklikləri, destructive migration və production əməliyyatı edilmir.

### 0.1 Bu release-ə daxildir

- Product navigation və dashboard-lar; teacher, student və guest təcrübəsi.
- Optional student account, profil, public discovery, practice və fərdi progress.
- Quiz management, question bank, tags/categories, templates/duplicate, schedule, access modes, media, müxtəlif sual tipləri, weighted scoring, manual grading, review policies.
- Quiz, classroom, live və global leaderboards; şəxsi scoreboard, badges, streaks və learning goals.
- Classrooms, membership, assignments, gradebook və nəticə hesabatları.
- Live Quiz (Kahoot tipli), lobby, host control, round state, realtime updates və reconnect.
- Anti-cheating müşahidə hadisələri (yalnız məhsul telemetriyası, cəza yox).
- In-app notifications, super admin üçün minimal product operations, AI-assisted authoring və document import; CSV/Excel/PDF export.
- Product correctness, integration tests və mövcud CI-nin qorunması.

### 0.2 Növbəti release-ə saxlanılır (bu dəfə implementasiya olunmur)

Redis integration, distributed rate limiting/Bucket4j, OTP/email verification, forgot/reset password, email delivery/outbox, change-email verification, OAuth, TOTP/2FA, passkeys, advanced session management, login history/security audit sistemi, centralized monitoring, new infra/CD, security scanning stack, RabbitMQ/Kafka/Kubernetes, billing/subscription, təşkilat/tenant SaaS. Production deployment, real email/AI credential provisioning və cloud resursu yaratmaq ayrıca review tələb edir.

Bu ertələmə mövcud authorization, token, ownership, rate limits, server-side validation, privacy, XSS/CSV injection müdafiəsi və transaction invariants-ı söndürmək demək deyil. Yeni endpoint-lərdə mövcud qoruma standartları tətbiq edilir. Yeni modullar üçün lazım olan minimum role checks, access policy, input validation, media/document limitləri, idempotency və data isolation bu release-in correctness hissəsidir; ümumi security redesign deyil.

### 0.3 Prioritetlər və release tərifi

| ID | Mərhələ | Nəticə |
|---|---|---|
| P0 | Foundation | Contract, navigation, optional learner identity, backwards compatibility |
| P1 | Authoring | Question bank, discovery, types, settings, practice |
| P2 | Learning & rankings | My learning, scoreboard, global ranks, gamification, analytics |
| P3 | Classrooms | Membership, assignment, gradebook, manual grading, reporting |
| P4 | Live | Lobby, rounds, host controls, reconnect, live results |
| P5 | Product operations | Notifications, integrity signals, admin, AI/import, media |
| P6 | Integration | Real API, migrations, unit/integration/E2E, documentation, review |

Hamısı hədəf scope-dur. P0–P3 core release üçün daha vacibdir. P4–P5-in credential tələb etməyən hissələri də hazırlanır; external provider yoxdursa feature `NOT_CONFIGURED` vəziyyətini düzgün göstərir. Test olunmayan və ya yarımçıq feature tamamlanmış kimi qeyd edilmir. Mərhələlər arasında bloklanmayan işlər davam edir; vaxt və icra mühiti imkan verdiyi qədər bütün scope bitirilir. Release status-u hər iki repo üzrə ayrıca qeyd edilir.

---

## 1. Product vision və istifadəçi rolları

QuizHub sadə testdən öyrənmə, qiymətləndirmə və yarış platformasına çevrilir. Müəllim fərdi test, sinif tapşırığı, açıq practice quiz və canlı yarış təşkil edə bilir. Tələbə hesabsız sürətli join edə və ya hesabla davamlı öyrənmə profilini saxlaya bilir. Platformanın public hissəsi yalnız açıq dərc olunmuş quiz-ləri və razılıq verilmiş leaderboard məlumatını göstərir.

| Rol / identity | İmkanlar | Məhdudiyyət |
|---|---|---|
| Anonymous visitor | Home, public discover, quiz code, public global scoreboard | Private quizzes, personal data, authoring yoxdur |
| Guest participant | Code/link/QR, attempt token ilə play/resume/result, opt-in quiz-local leaderboard | Global verified/account-linked rank, classroom gradebook və permanent profile yoxdur |
| STUDENT | Mövcud auth pattern ilə könüllü hesab, own attempts, practice, classroom join, assignment, personal scoreboard, opt-in global ranking | Müəllim/admin əməliyyatları yoxdur |
| TEACHER | Mövcud müəllim hesabı; own quizzes/banks, class/assignments, live host, analytics, gradebook | Digər müəllimin private resurslarını görə bilməz |
| SUPER_ADMIN | Minimal platform moderation və product aggregate statistics | Public signup-dan admin rolu verilmir; credentials/answer tokens export edilmir |

Yeni role `STUDENT` optional-dır. Mövcud teacher registration default olaraq TEACHER qalır; student signup ayrıca explicit route və ya allowlisted role seçimi ilə, mövcud login/refresh flow-u təkrar istifadə edir. Mövcud `users.role` single-role model qorunursa bir email bir account/role; multi-role və role escalation ayrıca scope deyil. Admin yalnız local controlled bootstrap/seed və ya sahibin təsdiqlədiyi manual proses; default password, hardcoded admin yoxdur. Bu release email verification gətirmədiyi üçün student account `email verified` kimi təqdim edilmir. Global rank `account-linked`, şəxsiyyəti təsdiqlənmiş imtahan nəticəsi deyil.

Guest flow heç vaxt account registration ilə məcbur əvəz edilmir. Ad və IP eyni şəxsin identifikatoru deyil. Mövcud guest tarixçəsi avtomatik account-a claim edilmir. Account session ilə yeni attempt server tərəfindən learner id-yə bağlanır. Guest attempt token və teacher access token ayrı məqsədlərini qoruyur.

---

## 2. UI/UX, navigation və ümumi frontend standartları

Mövcud komponentlər, React/TS/Vite stack, theme, API envelope, routing və auth mexanizmi qorunur. Lazım olduqda mövcud dependency-lərə uyğun chart, drag/drop və query caching vasitəsi seçilir; bütün UI-ni yenidən yazmaq olmaz. Responsive, 360px mobil, desktop, tablet; keyboard/focus, contrast, aria labels; loading/empty/error/disabled states; 404/403 və stale revision 409 recovery.

| Route (təklif; mövcud route-ları saxla) | Təyinat | Access |
|---|---|---|
| `/` | Landing, quick code join, featured public quiz, stats | Public |
| `/discover` | Search, filters, categories, tags, difficulty, sort | Public |
| `/leaderboard` | Global scoreboard, period/metric selectors, ranking | Public (opt-in rows only) |
| `/login`, `/register`, `/student/register` | Mövcud teacher auth + optional student entry | Public |
| `/play/:code`, mövcud player/result routes | Guest və signed-in play; status, progress | Public preview / protected attempt |
| `/student` | Learner dashboard: continue, goals, recent results | STUDENT |
| `/student/history` | Own results, filters, review availability | STUDENT |
| `/student/progress`, `/student/achievements` | Personal statistics, streaks, badges | STUDENT |
| `/student/classrooms`, `/student/classrooms/:id` | Group membership, assignments | STUDENT |
| `/student/settings` | Display alias, ranking consent, public profile preference | STUDENT |
| `/teacher` | Dashboard KPI, own quiz list, shortcuts | TEACHER |
| `/teacher/quizzes/:id` | Existing editor + tabs: content/settings/preview/publish | Owner |
| `/teacher/question-bank`, `/teacher/question-bank/:id` | Banks, search, bulk select, add/copy | Owner |
| `/teacher/quizzes/:id/results` | Version analytics + attempts, review/export | Owner |
| `/teacher/classrooms`, `/teacher/classrooms/:id` | Roster, assignments, gradebook | Owner |
| `/teacher/assignments/:id` | Assignment results, grading queue | Owner |
| `/teacher/grading` | Manual grading queue, filter, rubric | Owner |
| `/teacher/live` | Create/recent live sessions | TEACHER |
| `/teacher/live/:id` | Host lobby / control / summary | Host |
| `/live/:pin` | Participant join, lobby, live player, results | Public entry / participant |
| `/notifications` | In-app notification center | Account |
| `/admin` | Aggregate dashboard, users/quizzes moderation | SUPER_ADMIN |

Route path-ları mövcud frontend routing ilə uzlaşdırılır; legacy routes redirect/alias və deep links işləməyə davam etməlidir. Landing page-də public statistika yalnız açıq aggregate-lərdən gəlir; real user counts yoxdursa placeholder rəqəm göstərilmir. Data yoxdursa boş state. Demo fixture-ları açıq işarələnmiş və yalnız mock mode-da mövcud olmalıdır.

### 2.1 Frontend first — müqavilə və mock

- Read-only baseline audit əvvəlcə hər iki repository-də edilir, amma ilk kod dəyişikliyi frontend-dədir.
- Yeni contract `docs/api/product-expansion-v2.openapi.yaml` + `docs/PRODUCT_EXPANSION_DECISIONS.md` (hər iki repoda eyni versiya) şəklində hazırlanır. Mövcud `/api/v1` response envelope, pagination, error codes və auth transport faktiki source-dan götürülür. Bu sənədin endpoint-ləri təklif olunan yeni səthdir; Codex contract-da real naming-i sabitləşdirir və fərqi qeyd edir.
- TypeScript DTO, API adapter, test fixture və mock handler-lər (`MSW` və ya mövcud test stack) frontend-də contract əsasında hazırlanır. UI business rules backend authority-ni əvəz etmir; mock yalnız development/test.
- Mock mode açıq env/command ilə aktivləşir; production default real API; API fail olduqda səssiz mock fallback yoxdur. Real API smoke test mock disabled halda işləməlidir.
- Yeni route-lar real auth, feature availability, 401/403/404/409/422/429/503, empty/loading/retry, permission checks UI-də nəzərə alınmaqla implementasiya edilir.
- Front mərhələsi bitəndə `npm ci` / mövcud test, typecheck/lint (script varsa), build, mock E2E; commit + push. Sonra backend həmin contract-ı implementasiya edir. Sonda minimal real integration fixes hər iki repo üzrə ayrı commit.

---

## 3. Quiz discovery, practice və authoring

### 3.1 Visibility və discover

Quiz access ilə discoverability ayrı anlayışdır. `visibility`: `UNLISTED` (mövcud default: code/link/QR), `PUBLIC` (opt-in discover), `CLASSROOM` (authorized membership/assignment). Existing quizzes default UNLISTED; migration onları public etmir. Published/active olmayan quiz discover-də görünmür. Public catalog yalnız title, category, description, author public alias (razılıqla), difficulty, question count, estimated duration, aggregate ratings/counts və tags göstərir; correct answers və private teacher metadata yoxdur.

- Search: title, description, tag; case-insensitive, pageable. Filters: category, difficulty, language, duration, question type, practice/ranked, newest/popular. Sort: newest, completed attempt count (public eligible only), rating (minimum nümunə), title. Stable tie-break id. Default page size 20, max 100.
- Public quiz detail: summary, settings, availability, author alias, start/practice, bookmark; direct code join remains.
- Teacher discover opt-in; report inappropriate public content (student account), moderation hides public listing and blocks new public play; existing attempt history remains accessible according to policy.
- Student bookmarks/favorites; remove, filter, recent. Public ratings 1–5, one rating per account/quiz after completed attempt, edit permitted; no fabricated reviews. Rating is optional; text comments not in scope.
- Categories: owner-created labels or platform defaults; preserve legacy category string in API for old clients; don't merge unrelated teacher data. Tags: normalized unique per owner/platform namespace; max 10 per quiz, 2–30 chars. Category/tag links are snapshot-aware when relevant to old results.

### 3.2 Quiz editor and settings

Teacher editor: metadata; question list with type, points, difficulty; drag/drop reorder + keyboard alternative; duplicate question, bulk delete, import, add from bank, preview, version history. Preserve revision-based optimistic lock, published immutable snapshot, draft→publish validation, archive and copy semantics. Preview creates no real attempt. Copy has new UUIDs, no code/attempts/memberships. Quiz code stays per existing model.

| Setting | Rule/default |
|---|---|
| Access | UNLISTED default; PUBLIC/CLASSROOM opt-in |
| Play mode | ASSESSMENT default; PRACTICE can retry/instant feedback; ranked eligibility separate |
| Availability | optional `availableFrom`, `availableUntil`; UTC, start < end; null unbounded; server enforces at join |
| Close policy | default new starts blocked after end, existing attempts finish within own deadline; optional hard cutoff uses min(start + duration, closing) |
| Timer | legacy rule, null unlimited; per quiz; live round separate |
| Shuffle | separate question/option toggles; persisted order per attempt; matching ordering supported |
| Result review | IMMEDIATE / AFTER_CLOSE / NEVER; existing showAnswerReview mapping true→IMMEDIATE false→NEVER; AFTER_CLOSE requires end/release event |
| Result visibility | Score visible after finalized by default; manual grading shows pending not fabricated percent |
| Passing score | optional 0–100%; computed from weighted earned/max points, exact ratio for pass threshold |
| Attempt limit | null unlimited; positive integer applies only to authenticated student/assignment membership; guest name/IP not identity |
| Access password | optional secondary join password, hash using existing password encoder; never expose hash, exclude from public catalog rank unless open; no replacement for ownership/auth |
| Question pool | optional N of eligible questions, N ≤ pool size, selection stored once, all questions valid before publish |
| Ranked eligible | default false; only eligible public auto-graded assessments with no immediate answers before completion and no manual grading/pool mismatch; see §6 |
| Quiz-local leaderboard | existing opt-in, notice on guest join; student alias for linked attempts if applicable |
| Integrity signals | default off; consent/notice; advisory only |
| Allow feedback/rating | teacher-configured, account-only rating after finalized attempt |

Availability, review, passing threshold, scoring, shuffle, pool and eligibility are part of published snapshot. Existing active attempts pin version plus assignment/live policy. Admin suppression is separate mutable access policy (do not rewrite historical snapshot). Date/time displayed local, stored UTC. Normal submit legacy all answered rule retained; timeout blank scoring. Optional skip answers setting if introduced explicit default false and contract/test; practice can skip separately.

### 3.3 Question bank

Teacher-owned banks (name, description), questions with text, explanation, type, difficulty `EASY/MEDIUM/HARD`, points, tags, optional media. Search by text/type/tag/difficulty; filters; pagination; bulk select; duplicate/move; import CSV; create quiz from selected questions; add to draft. Copy-on-use: bank content copied into draft with new IDs/options; later bank edits do not modify draft snapshot or published quiz. Optional source bank question ID for provenance, deletion does not invalidate published content. Revision checking on bank edits to avoid lost update. No cross-owner access. Bank can be archived; hard delete only unused drafts as appropriate.

### 3.4 Media / attachments

Image attachments for question prompt or options; initial formats PNG/JPEG/WebP, size max 5 MB; enforce actual type/signature and dimensions, no SVG/script/executable, no arbitrary HTML. Backend uses storage abstraction; local dev controlled directory/volume outside source and public static root, opaque file IDs; optional existing object-store adapter if configured. Ownership/attempt authorization for reads; do not expose unrelated private images via raw ID. Published references are immutable; deletion blocked while referenced or scheduled cleanup only for unreferenced files. Render alt text and image load fallback. No new cloud storage account/provisioning; if unsupported provider absent, local adapter still works. Document uploads for AI/import separate §10, do not make them public.

---

## 4. Question types, player, scoring və manual grading

### 4.1 Types and validation

| Type | Teacher input | Student answer | Scoring |
|---|---|---|---|
| SINGLE_CHOICE | 4 nonempty distinct options, exactly 1 correct (legacy rule) | one option ID | exact match |
| MULTIPLE_CHOICE | 2–8 options, at least 1 correct and 1 incorrect | unique set of option IDs | all-or-nothing exact set; no partial credit in v2 |
| TRUE_FALSE | fixed true/false options, exactly 1 correct | one option ID | exact match |
| SHORT_ANSWER | 1–10 accepted strings, case sensitivity setting | text <=500 chars | trim + NFC Unicode normalization + optional case-insensitive comparison; exact accepted value |
| NUMERIC | decimal target, tolerance >=0, optional unit label | decimal value | abs(answer-target) <= tolerance; decimal arithmetic |
| MATCHING | 2–8 pairs, distinct stable pair/right IDs | mapping left ID→right ID | exact complete mapping; no partial credit in v2 |
| ESSAY | prompt, rubric, max points, optional exemplar | text <=10000 chars | manual score, no AI auto-finalization |

Default points 1; range 1–100 integer maximum points per question. No negative marking this release. SINGLE_CHOICE default and existing old data maps to it. New types require typed DTO and server validation; answer payload must match type, IDs from same question/version, no duplicates, no unknown keys accepted for grading. Plain text only unless existing safely sanitized rendering; escape author and student content. Correct option, accepted strings, target/tolerance, pair mapping, rubric exemplar and explanation are teacher-only before review.

### 4.2 Scoring model

- `totalQuestions` and legacy single choice `score` continue existing semantics for legacy quizzes; keep old contract compatible. For v2 use explicit `earnedPoints`, `maxPoints`, `correctCount`, `incorrectCount`, `unansweredCount`, `partialCount`, `pendingManualCount`, `percent`, `passed`. Do not overload count with weighted points. Legacy score is count of fully correct answers; v2 UI uses points fields.
- Auto-graded correct = points, incorrect/blank = 0. Manual grader enters decimal score 0..max points; partial count when strictly between 0 and max. Unanswered essay auto zero (no grade queue). Pending grading never treated as zero/final result. Formula percent = 100 × sum(earned)/sum(max); display rounding 2 decimals, threshold/rank compare exact ratio or documented high precision; average over finalized attempts. All questions counted once. Pool selection snapshot sets total/max at start.
- Attempt terminal lifecycle remains `IN_PROGRESS`, `SUBMITTED`, `TIMED_OUT`, `ABANDONED`; separate `gradingStatus` = `PENDING`/`FINALIZED` for terminal scored attempts (null before terminal, abandoned). Store auto results/earned values; final score only when all manual scores available. No leaderboard/official stats pending or abandoned. Teacher grade edits allowed until grade finalized; subsequent correction explicit regrade with revision and note, preserve grade history and recompute affected stats. Essay quizzes not eligible for global ranked mode (initial version), classroom grades may be corrected.
- Finalization locks attempt row/uses existing concurrency pattern; all writes atomic. Submit idempotency, deadline expiry, autosave and manual grade races tested. A finished attempt can't be edited by student. Recompute aggregate from source, no duplicate reward or notification on retry. No score trusts client.
- Practice: immediate feedback only after answer lock or after practice submission per published setting; if per-question feedback enabled, cannot change that answer after reveal. Unlimited replay, no ranked credit, separate personal practice statistics; teacher assessment statistics label practice separately. Practice cannot be silently switched to ranked on client.

### 4.3 Player experience

Typed components for each question, stable randomization, question grid/navigation (answered/unanswered/flagged), flag for review persisted per attempt where feasible, progress, timer based on server time, autosave saving/saved/error/retry, leave confirmation, keyboard/mobile, reconnect. Resume returns typed saved answers and order, not correctness. Clear validation and draft answer handling; debounce text save, serialize per question; no late saves after expiry. Review page shows points, correct/incorrect/partial/blank, teacher feedback if authorized, explanation and answer key only per release policy. Pending state explicitly shows grading outstanding; result notifications after release. For older clients/legacy questions existing payload `optionId` remains supported; new payload discriminated by type.

---

## 5. Student learning dashboard, scoreboard və gamification

Personal dashboard for account-linked student; anonymous still sees only current attempt via token. Personal learning statistics can include private/classroom attempts but never publicly disclose them. Filter by period (7/30/90 days/all time), category, mode, status, assignment/classroom. Default last 30 days. Display selected range and timezone; UTC boundaries for stored data and global ranks.

| Metric | Definition |
|---|---|
| Completed quizzes | finalized completed attempts; unique logical quizzes separately |
| Questions answered | nonblank submitted answers in finalized attempts; correct/partial/wrong distinct |
| Correct answers | full-credit answers; partial reported separately |
| Accuracy | fully correct / answered ×100; blank excluded; overall score percent separate |
| Average score | mean of finalized attempt percentages (not sum of raw points across unequal quizzes) |
| Practice vs assessment | separately labeled counters and trends |
| Time spent | sum of server-calculated durations of eligible completed attempts; not assumed active study time |
| Pass rate | passed / finalized attempts that actually have a passing threshold |
| Strong/weak categories | weighted by defined denominator; show sample count; no label based on <3 completed attempts |
| Streak | consecutive UTC days with >=1 completed account-linked attempt; today/yesterday rules, no false break from timezone |
| Personal best | highest percentage per logical quiz, version and date displayed |

Dashboard: greeting, quick resume (valid active attempt only), daily goal progress, recent quizzes, recommended public quizzes, weekly activity chart, category performance, completion calendar, badges, rank card and class assignments. Recommendations initially deterministic category affinity and unseen public quiz; no AI dependency. Empty states guide to discover/code join. No fabricated analytics.

Achievements (suggested initial deterministic badges): FIRST_QUIZ, TEN_QUIZZES, HUNDRED_CORRECT, PERFECT_SCORE, THREE_DAY_STREAK, SEVEN_DAY_STREAK, CLASSROOM_COMPLETION, LIVE_PARTICIPATION. Award once per account/code, unique constraint; derive from finalized eligible personal metrics with defined thresholds, no reward on abandoned/pending, practice completion allowed for personal badges; duplicate submit never awards twice. Badges do not affect global rank. Daily goals configurable 1–20 quizzes or 5–100 answered questions, local UTC-day progress; no punitive nudging. Badge history retained; no redeemable currency. Notifications on achievement optional and deduplicated. Public display only opt-in fields.

---

## 6. Scoreboards və ranking rules (əsas yeni funksiya)

### 6.1 Four leaderboard scopes

| Scope | Who/what | Default |
|---|---|---|
| Quiz leaderboard | finalized attempts for selected published version; guest display names only if quiz opt-in and join notice, student alias; legacy behavior | Top 10, teacher toggle |
| Classroom / assignment | enrolled students, teacher full authorized roster; student view optional class aliases/own rank, default private | Assignment-specific best eligible grade; no public exposure |
| Live session | authorized participants of one session; host controls reveal; points from rounds | Current round / overall, final podium |
| Global scoreboard | explicitly opt-in account-linked students with eligible public ranked quiz completions | All-time and period filters, pageable |

For quiz-local legacy unweighted same-version ranking keep score DESC, finish time ASC, id ASC; weighted/pool versions sort by normalized percent, then earlier finished_at and stable attempt ID. Scope shown in UI; no hidden mixing across versions. No private data in public lists.

### 6.2 Global ranking eligibility, anti-farming and consent

Global statistics must be mathematically meaningful across quizzes of different lengths. It is a learning leaderboard, not a certified national exam rank. Email verification and stronger identity assurance are later releases; multiple fake accounts/colluding authors cannot be completely prevented with current scope. Show concise explanation in UI.

Eligibility is evaluated server-side at start against published snapshot: STUDENT account, opt-in global participation, PUBLIC quiz, explicit `rankedEnabled`, assessment mode, no manual grading, no access password/class-only restriction, no instant answer reveal, minimum 5 valid questions, no variable-difficulty pool in ranked v2. To reduce farming, one ranked credit per `(student_id, logical_quiz_id)` across all versions for all time, based on first finalized eligible attempt; retries remain in personal history but never add ranked credit or replace it. A timed-out completed eligible attempt counts (including blanks), abandoned does not. Concurrent completions use transaction and unique constraint; first successfully persisted ranked credit wins, use finished_at for chronological display. A teacher's own quiz author account cannot earn ranked credit; ordinary teacher accounts cannot use student ranked route. No retroactive promotion of old/guest attempts. Moderation can exclude a quiz from global calculation without changing grade history. Rank eligibility snapshot persisted; no retroactive credit from later opt-in. If student opts out, public row disappears immediately and future starts are unranked; previous credits can be retained private and only reappear on explicit re-opt-in, unless deleted under retention policy. Private classroom activity never contributes to global.

### 6.3 Metrics and exact sort rules

Period = ALL_TIME, LAST_7_DAYS, LAST_30_DAYS (rolling UTC window based on server time and `finished_at`), THIS_MONTH (UTC calendar month). Consistent `asOf` and `periodStart` response. Only eligible credited attempts in period and public-consented currently active accounts, not moderation-excluded quizzes.

| Metric (API key) | Primary | Tie-break |
|---|---|---|
| `RANK_POINTS` | sum of normalized quiz points (0–100 per credited quiz), descending | correct answers DESC, credited quizzes DESC, last credit ASC, user UUID ASC |
| `MOST_QUIZZES` | number of distinct credited logical quizzes DESC | rank points DESC, last credit ASC, user UUID ASC |
| `MOST_ANSWERED` | count of nonblank answers in credited attempts DESC | correct count DESC, rank points DESC, user UUID ASC |
| `MOST_CORRECT` | fully correct question count DESC | accuracy DESC, rank points DESC, user UUID ASC |
| `BEST_ACCURACY` | fully correct / nonblank ×100 DESC, min 3 credited quizzes and 20 answered questions | answered DESC, rank points DESC, user UUID ASC |
| `BEST_AVERAGE` | mean exact quiz score percent DESC, min 3 credited quizzes | credited quizzes DESC, rank points DESC, user UUID ASC |

`normalizedQuizPoints = 100 * earnedPoints / maxPoints`; persist earned/max and counts as factual snapshots; compute precise decimal (e.g. NUMERIC division with sufficiently high precision) and round only UI. `RANK_POINTS` is NOT raw point sum. `MOST_ANSWERED` counts wrong as well as correct; `MOST_CORRECT` counts full credit only. Blank never counted answered. Display min sample restrictions. Rank position `ROW_NUMBER` with full deterministic ordering (no shared rank; document tie policy). Default top 20, page sizes max 100; separate `myRank` endpoint/field with own current position or reason (opt-out, no credit, min sample not met). No score-based personal identifiable info outside alias/avatar preference.

### 6.4 Global UI and data lifecycle

Global page: podium top 3, metric tabs, period dropdown, ranking table (position, public alias, rank points, completed quizzes, answered/correct, accuracy), own highlighted row and explanation, loading/empty states. Public alias default non-identifying generated alias, user may set 2–30 char moderated display name; never email/full legal name automatically. No leaderboard of global all private attempts. Support pagination and mobile horizontal layout without overflow. Server returns position, metrics, sample size, period, asOf, rows and total; no raw attempt IDs or email. Backend derives from `ranked_credits` plus current consent/quiz moderation. Index period/student/quiz; SQL aggregate/window queries, no client-computed rank. Start with PostgreSQL; no Redis requirement. Optional materialization only after measurement, not mandatory. Result metrics endpoint uses same calculations. Add tests for cross-version repeated attempts, concurrent finalization, opt-out, guest exclusion, equal normalized scores, period boundaries, privacy, ties and min-sample.

---

## 7. Classrooms, assignments və gradebook

### 7.1 Classroom

Teacher creates group with name, description, unique invite code, status ACTIVE/ARCHIVED. Owner-only CRUD; regenerate invite code invalidates previous code, archive blocks joins/new assignments. Student account joins by code; optional teacher approval mode (default auto join); duplicate membership returns existing row. Membership statuses `PENDING`, `ACTIVE`, `REMOVED`, `LEFT`; one row per classroom/student, teacher approve/remove, student leave; assignment historical grades preserved even after membership changes. No guest in official gradebook. Classroom list: own classes, active members, assignments, completion, teacher/student dashboard. Join does not grant owner privileges. Classroom code distinct namespace from quiz code/live PIN.

### 7.2 Assignment lifecycle

Teacher selects owned published quiz version explicitly (immutable), classroom, title/instructions, openAt, dueAt, late policy, attempts allowed (default 1), grade policy `BEST` or `LATEST`, review policy override if stricter than quiz. Assignment state `DRAFT`, `PUBLISHED`, `CLOSED`, `ARCHIVED`. Publishing snapshots version/settings, student active membership required. Roster snapshot at publish or explicit added-later membership assignment inclusion; define `assignment_recipients` so denominator stable. Teacher may add current active members before close; remove recipients only if no started/submitted attempts, otherwise keep historical record with excused flag. Students can view only assigned recipient rows. Assignment start locks recipient row and counts allocated attempts, preventing concurrency bypass; counts started attempts including abandoned unless teacher grants explicit retry; one active per student/assignment. Late behavior: default blocked after due, optional accept late until explicit late cutoff; flag late based on submission time. No hidden auto-penalties. Existing active attempt may finish according to assignment hard cutoff defined at publish. `CLOSED` blocks new starts, pending grading allowed. Assignment practice/rank separate; global rank excluded.

### 7.3 Gradebook and manual grading

Teacher table rows students, columns assignments; cell no attempt/in progress/pending/final/excused/late; score percent, earned/max, attempts, selected BEST/LATEST and drill-down. Completion rate denominator = non-excused recipients, numerator finalized/submitted per metric clearly labeled; no missing submission as zero unless explicitly exported separate grade policy; UI shows missing. Filter status, sort, page, export CSV/XLSX/PDF. Student sees only own grades; classroom leaderboard default off and alias-only opt-in per assignment; no public grade exposure. Teacher manual grading queue: view answer + rubric, set points and feedback with revision, finalize when all pending graded; regrade requires reason, history preserved. Notification after graded. No teacher grades another teacher's work.

---

## 8. Live Quiz — realtime mode

Live session is separate from asynchronous player. Initial live v2 supports SINGLE_CHOICE, MULTIPLE_CHOICE, TRUE_FALSE, SHORT_ANSWER, NUMERIC (auto-grade), no ESSAY/MATCHING or variable pool unless all participant order and scoring correctness supported and tested. Host chooses eligible published version; quiz version stays pinned. New session creates unique PIN (6–8 digits, collision retry, active uniqueness, expiry), optional max participants default 100 (configurable bounded), round time default 30 seconds (5–120), review policy, score mode `ACCURACY` default. No speed bonus initially (network fairness); optional future mode not required. Sessions do not affect global ranking; account-linked final results can appear personal learning under LIVE scope, separate from ordinary assessment analytics.

### 8.1 State machine

```
LOBBY → QUESTION_OPEN → QUESTION_CLOSED → ROUND_REVEALED
                         ↑                     |
                         └── next round ───────┘
ROUND_REVEALED (last) → FINISHED
LOBBY/active → CANCELLED (host, no official completed score)
```

Host creates session, displays PIN/QR, participant joins by name or account. Join in LOBBY only by default. Lobby shows connected count, display names, host remove (LOBBY only), start requires >=1 participant. Host start transaction opens first round, server sets `openedAt`/`deadline`, event sequence increments. Participant submits one answer per round; first accepted answer locks it, idempotent retry same payload returns prior acknowledgement, different payload after lock 409. No answer key until reveal allowed. Deadline server rejects late answers, closes round via lazy check + existing scheduled pattern; host can close early explicitly, cannot reopen. Host reveal aggregate distribution, correct answer only if policy; next round after reveal; finish final leaderboard, podium, summary and persistence. Host disconnected: round deadline remains valid; participant state recoverable; host reconnects. Stale active session timeout (config, e.g. 2h idle) cancels safely. No client clock authority.

### 8.2 Realtime protocol

Use existing Spring WebSocket/STOMP compatible setup if already available; no Redis infrastructure in this release. Persist authoritative live state and event sequence in PostgreSQL; single-instance live notification broker is sufficient for current deployment. Client uses authorized same-origin connection and authenticated subscribe/command channel; never pass bearer token in URL. Host account authorization and opaque participant credential; public PIN gives join only, not access to private state/host actions. Broadcast only sanitized participant views; host-only roster and analytics channel; correct keys never in open-question payload. Mutating commands via REST preferred (idempotency/validation); WebSocket event signals client to fetch state. HTTP polling fallback (e.g. 2–3s active, backoff on error) handles missing WS/reconnect; snapshot includes sequence, serverTime, current state; ignore stale events, recover gaps with GET. Document multi-instance broker limitation; correctness remains DB-based; scaling is later technical phase.

Events: `LOBBY_UPDATED`, `SESSION_STARTED`, `ROUND_OPENED`, `ANSWER_ACCEPTED` (private ack), `ROUND_CLOSED`, `ROUND_REVEALED`, `LEADERBOARD_UPDATED`, `SESSION_FINISHED`, `SESSION_CANCELLED`, `STATE_RESYNC`. Public lobby payload never exposes emails/tokens; presence best effort not grading evidence. Host actions lock session/round and validate state/revision; participant answer unique `(round_id, participant_id)` and correct version IDs. Ranking by earned points DESC, correct count DESC, stable joined_at/id ASC (speed not rewarded). No duplicate finish result rows. Live results persist for teacher review/export and authorized participant result; cancelled sessions excluded from completed rankings.

### 8.3 Frontend screens

Host: create, settings, PIN/QR, roster, start, round monitor (answers count not identity leakage), close/reveal/next, podium/results, historical sessions. Participant: join, lobby, round, countdown, answer acknowledgement, waiting/reveal, scoreboard, final result, reconnect/offline. Polling fallback tested; no fake animated participant counts in real mode. Mobile full-screen optional not forced. No microphone/camera surveillance.

---

## 9. Advanced analytics, export və integrity signals

Teacher overview and version analytics: total completed attempts, unique known students vs guest attempts (never label guest distinct names as unique students), active/abandoned/pending, average/best/median, pass rate, duration median/mean, completion rate, category/difficulty performance, score histogram, trend over time, attempt details, hardest questions, option distribution, blank rate and sample size. Default current version; explicit compare versions, normalized percent, note question IDs change per version; question-level comparison only by provenance when trustworthy. Filter date, mode, version, classroom/assignment, score range. Use same server filters for exports. For per-question time only record server-observed intervals if genuinely instrumented; label estimate, omit if no data. Difficulty = (incorrect + partial + blank per stated rule) / presented finalized eligible answers; show correct/partial/blank separately. Pool denominators use presented questions, not all version attempts. Existing analytics compatibility preserved.

Export: existing CSV kept with injection neutralization; XLSX via compatible library and PDF summary/report via server or frontend renderer (explicit choose/document, real file output). Owner-only; bounded rows/page or streaming with limits, safe filename, correct MIME, UTC timestamps; no tokens, password hashes or hidden answers in unauthorized exports. Student own result report allowed under review rules. CSV import question templates with column headers, validation preview, row errors and atomic import (no partial by default); max 500 rows/file, <=2 MB; type-specific schema or initially support SINGLE_CHOICE/TRUE_FALSE with explicit unsupported-type message; spreadsheet formula strings never executed; downloadable sample.

Integrity signals (opt-in, per quiz/assignment): tab visibility change, fullscreen exit, reconnect, duplicate concurrent connection hint, unusual answer timing (server-observed). Front client emits event types only, server timestamp and bounded metadata; no webcam, screen recording, keystroke capture, clipboard contents, device fingerprint, location. Notice before play; accessible alternative if fullscreen unsupported. Signals advisory; no automatic penalty, auto-disqualification or claim of cheating. Teacher owner sees event summary/timeline; student can view notice/own relevant signals where appropriate. No IP/name-based identity enforcement. Bound event frequency and retention (default 30 days; configurable cleanup using existing scheduled infrastructure). Preserve current rate limiting, don't implement new distributed limiter.

---

## 10. Notifications, AI, admin və product operations

### 10.1 In-app notifications

Account-only inbox, unread count, paged list, read one/all, dismiss if supported. Types ASSIGNMENT_PUBLISHED, ASSIGNMENT_DUE_SOON (once per deadline), GRADE_FINALIZED, ACHIEVEMENT_EARNED, CLASSROOM_APPROVED, LIVE_INVITE (if classroom host invites), QUIZ_MODERATION_NOTICE. Persist recipient, type, resource reference, message key + safe params, read_at, created_at, dedupe key. No email/SMS/push delivery in this release. Generate in same business transaction where straightforward, or idempotent scheduled task; ensure recipient authorization at click. Mark-all affects own user only. Teacher cannot send arbitrary mass messages this release.

### 10.2 AI-assisted authoring (credential-independent application behavior)

Teacher selects topic, language (AZ/EN), question count (1–20), difficulty, type(s), instructions; AI suggests draft questions/explanations and optional tags. Document to Quiz: upload PDF/DOCX, parse bounded text (<=10 MB, max 50 pages or equivalent extracted text budget, no external URL fetching, no execution of embedded files/macros); show extraction preview, generate questions based on content. Translation, explanation suggestion and difficulty classification operate on teacher-owned draft. AI performance insight uses aggregate teacher-owned stats only, no guest tokens/emails/student private text; teacher reviews suggestion. AI grading assistant for ESSAY is advisory only, opt-in per request and provider policy; teacher sets final grade, never auto-publish or auto-grade. Avoid sending identifiable learner information to provider; if sensitive data cannot be safely minimized, disable and explain.

Provider abstraction (existing Spring-compatible library or simple adapter; no forced Spring Boot upgrade). Environment config `AI_PROVIDER`, `AI_API_KEY` (example blank), model configurable, timeout, bounded output, structured JSON validation against question types; per request cap. If no real key/provider, return explicit `AI_NOT_CONFIGURED`/503 and UI disables generation with setup guidance; test provider deterministic only in test/dev mock. No fake real generation. Do not buy credits, create account or call paid external service without explicit credentials/config; external integration is reported not verified if absent. AI outputs untrusted; reject invalid options/types/answers, no raw HTML, no autonomous execution, no document instruction overriding application policy. Teacher previews, edits/selects and explicitly adds to draft/bank; cancellation/no changes safe. Document contents and extracted text not persisted unnecessarily; file retention/deletion documented. Jobs status `PENDING/RUNNING/SUCCEEDED/FAILED/CANCELLED`, ownership, input summary, bounded structured output, error code not secrets; synchronous provider with persisted status or existing scheduler according to codebase, no broker needed. AI-related screens work with mock API and show real not-configured state. CSV import/export independent of AI always works.

### 10.3 Super Admin (product scope only)

Minimal operations dashboard: total accounts by role, total published/public quizzes, completed attempts by mode, active live sessions, reports pending. Search/page users, view safe public/account summary, suspend/restore user if already-compatible account lifecycle can be introduced additively; if suspend, existing authorized checks enforce disabled account (minimal required authorization, not auth redesign). Moderate public quiz: hide/reinstate listing, prevent public starts and exclude global credits when hidden; preserve owner history and active attempt policy. Handle reports (OPEN/RESOLVED/DISMISSED), reason and timestamp, minimal actor metadata for moderation record, not generalized security audit log. No admin ability to view private answer keys, guest tokens, arbitrary teacher data exports or impersonation. Admin feature flags for product feature availability only if existing mechanism, else config-based availability; no settings secret UI. Controlled admin provisioning documented; no public registration. Notifications for moderation decision. Public counts aggregate, no sensitive individual data.

---

## 11. Database expansion (logical model; actual schema audit required)

Baseline v1.0 defines `users`, `refresh_tokens`, `quizzes`, `quiz_versions`, `questions`, `options`, `attempts`, `attempt_answers` with UUID PKs and version-safe composite relationships. Actual Flyway schema is authoritative; reuse existing names/constraints and next unused migration number. Do not edit previously applied migrations. New migrations additive, backfill existing single-choice rows and defaults, preserve old rows and API. Use PostgreSQL types already adopted by repo (enum vs varchar/check), UTC `timestamptz`, numeric exact points. Do not create every table blindly if existing equivalent; reuse/extend. These are target logical entities, not executed SQL.

### 11.1 Extend existing entities

| Entity | New logical fields / rules |
|---|---|
| users | role STUDENT/SUPER_ADMIN (existing TEACHER retained), optional account active/suspended status only if needed for product moderation; do not change password/token storage |
| quizzes | public moderation state and hidden_at/reason or dedicated moderation table; keep code/status/owner |
| quiz_versions | visibility, mode, difficulty, language, schedule start/end, close policy, review policy, pass threshold, attempt limit, access password hash if set, pool size, ranked flag, integrity signals; map old booleans, default safe; immutable after publish |
| questions | type default SINGLE_CHOICE, points default 1, difficulty, media reference, optional bank provenance, grading configuration (typed restricted fields/JSONB) |
| options | existing choice rows, optional image reference, matching pair/right metadata as normalized rows or typed config; correct keys restricted |
| attempts | nullable student_id, mode, assignment_id nullable, eligibility snapshot, max_points, earned_points, grading_status, pass result; keep existing score/count/status and guest token; source identity exclusive rules where appropriate |
| attempt_answers | typed selected IDs/text/numeric/mapping via validated JSONB or normalized child tables; legacy option_id retained; earned_points, manual state, flag_for_review; correct count distinct from partial |

For multi-choice/matching references either normalized child tables with composite version/question FKs (`attempt_answer_selections` etc.) or validated typed JSONB with transactional checks and tests. Prefer normalization where enforceable. Keep all existing cross-version FK protections. No incorrect selection may point to other question/version. Existing exactly-four/one-correct constraints adapt only by type; don't weaken SINGLE_CHOICE validation. Old data maps without changing old score/answer review. If database migration requires altering a check/enum, implement compatible additive strategy and verify upgrade on existing data.

### 11.2 New logical tables

All IDs UUID unless compound PK noted; timestamps UTC. `NN` means NOT NULL. Add indexes for FKs/query paths; all tables scoped by owner/user/session. `created_at` common default; update timestamps for mutable rows. FK deletion restrict for historical rows; draft-only child cascade where safe. No plaintext secret or tokens.

| Table | Core fields / keys / constraints |
|---|---|
| student_profiles | user_id PK/FK users; public_alias unique normalized; leaderboard_opt_in bool default false; optional avatar media ID; daily_goal_type/value; created/updated |
| categories | id PK, owner_id nullable for platform defaults, name, normalized_name, status; unique namespace/name |
| tags | id PK, owner_id NN, normalized_name, display_name; unique(owner_id,normalized_name) |
| quiz_version_tags | (quiz_version_id,tag_id) PK; snapshot tag label if rename allowed; both FK |
| quiz_bookmarks | (student_id,quiz_id) PK, created_at |
| quiz_ratings | (student_id,quiz_id) PK, rating 1..5, created/updated; completed attempt eligibility validated |
| question_banks | id PK, owner_id NN, name, description, archived_at, revision |
| bank_questions | id PK, bank_id NN, type, text, explanation, points, difficulty, typed grading config, media_id, revision |
| bank_question_options | id PK, bank_question_id NN, position, text, correct, media_id; unique(question,position) |
| bank_question_tags | (bank_question_id,tag_id) PK |
| media_assets | id PK, owner_id NN, storage_key unique, mime_type, size_bytes, width/height, alt_text, status, created_at; no public path credentials |
| ranked_credits | id PK, student_id NN, quiz_id NN, quiz_version_id NN, attempt_id unique NN, earned_points/max_points, answered_count, correct_count, finished_at; unique(student_id,quiz_id); version and attempt consistency |
| achievements | code PK, title_key, description_key, threshold/config (fixed seed) |
| student_achievements | (student_id,achievement_code) PK, earned_at, optional source_attempt_id |
| classrooms | id PK, owner_id NN, name, description, invite_code unique, status, join_policy, archived_at |
| classroom_members | id PK, classroom_id NN, student_id NN, status, joined_at, updated_at; unique(classroom_id,student_id) |
| assignments | id PK, classroom_id NN, quiz_version_id NN, title, instructions, status, open_at,due_at,late_until, attempts_allowed, grade_policy, review_policy, published_at, closed_at |
| assignment_recipients | id PK, assignment_id NN, student_id NN, member_id NN, assigned_at, excused_at, extra_attempts default 0; unique(assignment_id,student_id) |
| manual_grade_history | id PK, attempt_answer_id NN, grader_id NN, old_points,new_points, feedback, reason, revision, created_at; append history |
| live_sessions | id PK, host_id NN, quiz_version_id NN, pin, status, round_time_sec, max_participants, current_round_position, event_sequence, started_at, finished_at; active unique pin; timestamps |
| live_participants | id PK, session_id NN, student_id nullable, display_name, participant_token_hash unique, expires_at, joined_at, removed_at; unique active student/session when applicable |
| live_rounds | id PK, session_id NN, question_id NN, quiz_version_id NN, position, status, opened_at, deadline, closed_at, revealed_at; unique(session_id,position) |
| live_answers | id PK, round_id NN, participant_id NN, session_id NN, typed answer, earned_points, is_correct, answered_at; unique(round_id,participant_id); cross-session FK or transactional invariant |
| live_results | id PK, session_id NN, participant_id NN, earned_points,max_points,correct_count,answered_count,finalized_at; unique(session_id,participant_id) |
| attempt_events | id PK, attempt_id NN, event_type, safe bounded metadata JSONB, occurred_at(server), optional client timestamp; index(attempt_id,occurred_at) |
| notifications | id PK, recipient_id NN, type, resource_type/id, safe params, dedupe_key, created_at, read_at; unique(recipient_id,dedupe_key) |
| quiz_reports | id PK, quiz_id NN, reporter_id NN, reason_code, text bounded, status, reviewer_id, resolution, created_at, resolved_at |
| moderation_actions | id PK, actor_id NN, target_type/id, action, reason, created_at; minimal product moderation history, not security audit redesign |
| ai_generation_jobs | id PK, owner_id NN, purpose, status, input_summary, structured_output, error_code, created_at, completed_at, expires_at |

If categories/tags use existing entities, avoid duplication. Assignment version must belong to teacher's quiz and classroom owner; start must match recipient, version, membership. Live round question belongs to pinned version; answer participant and round belong same session; teacher cannot mutate other owner's resources. Composite FKs/unique keys where feasible, transaction locks/checks for multi-row invariants. No result row duplicated for retries. Ranked credit references correct attempt/version/quiz, never client supplied points. `ranked_credits` is a ledger of eligibility/credit, not a cache; rebuild aggregates from it.

### 11.3 Conceptual ERD (new relationships, not all fields)

```mermaid
erDiagram
  USERS ||--o| STUDENT_PROFILES : profile
  USERS ||--o{ QUIZZES : owns
  QUIZZES ||--o{ QUIZ_VERSIONS : versions
  QUIZ_VERSIONS ||--o{ QUESTIONS : contains
  QUESTIONS ||--o{ OPTIONS : choices
  QUIZ_VERSIONS ||--o{ ATTEMPTS : pinned
  USERS o|--o{ ATTEMPTS : student
  ATTEMPTS ||--o{ ATTEMPT_ANSWERS : records
  QUESTIONS ||--o{ ATTEMPT_ANSWERS : answered
  ATTEMPT_ANSWERS ||--o{ MANUAL_GRADE_HISTORY : history
  USERS ||--o{ QUESTION_BANKS : owns
  QUESTION_BANKS ||--o{ BANK_QUESTIONS : contains
  BANK_QUESTIONS ||--o{ BANK_QUESTION_OPTIONS : choices
  USERS ||--o{ RANKED_CREDITS : earns
  QUIZZES ||--o{ RANKED_CREDITS : credits
  ATTEMPTS ||--o| RANKED_CREDITS : eligible
  USERS ||--o{ CLASSROOMS : teaches
  CLASSROOMS ||--o{ CLASSROOM_MEMBERS : includes
  USERS ||--o{ CLASSROOM_MEMBERS : enrolls
  CLASSROOMS ||--o{ ASSIGNMENTS : assigns
  QUIZ_VERSIONS ||--o{ ASSIGNMENTS : version
  ASSIGNMENTS ||--o{ ASSIGNMENT_RECIPIENTS : recipients
  USERS ||--o{ ASSIGNMENT_RECIPIENTS : assigned
  ASSIGNMENTS o|--o{ ATTEMPTS : submission
  USERS ||--o{ LIVE_SESSIONS : hosts
  QUIZ_VERSIONS ||--o{ LIVE_SESSIONS : pinned
  LIVE_SESSIONS ||--o{ LIVE_PARTICIPANTS : joins
  LIVE_SESSIONS ||--o{ LIVE_ROUNDS : rounds
  LIVE_ROUNDS ||--o{ LIVE_ANSWERS : answers
  LIVE_PARTICIPANTS ||--o{ LIVE_ANSWERS : submits
  LIVE_PARTICIPANTS ||--o| LIVE_RESULTS : result
  ATTEMPTS ||--o{ ATTEMPT_EVENTS : signals
  USERS ||--o{ NOTIFICATIONS : inbox
  USERS ||--o{ AI_GENERATION_JOBS : authoring
```

### 11.4 Migration and index requirements

- Audit migration numbering, schema constraints, enum representation, tests first. Append migrations by module, transactional where supported. Use safe default/backfill for legacy rows; no production data deletion, no reset database command against user data. Test fresh PostgreSQL plus baseline→new upgrade seeded old quizzes/attempts and preserve outputs.
- Indexes: `ranked_credits(student_id,finished_at)` and `(finished_at,quiz_id)`, unique(student,quiz); public discover status/visibility/category; quiz versions owner/status as existing; attempts(student_id,status,finished_at), assignment/member/status; bank owner/search; classroom invite unique; live active PIN and session status/deadline, round/participant answer unique; notifications(recipient,read_at,created_at). Use bounded queries, no N+1. SQL EXPLAIN or tests for main leaderboard and gradebook queries if feasible; no premature indexing of all columns.
- Define retention for guest attempt tokens using existing behavior; integrity/AI transient files cleanup; no new unrelated session cleanup redesign. Old historical published version cannot be destructively removed. Report data retention choices in implementation docs.
- Update actual DBML/ERD from final migrations in backend `docs/database/product-expansion-v2.dbml` if feasible; validate syntax with available parser, report if not run. This specification's logical ERD is illustrative, not claim of actual schema execution.

---

## 12. API contract — new product surface

All paths below relative to `/api/v1`. Final OpenAPI contract must reconcile names and DTOs with actual existing API before frontend implementation. Do not rename/remove working legacy endpoints; extend additively. Existing response envelope and error payload remain. `T`=teacher owner, `S`=authenticated student, `A`=account, `G`=guest/attempt credential, `H`=live host, `L`=live participant credential, `M`=admin, `P`=public. All collections pageable when unbounded. Codes are case-normalized according to existing rules. Public DTOs and protected DTOs separate; server derives actor/owner, never trusts client user_id. Authorization remains enforced even if UI hides an action.

### 12.1 Learner, catalog and ranks

| Method / path | Access | Purpose |
|---|---|---|
| POST `/auth/register/student` | P | Create STUDENT account, preserve teacher registration behavior |
| GET/PATCH `/students/me/profile` | S | Private profile, alias, preferences, global consent, goal |
| GET `/students/me/dashboard` | S | Own summary, recent activity, active attempts, upcoming assignments |
| GET `/students/me/attempts` | S | Pageable own history, mode/category/date filters |
| GET `/students/me/attempts/{id}/result` | S | Own finalized/pending result, respect review policy |
| GET `/students/me/progress` | S | Period/category aggregates and trends |
| GET `/students/me/achievements` | S | Awarded + available badges |
| GET `/students/me/bookmarks` | S | Own saved public quizzes |
| PUT/DELETE `/students/me/bookmarks/{quizId}` | S | Idempotent add/remove |
| GET `/discover/quizzes` | P | Search/filter/sort public available quizzes |
| GET `/discover/quizzes/{id}` | P | Public quiz preview, no answer keys |
| GET `/discover/categories` | P | Visible categories only |
| PUT `/discover/quizzes/{id}/rating` | S | Upsert rating after completion |
| POST `/discover/quizzes/{id}/reports` | S | Submit bounded report |
| GET `/leaderboards/global` | P | metric,period,page,size; public opted-in rows |
| GET `/leaderboards/global/me` | S | Own rank/reason for selected metric/period |
| POST `/play/{code}/start` | P/S | Existing guest flow; account-linked path uses authenticated identity, mode and access settings; see auth conflict note |

Auth conflict note: existing attempt endpoints accept opaque guest bearer, teacher endpoints JWT. For student-linked attempt creation, use explicit authenticated route (e.g. `POST /students/me/play/{code}/start`) if optional JWT on legacy public route is ambiguous. Return attempt token as existing, bind student_id from server principal; no client-supplied student_id. Student can resume own active attempt via authenticated owner route that uses existing safe token strategy or principal-bound authorization, never return old raw token from DB hash. Explicitly document whether learner attempt API uses JWT, opaque attempt token, or distinct routes/headers; preserve guest access semantics and test neither credential authorizes unrelated resource.

### 12.2 Teacher authoring and player extensions

| Method / path | Access | Purpose |
|---|---|---|
| GET/POST `/question-banks` | T | Own banks, create |
| GET/PATCH/DELETE `/question-banks/{id}` | T | Read/update/archive bank |
| GET/POST `/question-banks/{id}/questions` | T | Search/create bank questions |
| PUT/DELETE `/question-banks/{id}/questions/{qid}` | T | Update/remove draft bank question |
| POST `/question-banks/{id}/questions/{qid}/copy` | T | Duplicate/move by explicit target |
| POST `/quizzes/{id}/draft/questions/from-bank` | T | Copy selected owned bank questions, revision |
| GET/POST `/teacher/categories` | T | Own/default categories |
| GET/POST `/teacher/tags` | T | Own tags; normalized dedupe |
| PATCH `/quizzes/{id}/draft` | T | Extend existing settings DTO; revision |
| POST/PUT existing draft question routes | T | Typed question DTO; legacy support |
| POST `/quizzes/{id}/draft/import/preview` | T | CSV validation and row-level preview |
| POST `/quizzes/{id}/draft/import` | T | Validated atomic apply, revision |
| GET `/quizzes/import/template.csv` | T | Download sample template |
| POST `/media` | A (teacher use by default) | Authorized multipart image upload |
| GET `/media/{id}` | authorized | Read only if owner/authorized published attempt or public thumbnail |
| DELETE `/media/{id}` | T | Delete only unreferenced owned asset |
| GET `/attempts/{id}` | G / own S | Extend snapshot typed question/order and server time |
| PUT `/attempts/{id}/answers/{qid}` | G / own S | Legacy optionId or typed answer; save |
| PUT `/attempts/{id}/flags/{qid}` | G / own S | Review flag, no scoring change |
| POST `/attempts/{id}/events` | G / own S | Allowed bounded integrity event; if enabled |
| POST `/attempts/{id}/submit` | G / own S | Existing idempotent submit, pending/final grading fields |
| GET `/attempts/{id}/result` | G / own S | Result with review gate, weighted/count fields |
| GET `/quizzes/{id}/stats` | T | Advanced aggregates, filters, version selection |
| GET `/quizzes/{id}/results` | T | Existing results + grading/mode/filters |
| GET `/quizzes/{id}/results.xlsx` | T | Bounded authorized spreadsheet |
| GET `/quizzes/{id}/results.pdf` | T | Summary report; may instead use documented frontend print/download with real PDF |
| GET `/teacher/grading` | T | Own pending answer queue |
| PUT `/teacher/grading/answers/{id}` | T | Points/feedback/revision; reason for regrade |

### 12.3 Classroom and assignments

| Method / path | Access | Purpose |
|---|---|---|
| GET/POST `/classrooms` | T/S | List own/enrolled (role scoped); create teacher only |
| GET/PATCH `/classrooms/{id}` | T/S | Owner or active member view; patch owner |
| POST `/classrooms/join` | S | Join via code, return membership state |
| POST `/classrooms/{id}/invite-code/rotate` | T | Rotate own class invite |
| POST `/classrooms/{id}/archive` | T | Archive |
| GET `/classrooms/{id}/members` | T | Roster (owner only) |
| PATCH `/classrooms/{id}/members/{memberId}` | T | Approve/remove membership |
| POST `/classrooms/{id}/leave` | S | Leave membership |
| GET/POST `/classrooms/{id}/assignments` | T/S | Role-filtered list / teacher create |
| GET/PATCH `/assignments/{id}` | T/S | Detail / owner draft update |
| POST `/assignments/{id}/publish` | T | Pin version + recipients |
| POST `/assignments/{id}/close` | T | Close new starts |
| POST `/assignments/{id}/archive` | T | Archive history |
| GET `/assignments/{id}/recipients` | T | Pageable roster status |
| POST/PATCH `/assignments/{id}/recipients` | T | Add member, excuse/grant retry via explicit contract |
| POST `/assignments/{id}/start` | S | Start authorized pinned assignment, enforce limits |
| GET `/assignments/{id}/my-result` | S | Own selected grade, status and attempts |
| GET `/assignments/{id}/results` | T | Owner submission summary/list |
| GET `/classrooms/{id}/gradebook` | T | Paged roster and assignment grades |
| GET `/classrooms/{id}/gradebook.csv` | T | Gradebook export (+ xlsx/pdf if renderer available) |

### 12.4 Live API and events

| Method / path | Access | Purpose |
|---|---|---|
| GET/POST `/live/sessions` | T | Own sessions / create pinned session |
| GET `/live/sessions/{id}/host` | H | Host snapshot with permitted details |
| GET `/live/join/{pin}` | P | Public lobby metadata, no private details |
| POST `/live/join/{pin}` | P/S | Join, return participant id + opaque credential |
| GET `/live/sessions/{id}/participant` | L | Sanitized participant snapshot |
| POST `/live/sessions/{id}/start` | H | Open first round, revision |
| POST `/live/sessions/{id}/rounds/{rid}/answer` | L | Typed answer, private ack, deadline enforced |
| POST `/live/sessions/{id}/rounds/{rid}/close` | H | Early close |
| POST `/live/sessions/{id}/rounds/{rid}/reveal` | H | Reveal round |
| POST `/live/sessions/{id}/next` | H | Open next round |
| POST `/live/sessions/{id}/finish` | H | Finish last revealed round, idempotent |
| POST `/live/sessions/{id}/cancel` | H | Cancel |
| DELETE `/live/sessions/{id}/participants/{pid}` | H | Lobby removal only |
| GET `/live/sessions/{id}/results` | H | Owner final results |
| GET `/live/sessions/{id}/participant/result` | L | Own result + permitted scoreboard |

WebSocket subscription surfaces and auth transport defined in OpenAPI companion `docs/api/live-events.md` with event schema, recipients, reconnect and polling fallback. No unauthenticated subscription by session ID; test unauthorized subscribe. If implementation uses HTTP polling first, mark WS as deferred until actually tested; do not claim real push via polling.

### 12.5 Notifications, AI and moderation

| Method / path | Access | Purpose |
|---|---|---|
| GET `/notifications` | A | Own inbox, unread/count/page |
| PATCH `/notifications/{id}/read` | A | Idempotent mark read |
| POST `/notifications/read-all` | A | Own notifications only |
| GET `/ai/capabilities` | T | Availability/purposes, no secret/config values |
| POST `/ai/jobs` | T | Generation/explanation/translation/insight job |
| POST `/ai/jobs/from-document` | T | Bounded multipart extraction + generation |
| GET `/ai/jobs/{id}` | T | Own job status/validated suggestions |
| POST `/ai/jobs/{id}/cancel` | T | Cancel pending/running if feasible |
| GET `/admin/overview` | M | Aggregate platform summary |
| GET `/admin/users` | M | Safe paged account summary |
| PATCH `/admin/users/{id}/status` | M | Controlled suspend/restore (if implemented) |
| GET `/admin/quizzes` | M | Public/moderation queue safe summary |
| PATCH `/admin/quizzes/{id}/moderation` | M | Hide/reinstate public access |
| GET `/admin/reports` | M | Paged report queue |
| PATCH `/admin/reports/{id}` | M | Resolve/dismiss with reason |

### 12.6 DTO examples (illustrative — reconcile with existing envelope)

```json
{
  "type": "MULTIPLE_CHOICE", "text": "Select relational databases",
  "points": 2, "difficulty": "EASY", "explanation": "Teacher-only until review",
  "options": [
    {"text": "PostgreSQL", "correct": true},
    {"text": "MySQL", "correct": true},
    {"text": "Redis", "correct": false}
  ]
}
```

```json
{"type":"MULTIPLE_CHOICE","optionIds":["uuid-a","uuid-b"]}
```

```json
{
  "status":"SUBMITTED", "gradingStatus":"FINALIZED",
  "totalQuestions":10, "correctCount":7, "incorrectCount":2,
  "unansweredCount":1, "partialCount":0, "pendingManualCount":0,
  "earnedPoints":14, "maxPoints":20, "percent":70.00, "passed":true,
  "reviewAvailable":false, "reviewReleaseAt":"2026-12-14T10:00:00Z"
}
```

```json
{
  "metric":"MOST_CORRECT", "period":"LAST_30_DAYS", "asOf":"2026-12-13T12:00:00Z",
  "periodStart":"2026-11-13T12:00:00Z", "page":0, "size":20, "total":1,
  "rows":[{"rank":1,"alias":"JavaLearner","rankPoints":260.00,"quizzes":3,
    "answered":30,"correct":26,"accuracy":86.67,"average":86.67}]
}
```

Use 400 malformed, 401 auth failure, 403 role restriction, 404 not found/hidden or ownership rule as existing, 409 state/revision conflict, 422 semantic validation, 429 existing throttling, 503 optional provider unavailable. Return stable domain error codes (e.g. `QUIZ_NOT_AVAILABLE`, `ASSIGNMENT_ATTEMPT_LIMIT`, `REVIEW_NOT_RELEASED`, `LIVE_ROUND_CLOSED`, `AI_NOT_CONFIGURED`), no hidden answer material in errors. API examples illustrative, not generated contract; frontend and backend both use the same versioned OpenAPI file.

---

## 13. Implementation backlog & acceptance tests

Use IDs in commits, docs and implementation report. Each phase includes working empty/error/loading cases and its relevant automated tests. Frontend phase uses mocks first; corresponding backend phase implements real behavior. Integration validates the same acceptance scenarios with mocks off.

| ID | Feature | Acceptance criterion |
|---|---|---|
| V2-001 | Baseline audit + contract | Both current main SHAs, dirty files, migration versions, auth/route envelope and test status recorded; no source overwrite; OpenAPI checked in |
| V2-002 | Navigation / roles | Guest can still join; teacher sees existing workspace; student role sees learner dashboard; unauthorized navigation rejected by API |
| V2-003 | Optional learner account | Student register/login, own new linked attempt, resume and history; teacher registration regression test; no guest auto-claim |
| V2-004 | Catalog | Public published visible, unlisted/private/draft/archived/hidden absent, filters/page stable; code join still works |
| V2-005 | Favorites/ratings | Idempotent bookmark, one account rating after completed attempt, own lists isolated |
| V2-006 | Question bank | Create/edit/copy/import/select; cross-owner 404; copy-on-use version unaffected by later bank edit |
| V2-007 | Typed questions | All seven supported types validated, frontend controls and correct server scoring; old four-option quiz works |
| V2-008 | Weighted score | Mixed points, blanks, partial/manual and exact pass threshold correct; no score trusts client |
| V2-009 | Settings/schedule/pool | Time-window boundaries, password, guest limit behavior, stable pool/order, delayed review, snapshot immutability |
| V2-010 | Practice/player | Flag/save/resume/retry, immediate feedback locks answer when configured, practice excluded from ranking |
| V2-011 | Student dashboard | Real period metrics, recent attempts, category stats, goals and empty state; no private leaks |
| V2-012 | Global scoreboard | All six metrics, period, pagination, tie rules, minimum sample, opt-out, guest/unranked/private exclusion, own rank |
| V2-013 | Ranked credit | Concurrent submit/retry/republish never doubles logical quiz credit; no historical guest promotion; moderation exclusion |
| V2-014 | Badges/streak | UTC day/streak boundaries, idempotent awards, daily goal progress, no abandoned award |
| V2-015 | Classroom membership | Create/join/approve/remove/leave, owner and student isolation, invite rotation, duplicate join safe |
| V2-016 | Assignment | Pinned version, recipient snapshot, start limit under concurrency, late/close policy, student isolation |
| V2-017 | Gradebook/manual grading | BEST/LATEST, pending/final/late/excused, grade revision, regrade history, final statistics and notification |
| V2-018 | Live lobby | Host create/pin/QR, bounded join, roster updates, host-only actions, reconnect |
| V2-019 | Live rounds | Server timer, one answer/round, late rejection, reveal timing, next/finish/cancel transitions, no answer leaks |
| V2-020 | Live result/realtime | Persisted score, deterministic podium, reconnect state, authenticated WS if implemented + polling fallback, no duplicate result |
| V2-021 | Analytics | Version/mode/class filters, proper denominators and pending exclusions, normalized percent, no invented timing |
| V2-022 | Import/export | Validated CSV preview + atomic apply, CSV formula safety, actual XLSX/PDF output or clearly documented blocked optional format |
| V2-023 | Media | Valid image upload/view, unsupported files rejected, authorized access, referenced asset protected |
| V2-024 | Integrity | Notice, bounded signals, teacher timeline, no automatic punishment, no capture of sensitive contents |
| V2-025 | Notifications | Assignment/grading/badge event dedupe, own inbox/read/read-all, no external delivery dependency |
| V2-026 | AI-assisted authoring | Topic/document generation adapter, validated preview, teacher apply only; unavailable provider handled honestly |
| V2-027 | Admin | Controlled admin role, safe dashboard, public quiz moderation and rank exclusion, teacher/student routes deny admin actions unless authorized |
| V2-028 | Integration & regression | Clean baseline→v2 migrations, backend/frontend build, actual browser journeys with real API, previous tests pass or documented preexisting failure |
| V2-029 | Delivery | Both feature branches committed and pushed, no main merge, actual test output/limitations and SHA report |

### 13.1 Test strategy

- Baseline: run existing Maven Wrapper `verify` and frontend `npm ci`, test, build, available lint/typecheck and E2E before changing code if environment allows. Record baseline failures, do not delete/disable tests to get green.
- Backend unit tests: scorer strategy per type, normalization/tolerance, weighted percent, passing threshold, ranking tie/min sample, streak, review release, assignment/live states, report policy.
- PostgreSQL integration (existing Testcontainers): fresh migration, upgrade from pre-v2 migration and sample old data, unique and composite FK rules, ownership across accounts, concurrent ranked credit/assignment starts/live answer/submission, cleanup, opt-out/moderation filters, manual grade finalization.
- API integration: response/HTTP code matches OpenAPI, DTO no hidden keys before review, auth/attempt token isolation, public listing privacy, media/download authorization, malformed CSV and AI provider absent, export MIME/file content.
- Frontend component tests: filters, responsive forms, typed answers, autosave feedback, stale response handling, countdown, pending grades, no data placeholders in real mode, settings, rank rows, error and unauthorized states.
- Real browser E2E (Playwright existing): teacher creates typed quiz → publish → guest old code flow; student signs in → public quiz → result → global rank; teacher classroom → student joins → assignment → gradebook; teacher essay quiz → pending → grading finalized; live host and two participant contexts → round → reveal → result with reconnect; media/import, no-provider AI state; unauthorized paths. Test mobile 360px and desktop. Run against disposable DB only.
- Local performance smoke: existing 30 concurrent attempts regression; new scoreboard/gradebook bounded query smoke, live room example 30 participants if resources permit; report actual numbers/environment, no fabricated benchmark or production guarantee.
- Optional integrations: AI provider test double only for contract, real provider skipped if no key; distinguish mock E2E from real. External services not required for most product features.

### 13.2 Definition of Done (per phase and feature)

Feature implemented front/back as applicable, API contract matches, migration upgrade non-destructive, permissions/validation and historical results preserved, automated acceptance checks pass where available, no placeholders in real mode, docs/config examples updated, no real secrets in commits, all changes staged deliberately, meaningful commit, push to feature branch. If blocked, mark `PARTIAL`/`BLOCKED` with concrete cause and next action, continue unrelated tasks. No false PASS, no TODO-only completion. Stable working phases remain committed even if subsequent phase blocked.

---

## 14. Delivery workflow — two repositories, frontend first

### 14.1 Branch and source control policy

- Confirm actual remote origin identity for each repo; paths may be `quiz-app-frontend`/`quiz-app-backend` or `quizhub-*`. Do not create duplicate clones unless existing working directory absent and remote accessible. Preserve uncommitted user work, never stash/reset/clean automatically. If dirty, use separate git worktree or clone from fetched origin/main; do not modify original working tree. If branch already exists, inspect divergence and use existing branch safely or unique suffix (report). Never force push/rebase remote work without approval.
- Create separate feature branch in each repository from respective `origin/main`, suggested same name `feature/product-expansion-v2`. If local main contains unpushed user commits, record that fact; do not silently discard or include them. Do not commit/push to main/develop or alter protected branches, tags, branch protection, GitHub settings. No merge or automatic PR merge. Optional draft PR only if desired and supported, not required; user reviews and merges manually.
- Commit/push incrementally after coherent verified work; do not wait until end for one giant commit. Git history per repo independent. Use conventional commits, no generated secrets/binaries/node_modules/build artifacts. Push explicit branch, not `--all`.
- Initial frontend contract/docs and mock layer first. All planned frontend phases completed or explicitly blocked before first backend implementation commit. Backend read-only inspection allowed up front. API contract frozen at frontend handoff with SHA; backend reconciliation only if needed, tracked and minimal, both repos updated, tests re-run. Integration fixes can touch both after backend phase. Frontend must not require nonexistent backend during mock development.

### 14.2 Suggested commits (split further when useful)

| Phase | Frontend repository | Backend repository |
|---|---|---|
| F0/B0 | `docs: define v2 product and API contract` | `docs: sync v2 contract and migration plan` |
| F1/B1 | `feat: add learner navigation and discovery` | `feat: add learner profiles and public discovery` |
| F2/B2 | `feat: expand quiz editor and typed player` | `feat: extend versioned quiz authoring and scoring` |
| F3/B3 | `feat: add learning dashboard and global scoreboards` | `feat: calculate ranked credits and learner statistics` |
| F4/B4 | `feat: add classrooms and grading screens` | `feat: implement classroom assignments and grading` |
| F5/B5 | `feat: build live quiz host and participant flows` | `feat: implement persistent live quiz sessions` |
| F6/B6 | `feat: add reporting media notifications and AI screens` | `feat: add product operations and authoring integrations` |
| F7/B7 | `test: cover product expansion browser flows` | `test: verify v2 migrations and product invariants` |
| Integration | `fix: connect v2 screens to verified backend contracts` | `fix: align v2 API integration and regression coverage` |
| Delivery | `docs: record frontend release status` | `docs: record backend release status and review notes` |

All frontend rows F0–F7 first, then backend rows B0–B7, then integration. No fake empty commits merely to match this table. Atomic commits per actual coherent change. Push each verified phase to its feature branch using `git push -u origin <actual-feature-branch>` initial and explicit branch later; record failures without bypassing authentication.

### 14.3 Required handoff outputs

In each repo `docs/PRODUCT_EXPANSION_STATUS.md`: phase status (DONE/PARTIAL/BLOCKED/NOT_STARTED), exact implemented routes/modules, baseline SHA, current SHA, tests run and actual pass/fail/skip, migration IDs, dependency/config changes, mock vs real status, missing credentials/tools, known limitations, next actions. In each repo same `docs/api/product-expansion-v2.openapi.yaml` and decision log; compare checksums or diff at handoff. Backend includes actual schema summary/ERD and instructions for disposable DB upgrade tests. Frontend README contains mock start command vs real start, feature flags and test instructions. Never log sensitive config values.

Final Codex report: links to both pushed feature branches, latest SHA each, ordered commit list, feature-by-feature status, test commands + outcomes, manual review checklist, blockers, explicit statement whether main untouched and remote push succeeded, any local user files left untouched. No production deployment, no merge, no claim of work completed if time/environment interrupted.

### 14.4 Owner review before merge

1. Review migrations and source diff; baseline v1 behaviors retained.
2. Review ranking eligibility, account consent, grading and assignment rules, live state, privacy and any deviations.
3. Start local disposable environment, verify mock mode OFF, test teacher/guest/student/live/gradebook journeys, inspect logs.
4. Review optional providers and config, confirm no secrets committed. Review CI status in both repos.
5. Approve and merge manually in dependency-aware order (backend first at release deployment or coordinated release; development order remains frontend first). New frontend may require backend feature contract; do not deploy incompatible frontend alone. Production deployment only after explicit decision.

---

## 15. Next release — deferred technical/security backlog

After owner review of product expansion: audit baseline and v2 authorization, Redis/shared rate limiting, OTP email verification and password recovery, email service/outbox, refresh/session management, account hardening and security audit log, monitoring/metrics/tracing, dependency/security scans, staging/prod deployment, backup automation, load/stress tests at target scale, TLS/proxy config, reliable multi-instance realtime broker. Decide stronger identity/anti-abuse before treating global leaderboard as high-stakes or verified. Do not implement these separate upgrades in v2 product task. Existing correctness controls stay active.

**End of specification.**
