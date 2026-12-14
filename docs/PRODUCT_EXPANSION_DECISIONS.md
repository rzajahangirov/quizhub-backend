# QuizHub v2 decisions

## Compatibility and identity

- Prefix all endpoints with `/api/v1`. The existing success response carries `data` and `message`. Errors are unwrapped and carry `code`, `message`, optional `fieldErrors` and `traceId`. Existing pages use `content`, `pageNumber`, `pageSize`, `totalElements`, `totalPages` and `last`.
- Keep `/auth/register` as teacher registration. Student registration is explicit at `/auth/register/student`. Both roles use the existing JWT, rotating HttpOnly refresh cookie, same-origin API transport and logout. Assign roles on the server. The frontend routes by role and the API enforces it.
- The legacy guest join remains `POST /play/{code}/start`. An authenticated student uses `POST /students/me/play/{code}/start`. The player reuses the existing attempt capability. Account-owned resume rotates it through `POST /students/me/attempts/{id}/resume`. The API never returns a previous raw token. Guest history remains guest history.
- Existing editor and preview paths remain valid. Draft settings are optional additive properties under the draft response's `settings`. Legacy single-choice payloads still use the existing revision and four-option rules. Dates are UTC over the wire.
- Discover uses only public current versions while they are available. Existing quizzes retain unlisted visibility. The same version snapshot governs mode, schedules and rank eligibility. A practice attempt is driven by the published mode.
- The global scoreboard follows the exact ordering and first-credit rules in §6. Private, guest and practice attempts never appear there. Period and metric selections are sent to the server and rendered in the supplied order.
- Live delivery uses authenticated polling snapshots in the initial contract. The sequence is monotonic. Realtime push remains a separate delivery item until implemented and verified.

## Delivery and contract

The OpenAPI 3.1 document is serialized as JSON-compatible YAML so repository scripts can validate it without a new runtime dependency. Operations with `x-contract-detail: proposed` describe planned surface and aren't a claim of implemented IO. The delivery status records verified implementations and deviations. Optional external providers expose explicit unavailable state. Test fixtures are enabled only in Vite development/test mode using `VITE_PRODUCT_V2_MOCK=true`.

## Finalization revision 2.0.0-rc.4

- The contract is byte-identical in both repositories and every operation maps to a backend route. rc.4 only records observed behaviour: nullable `gradingStatus` and bank `importId`, final-only grade points, PNG/JPEG live media, 204 integrity events, the admin account list, suspension rules and AI advice failure codes.
- Account suspension is product authorization, not the deferred security redesign. It bumps `users.auth_version`, which every access token must match, revokes refresh families and disables account-linked attempt, media and live capabilities. Restoring requires a new login; earlier tokens stay invalid. Admin accounts are outside this route (404), so no admin can lock out another admin or themselves. Tokens issued before V15 carry no claim and are read as version 0, which matches the backfilled default.
- A wrong-role route shows an in-place access-denied state rather than redirecting; the API answers 403 independently.
- Integrity signals stay advisory. `DUPLICATE_CONNECTION` needs overlapping heartbeats from different per-page ids (reloads do not qualify, cooldown one minute, at most four live page ids). `UNUSUAL_ANSWER_TIMING` needs the five intervals between the six newest server-observed first answers to be under 400 ms (at most once a day per attempt). Neither changes scores, grades or ranking.
- WebP uploads are decoded and stored as PNG, so media responses are PNG or JPEG. Live round media is served only to that session's participants while the round showing it is open.
- AI advice is advisory. Analytics sends only aggregate statistics of an owned quiz. Essay advice sends only a teacher-supplied excerpt (rejected if it contains an email, URL or phone number, and only with explicit confirmation) plus the question's maximum points; the stored answer is never sent. Without a provider the routes answer 503 `AI_NOT_CONFIGURED`; provider errors answer 502 `AI_PROVIDER_FAILED`.
- A resumed attempt opens at the first unanswered question. Text answers save 600 ms after typing stops, and navigation and submit wait while text is unsaved.

## Integrated revision 2.0.0-rc.2

- Typed answers use the existing attempt capability. Legacy results retain question counts, and v2 adds exact point totals, grade status and delayed review. Optional per-question practice feedback locks that answer after its first save. Classroom attempts stay out of public standings.
- Live uses persisted PostgreSQL state and authenticated polling. Participant tokens remain in headers, and the host uses the account JWT. The client uses the server sequence and round deadline after reconnect.
- The existing CSV and stats routes retain their v1 contract. The additive insights, XLSX and PDF routes accept version, mode, classroom, assignment and UTC dates. CSV import accepts the published template and applies an expiring preview to the selected draft atomically.
- Images are locally stored PNG/JPEG, read by their owner or the authorized attempt or learner. AI authoring supports bounded document preview and an optional Google Gemini or OpenAI provider, chosen with `AI_PROVIDER`. Without configuration, generation responds with HTTP 503 and `AI_NOT_CONFIGURED`.
- The specification is identical to the source document. The acceptance table records gaps and verification evidence for each repository.
