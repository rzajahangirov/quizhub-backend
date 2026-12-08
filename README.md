# quizhub-backend

QuizHub runs on Java 21, Spring Boot, and PostgreSQL 15. Its API is served under `/api/v1`. Flyway applies the schema before Hibernate validates it.

## Local verification

Install Java 21 and start Docker. The Maven Wrapper runs unit tests and PostgreSQL integration tests through Testcontainers.

```powershell
.\mvnw.cmd verify
```

On Linux or macOS use `./mvnw verify`.

## Run against local PostgreSQL

Start PostgreSQL and create an empty database named `quiz_app_db`, owned by the role you will use to connect. Flyway creates the schema when the backend starts. From the backend root, copy `.env.example` to `.env` and set `DB_PASSWORD` and `JWT_SECRET`. Use the password for your PostgreSQL role and a cryptographically generated signing key of at least 32 bytes, such as the 64-character hexadecimal output of `openssl rand -hex 32`.

```powershell
.\mvnw.cmd spring-boot:run
```

Spring Boot loads `.env` from its working directory as a properties file. Use plain `KEY=value` lines without shell syntax or enclosing quotes. For a password that requires properties or Compose escaping, supply it through the process environment instead. Run from the backend root or configure that working directory in your IDE. Keep the same JWT signing key across local restarts. Environment variables take precedence, so production can inject secrets at runtime and use the secure cookie default.

Check `http://localhost:8080/actuator/health/readiness` for `UP`. In another terminal at the frontend root, run `npm ci` and `npm run dev`, then open `http://localhost:5173`. If that port is occupied, set `QUIZHUB_WEB_PORT` in the frontend terminal and include the matching origin in `APP_ALLOWED_ORIGINS` in `.env` before restarting the backend.

## Local Compose stack

Build the executable JAR with Maven. Compose reads `DB_PASSWORD` and `JWT_SECRET` from `.env` or the shell environment and starts PostgreSQL with a named volume. It supplies the internal database address and user to the backend. Keep the password used when creating an existing database volume or supply its configured password through the environment.

```powershell
.\mvnw.cmd -DskipTests package
docker compose up --build -d
Invoke-RestMethod http://localhost:8080/actuator/health/readiness
```

`APP_ALLOWED_ORIGINS` defaults to `http://localhost:5173`. Compose binds the application to loopback and sets `APP_AUTH_COOKIE_SECURE=false` for local HTTP. Set it to `true` for HTTPS deployments and configure the actual frontend origin. Use `docker compose down` to stop the stack while retaining its volume.

## Include the browser client

Keep the frontend checkout at `../quiz-app-frontend`. With the same JAR and environment variables, run:

```powershell
docker compose -f compose.yaml -f compose.web.yaml up --build -d
```

Open `http://localhost:5173`. The frontend serves the compiled app and proxies API requests to Spring Boot on the Compose network. Set `QUIZHUB_WEB_PORT` and update `APP_ALLOWED_ORIGINS` to use another port. Stop all three services with `docker compose -f compose.yaml -f compose.web.yaml down`. The database volume is retained.

## Operations

Swagger UI is available at `/swagger-ui.html`. Readiness checks the database. Liveness is available at `/actuator/health/liveness`. Deploy first against a fresh Flyway-managed schema or an independently reviewed migration baseline.

Run backups inside the database container to keep the binary dump intact on Windows. Copy the archive out of the container and restore it into a separate database during a restore drill.

```powershell
docker compose exec db pg_dump -U quizhub -Fc -f /tmp/quizhub.dump quizhub
docker compose cp db:/tmp/quizhub.dump ./quizhub.dump
docker compose cp ./quizhub.dump db:/tmp/quizhub.dump
docker compose exec db createdb -U quizhub quizhub_restore
docker compose exec db pg_restore -U quizhub --exit-on-error --no-owner -d quizhub_restore /tmp/quizhub.dump
```

CI tests the code and builds a local image. Deployment, TLS termination, database backups, and access policies are configured separately for each environment.
