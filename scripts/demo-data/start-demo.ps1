# Starts an isolated QuizHub demo backend (its own PostgreSQL volume) and fills it with sample data.
#   .\scripts\demo-data\start-demo.ps1            start (and seed a fresh database)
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

if (-not (Test-Path $envFile)) {
  # Random local-only secrets; .env.* is ignored by Git.
  $secret = { param($count) $bytes = New-Object byte[] $count; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes); [Convert]::ToBase64String($bytes) }
  @(
    ("DB_PASSWORD=" + (& $secret 24).Replace('/', 'x').Replace('+', 'y').Replace('=', 'z')),
    "JWT_SECRET=$(& $secret 48)",
    "QUIZHUB_HTTP_PORT=$Port",
    "APP_ALLOWED_ORIGINS=$Origin",
    'APP_AUTH_COOKIE_SECURE=false'
  ) | Set-Content -Path $envFile -Encoding ascii
}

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

$base = "http://127.0.0.1:$Port"
for ($i = 0; $i -lt 90; $i++) {
  try { if ((Invoke-WebRequest -UseBasicParsing "$base/actuator/health/readiness" -TimeoutSec 2).StatusCode -eq 200) { break } } catch {}
  Start-Sleep -Seconds 2
}

$seeded = docker exec "$project-db-1" psql -U quizhub -d quizhub -At -c "select count(*) from users where email like '%@demo.test'"
if ([int]$seeded -gt 0) {
  "Demo data is already present. Use -Reset to start over. Accounts: $Accounts"
} else {
  New-Item -ItemType Directory -Force (Split-Path $Accounts) | Out-Null
  $env:DEMO_BASE_URL = $base
  $env:DEMO_DB_CONTAINER = "$project-db-1"
  $env:DEMO_BACKEND_CONTAINER = "$project-backend-1"
  $env:DEMO_OUTPUT = $Accounts
  node (Join-Path $PSScriptRoot 'seed.mjs')
  if ($LASTEXITCODE -ne 0) { throw 'Seeding failed' }
}
"Backend: $base. Frontend: 'npm run dev -- --mode demo' (port 5173), or while another dev server runs: 'npx vite build --mode demo' then 'npx vite preview --mode demo --port 5174'."
