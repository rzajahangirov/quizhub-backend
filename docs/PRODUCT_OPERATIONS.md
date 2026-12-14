# Product operations

## Database

Flyway V6 adds product roles. V7 adds learner profiles, catalog policy, ratings and bookmarks. V8 adds typed question and attempt data. V9 adds banks. V10 adds ranking credits and achievements. V11 adds classrooms and assignments. V12 adds live sessions. V13 adds inbox, moderation, taxonomy, media, import previews and authoring jobs. The relationship view is in [product-expansion-v2.dbml](product-expansion-v2.dbml).

## Local verification

Run `./mvnw verify` (Windows `mvnw.cmd verify`) with Docker available for the PostgreSQL tests. For disposable browser integration, set `DB_PASSWORD`, `JWT_SECRET`, `QUIZHUB_HTTP_PORT` and `APP_ALLOWED_ORIGINS`, then use a separate Compose project name. The app configuration resolves secrets from the environment or the ignored local `.env` file. Leave them out of frontend configuration and version control.

## Authoring and files

Teacher CSV preview supports RFC 4180 UTF-8 files up to 2 MB and 500 rows. It accepts single-choice and true/false questions. The template is available at `GET /api/v1/quizzes/import/template.csv`. A valid preview expires after 30 minutes and is consumed in the same transaction as the draft update. A draft holds at most 100 questions. XLSX output caps results at 5,000 and writes participant names as string cells. PDF is a one-page aggregate report. Filter XLSX, PDF and the additive insights endpoint by version, mode, UTC date range and classroom or assignment. The legacy CSV route retains its existing contract.

Image uploads accept PNG or JPEG up to 5 MB and 12 megapixels. The backend checks the actual format and re-encodes the pixels, discarding original metadata. PostgreSQL stores the bytes. A teacher can read their own assets, and an attempt token or linked student account can read assets referenced by that attempt. Foreign keys prevent deletion of referenced images.

## Live and notifications

Live state uses authenticated polling, with guest participant capabilities separate from teacher sessions. The server persists participants, round deadlines, accepted answers and sequence numbers. Polling or a command advances an expired round. Two hours of inactivity cancels a session on next access. Notification dedupe is enforced by database uniqueness. Assignment reminders run locally through the existing scheduler. Integrity events are advisory and retained for 30 days. They record only an allowed event type and a server timestamp.

## AI configuration

Set `AI_PROVIDER` (`gemini` or `openai`), `AI_API_KEY` and `AI_MODEL` in the backend's runtime environment. A Compose deployment must pass all three into the running `backend` service. Recreate the backend container after changing those settings. A blank, `none` or unsupported provider leaves AI off. With incomplete settings, the teacher capability route returns `configured: false` and generation returns HTTP 503 with `AI_NOT_CONFIGURED`. A startup message that configuration loaded confirms the settings are present. Verify upstream access and model permissions with an authorized synthetic request. The Maven test run sets `AI_PROVIDER=none` by default.

Topic and document authoring return an AI job for the teacher to poll. A bounded worker calls the provider and validates every suggestion. Gemini drafting has a 180-second budget while the relay handles only short job creation and status requests. Restarted or interrupted jobs expire after five minutes. Uploads accept PDF or DOCX up to 10 MB, with a 50-page PDF limit and a 25,000-character extraction limit. The job retains no uploaded file or extracted source text in the database. Teacher approval is a separate draft edit.

Analytics and essay advice use the same provider and are written in Azerbaijani. The web client submits advice with `?async=true` and polls the owned job at `GET /api/v1/ai/advice/jobs/{id}`. Gemini has a 180-second provider budget for background advice. Legacy synchronous requests keep their 40-second OpenAI and 45-second Gemini budgets. The advice job stores the generated advice for one hour and does not store the teacher's excerpt. Gemini sends its key in the `x-goog-api-key` header, requests JSON for drafts and skips thought parts. Blocked, truncated or empty replies are provider failures.

## Administrator role

There is no public admin registration route. An authorized database operator must assign `SUPER_ADMIN` to a dedicated account via the deployment's controlled provisioning process, then the account must sign in again to receive the role. The administrator can see safe account summaries and moderate public listings and reports. Quiz moderation excludes hidden quizzes from public starts, listings and rankings while retaining historical grades.

The export implementation uses [Apache POI](https://poi.apache.org/components/spreadsheet/quick-guide.html) and [Apache PDFBox](https://pdfbox.apache.org/3.0/migration.html). The OpenAI adapter follows the [Responses API structured output guidance](https://developers.openai.com/api/docs/guides/structured-outputs); the Gemini adapter uses the [generateContent REST API](https://ai.google.dev/api/generate-content) with a JSON response MIME type.

## Demo data

`DemoDataInitializer` creates Azerbaijani sample data on startup when `APP_DEMO_DATA_ENABLED=true`: teacher `aysel.mammadova@demo.test`, students `kamran.quliyev@demo.test`, `nigar.hasanova@demo.test` and `leyla.ismayilova@demo.test`, eight quizzes covering every question type, finished and unfinished attempts spread over two weeks, guest attempts, a classroom with assignments and essays, a question bank, ratings, a report and two live sessions. All four accounts use `APP_DEMO_DATA_PASSWORD` (12–72 bytes, never committed). It uses the normal services inside one transaction, does nothing if any demo account exists, and logs only the emails. `compose.yaml` passes both variables to the container. Maven tests force it off; `DemoDataInitializerTests` runs it against a separate PostgreSQL container. Never enable it on production. Usage: [scripts/demo-data/README.md](../scripts/demo-data/README.md).
