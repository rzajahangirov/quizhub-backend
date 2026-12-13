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

## Integrated revision 2.0.0-rc.2

- Typed answers use the existing attempt capability. Legacy results retain question counts, and v2 adds exact point totals, grade status and delayed review. Optional per-question practice feedback locks that answer after its first save. Classroom attempts stay out of public standings.
- Live uses persisted PostgreSQL state and authenticated polling. Participant tokens remain in headers, and the host uses the account JWT. The client uses the server sequence and round deadline after reconnect.
- The existing CSV and stats routes retain their v1 contract. The additive insights, XLSX and PDF routes accept version, mode, classroom, assignment and UTC dates. CSV import accepts the published template and applies an expiring preview to the selected draft atomically.
- Images are locally stored PNG/JPEG, read by their owner or the authorized attempt or learner. AI authoring supports bounded document preview and an optional OpenAI provider. Without configuration, generation responds with HTTP 503 and `AI_NOT_CONFIGURED`.
- The specification is identical to the source document. The acceptance table records gaps and verification evidence for each repository.
