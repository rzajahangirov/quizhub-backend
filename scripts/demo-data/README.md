# Demo data

Sample data comes from `DemoDataInitializer` in the backend. It runs on startup only when
`APP_DEMO_DATA_ENABLED=true`, uses `APP_DEMO_DATA_PASSWORD` (12–72 bytes) for all four accounts, and does nothing
when any demo account already exists. It goes through the normal services in one transaction, so a failure
leaves nothing behind and the next start tries again. **Never enable it on production.**

What gets created:

- Teacher **Aysel Məmmədova** (`aysel.mammadova@demo.test`) and students **Kamran Quliyev**
  (`kamran.quliyev@demo.test`), **Nigar Həsənova** (`nigar.hasanova@demo.test`) and **Leyla İsmayılova**
  (`leyla.ismayilova@demo.test`) with public aliases and leaderboard consent
- 8 quizzes covering all seven question types: public ranked, timed, practice with instant feedback,
  code-only, a classroom essay quiz, a draft and an image question
- Finished attempts spread over the past two weeks (Kamran has a 5-day streak), an unfinished attempt to resume,
  guest attempts, ratings, bookmarks and an open content report
- Classroom "10-A sinfi" with two assignments, three essays (two graded, one waiting), a question bank,
  a finished live quiz with a podium and a live lobby with a classroom invitation

## Local development database

Add to the backend `.env` (ignored by Git) and start the backend as usual:

```properties
APP_DEMO_DATA_ENABLED=true
APP_DEMO_DATA_PASSWORD=<choose a password>
```

## Isolated Docker demo

```powershell
.\scripts\demo-data\start-demo.ps1          # start; the backend seeds an empty demo database
.\scripts\demo-data\start-demo.ps1 -Reset   # drop the demo database and seed again
docker compose -p quizhub-demo --env-file .env.demo down      # stop (keeps data)
```

The script writes random secrets and the demo password to `.env.demo` (ignored by Git), and the accounts,
password, quiz codes, the classroom invite code and live PINs to `../demo/demo-accounts.md` next to the
repositories. Point the frontend at it with a local `quiz-app-frontend/.env.demo` containing
`QUIZHUB_PROXY_TARGET=http://127.0.0.1:8090` and `VITE_PRODUCT_V2_MOCK=false`, then run
`npm run dev -- --mode demo`. AI settings from the backend `.env` are passed through the environment, not copied.

## Staging server

Set `APP_DEMO_DATA_ENABLED=true` and `APP_DEMO_DATA_PASSWORD` in the server's root-only runtime configuration and
deploy a backend build that contains the initializer. `compose.yaml` passes both variables to the container. After
the first successful start, set `APP_DEMO_DATA_ENABLED=false` again; the data stays.
