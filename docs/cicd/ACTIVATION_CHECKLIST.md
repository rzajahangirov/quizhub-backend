# QuizHub — sahib üçün aktivləşdirmə siyahısı

Bu siyahı yalnız adları göstərir. Heç bir məxfi dəyəri Git-ə, hesabata, CLI arqumentinə, URL-ə və ya `VITE_` dəyişəninə yazmayın. Ətraflı izah: [server müqaviləsi](SERVER_INTEGRATION_CONTRACT.md), [əməliyyatlar və aktivləşdirmə](OPERATIONS_AND_ACTIVATION.md), frontend reposunda `docs/cicd/PROTECTED_VERCEL_PREVIEW.md`.

**Dəyişməz qaydalar:** `main`-ə merge yoxdur; `PRODUCTION_AUTO_DEPLOY_ENABLED` `false` qalır və ya heç qurulmur; `SameSite=Strict`, `HttpOnly`, Origin/CORS yoxlamaları və Caddy-nin birbaşa 403 qaydası zəiflədilmir.

## 1. Qorunan Vercel Preview (frontend)

- [ ] Vercel layihəsi: **Settings → Deployment Protection → Vercel Authentication → Standard Protection** aktivdir.
- [ ] **Settings → Environment Variables**, yalnız **Preview** mühiti (lazım olsa `feature/cicd-production-pipeline` budağı ilə məhdud):

  | Ad | Dəyər | Növ |
  |---|---|---|
  | `VITE_PRODUCT_V2_MOCK` | `false` | adi |
  | `QUIZHUB_STAGING_RELAY_ENABLED` | Caddy hazır olanda `true` | adi |
  | `QUIZHUB_STAGING_GATEWAY_HEADER` | server agentinin təsdiqlədiyi ad; relay yalnız `X-QuizHub-…` formasını qəbul edir | adi |
  | `QUIZHUB_STAGING_GATEWAY_SECRET` | Caddy-dəki eyni credential, 16–512 çap olunan ASCII simvol | **Sensitive** |
  | `QUIZHUB_PREVIEW_ORIGINS` | istəyə bağlı: dəqiq Preview `https://…` origin-ləri, vergüllə | adi |
  | `VERCEL_SUPPORT_LARGE_REQUEST_BODY` | yalnız plan və xərc təsdiqlənəndə `1` | adi |

- [ ] Frontend CI/CD qovluğunda (`quiz-app-frontend-cicd`): `npx vercel login` → brauzerdə təsdiq → `npx vercel link` ilə **mövcud** QuizHub layihəsi → `git branch --show-current` nəticəsi `feature/cicd-production-pipeline` olmalıdır → `npx vercel deploy`. **`--prod` istifadə etməyin.**
- [ ] Çıxan unikal Preview HTTPS origin-i qeyd edin və server agentinə yalnız origin-i və header **adını** göndərin.

## 2. Staging server (server agenti və ya sahib)

- [ ] Caddy relay header-ini yoxlayır, uyğun gəlməyəndə 403 qaytarır və header-i Spring-ə ötürməzdən əvvəl silir. Credential olmadan birbaşa sorğu 403 almağa davam edir.
- [ ] Spring `APP_ALLOWED_ORIGINS` dəqiq Preview origin-ini ehtiva edir. `APP_AUTH_COOKIE_SECURE=true` qalır.
- [ ] Giriş limiti (`LOGIN` 5/15 dəq/IP) `getRemoteAddr()` ilə hesablanır. Relay arxasında bütün Preview istifadəçiləri eyni ünvanla görünür. Sınaq zamanı ardıcıl girişlər 429 verə bilər, hər sınaq qrupundan sonra 15 dəqiqə gözləyin. Etibarlı proxy-dən real IP-nin götürülməsi ayrıca backend dəyişikliyidir.

## 2a. Staging-də test məlumatları (istəyə bağlı)

- [ ] Server runtime konfiqurasiyasında (root-only): `APP_DEMO_DATA_ENABLED=true` və `APP_DEMO_DATA_PASSWORD` (12–72 bayt, **Sensitive**, Git-ə yazılmır).
- [ ] `DemoDataInitializer` olan backend build-i deploy edilir. Birinci startda 1 müəllim (`aysel.mammadova@demo.test`) və 3 tələbə (`kamran.quliyev@`, `nigar.hasanova@`, `leyla.ismayilova@demo.test`) yaradılır. Log-da `Demo data created` görünür; parol log-a yazılmır.
- [ ] Uğurlu startdan sonra `APP_DEMO_DATA_ENABLED=false` edilir; məlumat qalır. Hər hansı demo hesab mövcuddursa initializer heç nə etmir.
- [ ] Production-da **heç vaxt** aktiv edilmir.

## 3. GitHub (backend release)

- [ ] Mühitlər: `release-publication`, `quizhub-staging`, `quizhub-production`. Reviewer və yalnız `main` deployment branch məhdudiyyəti.
- [ ] Repo dəyişənləri: `QUIZHUB_RELEASE_ENABLED`, `QUIZHUB_ACTIVE_ENVIRONMENT` (`staging`), `STAGING_DEPLOY_ENABLED`, `STAGING_APPROVED_BRANCH`, `PRODUCTION_DEPLOY_ENABLED` (`false`/boş), `PRODUCTION_AUTO_DEPLOY_ENABLED` (**`false`/boş**).
- [ ] Mühit dəyişənləri: `AWS_DEPLOY_ROLE_ARN`, `SSM_INSTANCE_ID`, `SSM_DOCUMENT_NAME` (`QuizHubDeployStaging` / `QuizHubDeployProduction`), `SSM_DOCUMENT_VERSION`; production üçün `API_HTTPS_ORIGIN`. Restricted staging-də `API_HTTPS_ORIGIN` boş qalır.
- [ ] GitHub Actions secrets lazım deyil: GHCR üçün daxili `GITHUB_TOKEN`, AWS üçün OIDC.
- [ ] GHCR paketi `ghcr.io/rzajahangirov/quizhub-backend`: repo-ya Actions yazma icazəsi; paket private-dirsə EC2-yə yalnız oxuma credential-i.

## 4. AWS (IAM OIDC və SSM)

- [ ] OIDC provayderi `token.actions.githubusercontent.com`, audience `sts.amazonaws.com`.
- [ ] Hər mühitə ayrı rol, `eu-central-1`; subject `repo:rzajahangirov/quizhub-backend:environment:quizhub-staging` (production üçün `quizhub-production`).
- [ ] Rol yalnız öz sənədi və instance-ı üçün `ssm:SendCommand` və ən dar `ssm:GetCommandInvocation` icazəsinə malikdir. `AWS-RunShellScript`, IAM dəyişikliyi və shell girişi yoxdur.
- [ ] SSM sənədləri `ops/cicd/ssm-document.yaml`-dan qeydiyyata alınır; `Environment` parametrinin `allowedValues` siyahısında tək mühit olur; rəqəmli versiya GitHub mühitində sabitlənir.

## 5. Yoxlama (Preview və staging hazır olanda)

- [ ] İnkoqnito pəncərədə Preview Vercel login səhifəsini göstərir.
- [ ] Səlahiyyətli hesabla: müəllim və tələbə girişi; reload-dan sonra sessiya bərpası; refresh cookie dəyişir; logout-dan sonra `/auth/refresh` 401 qaytarır; qonaq cəhdi; fayl yükləmə; CSV/XLSX/PDF yükləmə; iki iştirakçı ilə canlı oyun polling.
- [ ] Credential olmadan `https://quizhub-api.duckdns.org/api/v1/...` sorğusu 403 qaytarır.
- [ ] Nəticələr və commit SHA-ları [test sübutlarına](TEST_EVIDENCE.md) yazılır.
