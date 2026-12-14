# Starts an isolated QuizHub demo backend (its own PostgreSQL volume). The backend's DemoDataInitializer fills an
# empty database on startup with 1 teacher, 3 students and their sample content.
#   .\scripts\demo-data\start-demo.ps1            start (seeds only an empty demo database)
#   .\scripts\demo-data\start-demo.ps1 -Reset     delete the demo database and seed again
param(
  [int]$Port = 8090,
  [string]$Origin = 'http://localhost:5173,http://localhost:5174',
  [string]$Accounts = (Join-Path $PSScriptRoot '..\..\..\demo\demo-accounts.md'),
  [switch]$Reset
)
# Windows PowerShell treats progress written to stderr by docker as errors under 'Stop'; exit codes are checked instead.
$ErrorActionPreference = 'Continue'
$root = Resolve-Path (Join-Path $PSScriptRoot '..\..')
Set-Location $root
$envFile = Join-Path $root '.env.demo'
$project = 'quizhub-demo'
$secret = { param($count) $bytes = New-Object byte[] $count; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes); [Convert]::ToBase64String($bytes).Replace('/', 'x').Replace('+', 'y').Replace('=', 'z') }

if (-not (Test-Path $envFile)) {
  # Random local-only secrets; .env.* is ignored by Git.
  @(
    "DB_PASSWORD=$(& $secret 24)",
    "JWT_SECRET=$(& $secret 48)",
    "QUIZHUB_HTTP_PORT=$Port",
    "APP_ALLOWED_ORIGINS=$Origin",
    'APP_AUTH_COOKIE_SECURE=false'
  ) | Set-Content -Path $envFile -Encoding ascii
}
$settings = Get-Content $envFile
if (-not ($settings -match '^APP_DEMO_DATA_ENABLED=')) { Add-Content -Path $envFile -Value 'APP_DEMO_DATA_ENABLED=true' -Encoding ascii }
if (-not ($settings -match '^APP_DEMO_DATA_PASSWORD=')) { Add-Content -Path $envFile -Value "APP_DEMO_DATA_PASSWORD=Demo-$((& $secret 12).Substring(0, 14))" -Encoding ascii }
$password = ((Get-Content $envFile) -match '^APP_DEMO_DATA_PASSWORD=' | Select-Object -First 1).Split('=', 2)[1]

# Reuse the developer's optional AI settings from .env through the process environment, so the key is not copied.
$devEnv = Join-Path $root '.env'
if (Test-Path $devEnv) {
  foreach ($line in Get-Content $devEnv) {
    if ($line -match '^\s*(AI_PROVIDER|AI_API_KEY|AI_MODEL)\s*=\s*(.*)$' -and -not [Environment]::GetEnvironmentVariable($Matches[1])) {
      [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2].Trim().Trim('"').Trim("'"), 'Process')
    }
  }
}

if ($Reset) { docker compose -p $project --env-file $envFile down -v }
if (-not (Test-Path 'target\quiz-app-backend-0.0.1-SNAPSHOT.jar')) { .\mvnw.cmd -B -ntp -DskipTests package }
docker compose -p $project --env-file $envFile up -d --build
if ($LASTEXITCODE -ne 0) { throw 'docker compose failed' }

# The initializer runs before the backend reports ready, so readiness means the data is in place.
$base = "http://127.0.0.1:$Port"
for ($i = 0; $i -lt 90; $i++) {
  try { if ((Invoke-WebRequest -UseBasicParsing "$base/actuator/health/readiness" -TimeoutSec 2).StatusCode -eq 200) { break } } catch {}
  Start-Sleep -Seconds 2
}

$query = { param($sql) docker exec "$project-db-1" psql -U quizhub -d quizhub -At -F ' | ' -c $sql }
$accountsInDb = & $query "select role, name, email from users where email like '%@demo.test' order by role desc, name"
if (-not $accountsInDb) { throw "No demo accounts found; check 'docker logs $project-backend-1' for 'Demo data'." }
$codes = & $query "select v.title, q.code from quizzes q join quiz_versions v on v.quiz_id = q.id and v.status = 'PUBLISHED' order by v.title"
$invite = & $query "select invite_code from classrooms order by name limit 1"
$pins = & $query "select state, pin from live_sessions order by state"
New-Item -ItemType Directory -Force (Split-Path $Accounts) | Out-Null
@(
  '# QuizHub demo hesabları', '',
  "Ünvan: http://localhost:5173 və ya http://localhost:5174 (frontend demo rejimində, backend $base)", '',
  "Bütün hesabların parolu: ``$password``", '',
  'Rol | Ad | E-poçt', '---|---|---'
) + $accountsInDb + @('', '## Kodlar', '') + ($codes | ForEach-Object { "- $_" }) + @(
  "- Sinif dəvət kodu: $invite"
) + ($pins | ForEach-Object { "- Canlı oyun: $_" }) | Set-Content -Path $Accounts -Encoding utf8
"Accounts and codes: $Accounts"
"Backend: $base. Frontend: 'npm run dev -- --mode demo' (port 5173), or while another dev server runs: 'npx vite build --mode demo' then 'npx vite preview --mode demo --port 5174'."
