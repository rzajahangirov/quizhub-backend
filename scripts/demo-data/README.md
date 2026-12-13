# Demo data

Local-only tooling that starts a separate QuizHub backend with its own PostgreSQL volume (Compose project
`quizhub-demo`) and fills it with Azerbaijani sample content through the public API. It never touches the
development database and refuses non-local URLs.

```powershell
.\scripts\demo-data\start-demo.ps1          # start; seeds only an empty demo database
.\scripts\demo-data\start-demo.ps1 -Reset   # drop the demo database and seed again
docker compose -p quizhub-demo --env-file .env.demo down      # stop (keeps data)
```

The script writes random secrets to `.env.demo` (ignored by Git) on first run, and the demo accounts, the
shared generated password, quiz codes, the classroom invite code and live PINs to `../demo/demo-accounts.md`
next to the repositories. Point the frontend at the demo backend (port 8090 by default) with a local
`quiz-app-frontend/.env.demo` containing `QUIZHUB_PROXY_TARGET=http://127.0.0.1:8090` and
`VITE_PRODUCT_V2_MOCK=false`, then run `npm run dev -- --mode demo`. If your usual dev server already holds
port 5173, Vite refuses a second one in the same folder; serve a build instead with `npx vite build --mode demo`
and `npx vite preview --mode demo --port 5174` (both origins are allowed by default).

AI drafting and advice in the demo use `AI_PROVIDER`, `AI_API_KEY` and `AI_MODEL` from the backend `.env`
when they are set there; the script passes them through the environment and does not copy them into `.env.demo`.

What gets created:

- 2 teachers, 7 students with public aliases and leaderboard consent, 1 admin
- 8 quizzes covering all seven question types: public ranked, timed, practice with instant feedback,
  code-only, a classroom essay quiz, a draft, and an image question
- About 40 finished attempts spread over the past weeks (streaks, trend charts, period filters), an unfinished
  attempt to resume, guest attempts, ratings, bookmarks and an open content report
- A classroom with two assignments, essay submissions with some teacher grades, a question bank,
  a finished live quiz with a podium and a live lobby with classroom invitations

Only two steps use SQL on the demo database: granting the admin role and moving finished attempts into the past.
