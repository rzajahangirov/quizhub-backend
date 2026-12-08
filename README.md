# quizhub-backend

QuizHub runs on Java 21, Spring Boot, and PostgreSQL 15. Its API is served under `/api/v1`. Flyway applies the schema before Hibernate validates it.

## Local verification

Install Java 21 and start Docker. The Maven Wrapper runs unit tests and PostgreSQL integration tests through Testcontainers.

```powershell
.\mvnw.cmd verify
```

On Linux or macOS use `./mvnw verify`.

## Run against local PostgreSQL

Start PostgreSQL and create an empty database named `quiz_app_db`, owned by the role you will use to connect. Flyway creates the schema when the backend starts. In a PowerShell window opened at the backend root, set the connection and local browser settings.

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/quiz_app_db'
$env:SPRING_DATASOURCE_USERNAME = 'postgres'
$env:SPRING_DATASOURCE_PASSWORD = [pscredential]::new('postgres', (Read-Host 'PostgreSQL password' -AsSecureString)).GetNetworkCredential().Password
$env:JWT_SECRET = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
$env:APP_AUTH_COOKIE_SECURE = 'false'
$env:APP_ALLOWED_ORIGINS = 'http://localhost:5173'
.\mvnw.cmd spring-boot:run
```

Check `http://localhost:8080/actuator/health/readiness` for `UP`. In another terminal at the frontend root, run `npm ci` and `npm run dev`, then open `http://localhost:5173`. If that port is occupied, set `QUIZHUB_WEB_PORT` in the frontend terminal and use the matching origin in the backend terminal.

## Local Compose stack

Build the executable JAR with Maven, then set `DB_PASSWORD` and a random `JWT_SECRET` of at least 32 bytes in the shell environment. Compose starts the backend and a database with a named volume.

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
