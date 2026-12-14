# QuizHub — CI/CD və qorunan Vercel Preview hesabatı

## Nəticə

Backend üzrə CI, GHCR release, GitHub OIDC və SSM bir axında birləşdirildi. Server agentinin iki orijinal commit-i merge tarixçəsində saxlanıldı. Frontend qorunan Vercel Preview üçün nisbi `/api/v1` relay ilə hazırlandı. Mövcud Caddy qaydası saxlanılır. `https://quizhub-api.duckdns.org/api/v1/discover/categories` credential olmadan HTTP 403 qaytardı və TLS sertifikatı OS trust store ilə yoxlandı.

**Preview URL** Hələ yaranmayıb. Cari iş qovluğunda Vercel layihə linki və CLI sessiyası tapılmadı, `VERCEL_TOKEN` mövcud deyildi və qoruma səviyyəsi təsdiqlənmədi. Bu icra Preview deploy etmədi. Frontend Git budağında avtomatik Vercel deploy söndürülüb. Mövcud Vercel deployment, EC2 və production konfiqurasiyasına dəyişiklik edilməyib.

## USIN auditindən QuizHub-a tətbiq edilənlər

USIN əsas budaq push-u ilə test, GHCR, SSH və health check-i ardıcıl işlədirdi. Commit-ə bağlı yayım, cache, deployment serialization, məhdud health polling və persistent data yanaşmaları saxlanıldı. QuizHub öz Maven Wrapper, Testcontainers, Flyway və iki müstəqil repo quruluşunu qoruyur.

USIN-dəki server-side Git sync, CI-dən tətbiq sirlərinin SSH vasitəsilə ötürülməsi, dəyişən latest tag və test edilmiş JAR-dan ayrı rebuild götürülmədi. QuizHub paketi tam SHA ilə etiketləyir, eyni yoxlanmış image-i digest üzrə istifadə edir və yalnız təsdiqlənmiş AWS rolu ilə məhdud SSM sənədini çağırır. [Audit və müqayisə matrisi](REFERENCE_PROJECT_AUDIT.md)

## Transfer və backend inteqrasiyası

| Fayl | Təsdiqlənmiş SHA-256 |
|---|---|
| Bundle | `04d27b4e2caf981cb56b27df742beaf006f04b12093a33882ecc100a739b5ed3` |
| Patch | `9f37a06eb2f79e7d1ee49f9b1c6483ac53c154f76fc0e27911369a077de5bc35` |
| Transfer müqaviləsi | `3806c806c573f02336c5d541fb8a2e1d2a950ed8295ca2f890106ea042ebc682` |

Bundle əvvəlki V2 baza commit-i `326ffa4533bf8fa4ebef6cfef4a59bcc91476ade` ilə yoxlandı. Patch-in iki diff-i bundle-dan gətirilmiş orijinal commit-lərlə eyni çıxdı. `91d4633aa012f96cbf06420ab1bbbf7569348e16` və `edad0c8d25e67a5a621913e92243c780795c726f` hər ikisi inteqrasiya commit-inin ancestry-sindədir.

- Yeganə backend release workflow-u `.github/workflows/backend-release.yml`-dir. Handoff-dakı `release-main.yml` aktiv ağaca daşınmadı. Mövcud PR və feature CI qorunur.
- CI Maven testlərindən çıxan jar-la digest-ə sabitlənmiş amd64 non-root image yaradır. Archive checksum, OCI mənbə və revision, OpenAPI hash və Flyway fingerprint saxlanılır. GHCR publication və SSM iki ayrılmış icazə mərhələsidir.
- Manual staging tam təsdiqlənmiş SHA ilə işləyir. Eyni dəqiq SHA üzrə uğurlu staging release manifesti production-a rebuild olmadan promote edilə bilər. Production default bağlıdır və məlum staging instance-ına production deploy rədd olunur.
- Server runner host lock, köhnə generation rəddi, backup, digest-ə bağlı migrasiya təsdiqi, image yoxlaması, Flyway doğrulaması və readiness tələb edir. Uğursuz eyni-schema release-də app rollback sınağı edilir. Schema dəyişibsə server manual recovery marker saxlayır. Data bərpası ayrıca operator işidir.
- Spring Boot `4.1.0 → 4.1.3` dəyişdirildi. İlk Trivy skanı 8 düzəlişi olan kritik tapıntıya görə gate-i blokladı. Patch və handoff-dan sonrakı run 0 düzəlişi olan kritik tapıntı gördü və keçdi. 3 yüksək/kritik tapıntı scan artefaktında saxlanılır. Bu, image-in bütün risklərdən təmiz olduğu iddiası deyil.
- SSM sənədi, AWS role trust, GHCR real publish, canlı backup/restore və server deploy yalnız sahib və server agenti tərəfindən təsdiqlənəcək. [Vahid server müqaviləsi](SERVER_INTEGRATION_CONTRACT.md), [Aktivləşdirmə və rollback](OPERATIONS_AND_ACTIVATION.md)

## Frontend relay və fayllar

Vercel Node.js handler Gateway credential-i yalnız server env-dən alır. Brauzerdə relative `/api/v1` və mock off saxlanılır. Target təsdiqlənmiş DuckDNS hostuna sabitdir. Relay path, metod və Origin-i yoxlayır, müştərinin gateway header-inə etibar etmir və Caddy redirect-lərini izləməz. App `Authorization`, `quizhub_refresh`, etibarlı Origin, multipart və binary stream qorunur. `Set-Cookie` ayrı serializasiya olunur. Qeyri-Strict, Domain-li və zidd atributlu refresh cookie rədd olunur. Proxy bütün cavabları private/no-store qaytarır.

Vercel standart 4.5 MB request həddi 5 MiB media və 10 MiB sənəd limitindən aşağıdır. 2 MiB CSV standart həddə sığır. 20 MiB inbound beta 4 GB plan seçimi tələb edir və aktivləşdirilməyib. Böyük binary export buffer olunmur; 6 MiB stream kontrakt testi keçib, canlı Vercel həddi ayrıca yoxlanacaq. [Vercel funksiya limitləri](https://vercel.com/docs/functions/limitations), [20 MiB beta](https://vercel.com/changelog/vercel-functions-now-support-request-bodies-up-to-20mib)

Dəyişənlər `VITE_PRODUCT_V2_MOCK=false`, `QUIZHUB_STAGING_RELAY_ENABLED`, `QUIZHUB_STAGING_GATEWAY_HEADER`, `QUIZHUB_STAGING_GATEWAY_SECRET`, istəyə bağlı `QUIZHUB_PREVIEW_ORIGINS` və `VERCEL_SUPPORT_LARGE_REQUEST_BODY`. Credential yalnız server mühitində saxlanılır. Cari Caddy header adı transfer faylında yoxdur, ona görə Preview konfiqurasiyası faktiki xüsusi header adı ilə tutuşdurulmalıdır.

## Git və yoxlama

| Repo | Yoxlanılan əsas implementasiya |
|---|---|
| Backend | `dda3a9dcd5dbbd7bdf226caa7984e1392fd6864f` — server handoff ilə vahid CI/CD |
| Frontend | `d572c18` — Preview relay, product-expansion-v2 merge-i və real E2E düzəlişi ([CI 49186944192](https://github.com/rzajahangirov/quizhub-frontend/actions/runs/49186944192) uğurlu) |

Backend ardıcıllığı `4ab0ac6` audit, `e2e18e4` backend CI, `3799ba5` GHCR/SSM, `75a06b9` security patch, `2382393` staging digest promotion və `dda3a9d` server handoff. Frontend ardıcıllığı `d6cdde8` CI, `a41db53` real API qualification, `9b2b654` backend pin, `5c44784` relay və `6dae01e` relay/real E2E sərtləşdirməsi. Hər iki repo `feature/cicd-production-pipeline` budağındadır. [Backend budağı](https://github.com/rzajahangirov/quizhub-backend/tree/feature/cicd-production-pipeline), [Frontend budağı](https://github.com/rzajahangirov/quizhub-frontend/tree/feature/cicd-production-pipeline)

Test komanda və nəticələri, GitHub run-ları və həll edilmiş uğursuzluqlar [test sübutları](TEST_EVIDENCE.md) sənədində ayrıca göstərilib. Lokal DB, browser, hosted CI və canlı Preview sübutları fərqlidir. `main` budaqlarına push və merge, force push, EC2 deploy, Vercel deploy və production activation aparılmayıb.

## Davam sessiyası (14 dekabr 2026)

- Frontend CI `6dae01e`-də real-browser addımında uğursuz idi. Playwright `github` reporter-i (`aab3e83`) xətanı açıq annotation kimi göstərdi: müəllim tabı qonağın səhifəsindən səhifə yüklənməsinin `/auth/refresh` sorğusu bitmədən çıxırdı, köhnə token təkrar göndərilirdi və backend reuse kimi bütün ailəni ləğv edirdi. Test indi həmin refresh-in 200 qaytarmasını gözləyir (`d572c18`); backend-in reuse yoxlaması dəyişmədi. Bu yarış real istifadəçidə də ardıcıl sürətli reload zamanı sessiyanı bağlaya bilər; backend üçün qısa güzəşt pəncərəsi ayrıca təhlükəsizlik qərarıdır.
- `feature/product-expansion-v2` (Gemini UI, `VITE_API_BASE_URL` resolver-i, build qoruyucuları) frontend CI/CD budağına merge edildi. `vercel.json` relay dizaynında qaldı: xarici rewrite yoxdur, `main` və bu budaq üçün avtomatik deploy söndürülüb. Product budağındakı birbaşa duckdns rewrite-u (403 alacaqdı) silindi (`0a95084`).
- Vercel CLI-də sessiya yoxdur, ona görə Preview deploy edilmədi. `vercel deploy --temporary` qorunmayan deploy yaratdığı üçün istifadə edilmədi. Gateway header adı handoff-da yoxdur; relay yalnız `X-QuizHub-…` formasını qəbul edir. Sahib addımları [aktivləşdirmə siyahısında](ACTIVATION_CHECKLIST.md), server agentinin addımları [server müqaviləsində](SERVER_INTEGRATION_CONTRACT.md#preview-gateway-handoff-checklist-for-the-server-agent).

## Sahibin qalan addımları

1. Vercel-də mövcud QuizHub layihəsinin **Settings → Deployment Protection → Vercel Authentication → Standard Protection** seçimini yoxlayın. CLI-də `npx vercel login`, sonra `npx vercel link` ilə mövcud project-i seçin.
2. Preview-only relay variable-larını qurun. Server agenti ilə gateway header adını tutuşdurun, credential-i Vercel-də Sensitive və Caddy-də server-only saxlayın. Caddy credential-i yoxlamalı və Spring-ə göndərməzdən əvvəl silməlidir.
3. `feature/cicd-production-pipeline` üzərində `npx vercel deploy` işlədib qaytarılan unikal Preview HTTPS origin-i götürün. Spring `APP_ALLOWED_ORIGINS` siyahısına həmin origin əlavə edilməlidir. Server agenti birbaşa xarici API üçün 403 qaydasını saxlayır.
4. Qorumanı inkoqnito pəncərə, sonra səlahiyyətli hesabla yoxlayın. Login, reload, refresh rotation, logout, private cache, guest play, upload/export, iki iştirakçı ilə polling və böyük fayl sərhədini Preview-da təkrarlayın. [Frontend Preview təlimatı](https://github.com/rzajahangirov/quizhub-frontend/blob/feature/cicd-production-pipeline/docs/cicd/PROTECTED_VERCEL_PREVIEW.md)
5. AWS və GitHub tərəfində yalnız təsdiqlənmiş custom SSM sənədini, per-environment OIDC rolunu, environment protection, release publication icazəsini və host preflight/backup wrapper-lərini təsdiqləyin. Production üçün ayrı host, schema uyğunluğu, protected environment və sahibin açıq aktivləşdirməsi tələb olunur. [EC2 handoff](SERVER_INTEGRATION_CONTRACT.md)
