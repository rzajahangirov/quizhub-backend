# QuizHub v2 — Backend çatdırılma vəziyyəti

**Mərhələ:** 3 — Product Expansion Finalization. **Son yeniləmə:** 14 dekabr 2026. Sahibin review-u gözlənilir; merge və deploy edilməyib.

## Budaq və müqavilə

- Budaq `feature/product-expansion-v2`. `main` `3e49eba5faa7b6b088904c6081713cfc1dd8658b` commit-ində dəyişməz qalıb.
- Finalization commitləri: `1ad7e9d` (kataloq, tarixçə, rekord, bank əməliyyatları, V14), `047a50d` (qiymət təfərrüatı, canlı media, siqnallar, hesab dayandırma, AI tövsiyəsi, V15–V16), `13b5add` və sonrakı test commitləri, `d7a0d19` (müqavilə və DBML).
- [OpenAPI 2.0.0-rc.4](api/product-expansion-v2.openapi.yaml) frontend nüsxəsi ilə bayt-bayt eynidir. SHA-256 `d2e181945bb6d3437937650b3567ebc8db1c4465eaea2a14f8bcfd1791e99585`. 113 yol, 131 əməliyyat; hər əməliyyat controller marşrutuna uyğun gəlir, 46 lokal `$ref` həll olunur. Əvvəlki versiyalar: rc.1 `73d907bb…`, rc.2 `a9e3cd33…`, rc.3 `41b94c34…`.
- [Spesifikasiya](PRODUCT_EXPANSION_V2.md), [qərarlar](PRODUCT_EXPANSION_DECISIONS.md), [canlı protokol](api/live-events.md), [əməliyyatlar](PRODUCT_OPERATIONS.md).

## Miqrasiyalar

| ID | Dəyişiklik |
|---|---|
| V6–V7 | Rollar, tələbə profili, açıq kataloq siyasəti, reytinq, seçilmişlər və hesabla bağlı cəhd |
| V8–V9 | Tipli suallar və cavablar, xal və regrade tarixçəsi, işarələmə, sual bankı |
| V10 | Bir viktorina üzrə unikal sıralama krediti və nailiyyətlər |
| V11 | Sinif, üzvlər, sabit tapşırıq alıcıları və paralel cəhd limiti |
| V12 | Canlı sessiyalar, turlar, iştirakçılar və qəbul edilən cavablar |
| V13 | Bildiriş, moderasiya, kateqoriya/etiket, media, CSV önbaxışı, AI işləri |
| V14 | `question_imports.bank_id`, idxalın tam bir hədəfi (`quiz_id` və ya `bank_id`) |
| V15 | `users.suspended`, `users.auth_version`, `account_moderation` tarixçəsi |
| V16 | `attempt_answers.first_answered_at`, iki server siqnal tipi, `attempt_presence` |

Bütün miqrasiyalar additivdir; V1–V13 dəyişdirilməyib. [DBML](product-expansion-v2.dbml) V16-ya qədər yenilənib.

**Yüksəltmə sübutu (14.12.2026):** əvvəlki sessiyanın sintetik `quizhub-v2-baseline` Compose bazası (PostgreSQL 15.17) V13-də idi. Yeni jar ayrıca konteynerdə həmin bazaya qoşuldu, Flyway V14, V15, V16-nı uğurla tətbiq etdi, readiness `UP` oldu. Yüksəltmədən əvvəl və sonra: 39 istifadəçi, 34 viktorina, 34 versiya, 23 cəhd, 47 cavab, 6 sıralama krediti — eyni. Cəhdlər, cavablar və istifadəçilər üzrə məzmun md5 barmaq izləri eynidir. Yeni sütunlar təhlükəsiz dəyər aldı: dayandırılmış hesab yoxdur, `auth_version` 0 (claim-siz köhnə tokenlər müddəti bitənə qədər işləyir), `first_answered_at` saxta doldurulmayıb.

## Yoxlama

| Əmr / mühit | Nəticə |
|---|---|
| `mvnw.cmd -o -B -ntp clean verify` (PostgreSQL 15 Testcontainers) | **60 keçdi, 0 uğursuz, 0 xəta, 0 buraxıldı.** BUILD SUCCESS |
| Yeni `FinalizationBoundaryTests` (9) | Sabit saatla: V2-009 pəncərə/parol/close/limit/hovuz/gecikmiş icmal, V2-012 dövr sərhədləri və altı metrikin tie-break zənciri, V2-014 UTC streak və hədlər, V2-024 siqnallar, V2-004 müddət sərhədləri, V2-011 rekord bərabərliyi |
| Yeni `FinalizationAccessTests` (5) | V2-027 dayandırma (JWT, refresh, giriş, cəhd tokeni), V2-026 AI tövsiyəsi (503, aqreqat kontekst, məxfilik), V2-023 WebP və canlı media, V2-025 dəvət, V2-021 variant sayları |
| Mutasiya yoxlaması | Accuracy 2 rəqəmə yuvarlaqlaşdırıldıqda `BEST_ACCURACY` testi uğursuz oldu; mənbə bərpa edildi |
| Real Chrome, yüksəldilmiş V16 backend | Frontend statusuna baxın: real 10/10, mock 8/8 |

Real xarici AI provayderinə çağırış sayı sıfırdır. Testlər yalnız disposable Testcontainers bazası və sintetik Compose bazası ilə işlədilib.

## Qəbul meyarları

| ID | Status | Sübut |
|---|---|---|
| V2-001 | DONE | Baza SHA-ları, budaqlar, müqavilə, miqrasiyalar sənədləşdirilib. |
| V2-002 | DONE | Rol marşrutları; real Chrome-da müəllim `/admin`-də yerində 403 mesajı və admin API-də 403 alır. |
| V2-003 | DONE | Tələbə qeydiyyatı, hesabla bağlı cəhd, tokenin rotasiyası. |
| V2-004 | DONE | Müddət sərhədləri 300/301/900/901/taymersiz və sual tipi (backend); real Chrome-da birləşdirilmiş filtrlər və boş nəticə. |
| V2-005 | DONE | Seçilmişlər və uyğun cəhddən sonra reytinq. |
| V2-006 | DONE | Atomik, sahibə məxsus, birdəfəlik bank idxalı və surəti; real Chrome-da idxal və yeni ID-lərlə köçürmə. |
| V2-007 | DONE | Yeddi tip, validasiya, köhnə dördvariantlı format. |
| V2-008 | DONE | Çəkilər, esse, boş və qismən cavab, keçid həddi. |
| V2-009 | DONE | `[from, until)` pəncərəsi, moderasiya/sinif qadağası, parol (start-da yoxlanır, preview-da yox), HARD close taymeri kəsir, tələbə limitləri, qonaq limitsizliyi, hovuz məxrəci, gecikmiş icmal açarları bağlanana qədər gizlədir. |
| V2-010 | DONE | Məşq kilidi (əvvəlki testlər); real Chrome: yazı bir dəfə saxlanır, son redaktə qalır, saxlanana qədər keçid bloklanır, reload sonrası mətn qorunur. |
| V2-011 | DONE | Sinif/tapşırıq filtrləri (backend və real Chrome); rekord: versiyalar üzrə ən yaxşı faiz, bərabərlikdə erkən bitmə, sonra ID; gözləyən/yarımçıq cəhd rekord olmur. |
| V2-012 | DONE | Dəqiq LAST_7/LAST_30/THIS_MONTH sərhədləri, altı metrikin tam tie-break zənciri, yuvarlaqlaşdırılmamış nisbət, minimum nümunə, səhifələmə, öz mövqeyi. |
| V2-013 | DONE | Paralel yekunda bir kredit, qonaq və moderasiya istisnası. |
| V2-014 | DONE | UTC gecəyarısı, bu gün/dünən qaydası, hədlər (10 tamamlanma, 100 düzgün, 3/7 gün), idempotent mükafat, gözləyən/yarımçıq cəhd mükafat vermir. |
| V2-015 | DONE | Dəvət rotasiyası, təsdiq, çıxış. |
| V2-016 | DONE | Versiya/alıcı snapshot-u, paralel start limiti. |
| V2-017 | DONE | Müəllim və tələbə qiymət təfərrüatı; XLSX/PDF parserlə və real Chrome yükləməsi ilə yoxlanıb. |
| V2-018–020 | DONE | PIN/QR, server deadline, idempotent cavab, iki iştirakçı ilə reconnect və podium (real Chrome təkrar keçdi). |
| V2-021 | DONE | Tək/çox seçim dəqiq sayları, boş və göstərilmiş məxrəc; real Chrome-da versiya müqayisəsi. |
| V2-022 | DONE | Bank CSV idxalı və sinif XLSX/PDF real Chrome-da. |
| V2-023 | DONE | Lossless/lossy WebP PNG kimi saxlanır, pozulmuş fayl rədd edilir; canlı media yalnız həmin sessiyanın açıq turunda. UI WebP qəbul edir. |
| V2-024 | DONE | Paralel bağlantı vs reload, 4 bağlantı limiti, 400 ms hədd, opt-in siyasət, xala təsir yoxdur. Player 20 saniyədən bir heartbeat göndərir. |
| V2-025 | DONE | Dəvət hər aktiv, dayandırılmamış üzvə bir dəfə; real Chrome-da inbox linki PIN-ə aparır. |
| V2-026 | DONE | 503 `AI_NOT_CONFIGURED`, deterministik provayderlə tövsiyə, məxfilik və qiymətin dəyişməməsi testlərlə yoxlanıb. 14 dekabrda sahibin Gemini açarı (`gemini-3.8-flash`) ilə demo backend üzərindən real yoxlama: mövzu üzrə 7 tipin hamısı (7 sual, 45 s) və 20 sual (71 s), DOCX-dən 3 sual, analitika və esse tövsiyəsi (Azərbaycan dilində); hamısı validasiyadan keçdi, təklif qaralamaya əlavə edildi. `GeminiQuizProviderTest` (4) lokal stub ilə müqaviləni yoxlayır. |
| V2-027 | DONE | Dayandırma/bərpa (backend və real Chrome); şikayət → həll → gizlətmə (kataloq və kodla giriş bağlanır, sahibə bildiriş) → bərpa real Chrome-da. |
| V2-028 | DONE | Təmiz V1–V16 sxemi və V13 → V16 yüksəltməsi məlumat barmaq izləri ilə. |
| V2-029 | DONE | Hər iki feature budağı GitHub-da; sahibin review-u qalır. |

**Yekun: 29 DONE.** V2-026 14 dekabrda real Gemini provayderi ilə bağlandı.

## Lokal rejim

CSV idxalı üçün Commons CSV 1.14.1, XLSX üçün Apache POI 6.0.0, PDF üçün PDFBox 3.0.8, WebP dekodu üçün TwelveMonkeys `imageio-webp` 3.15.3 istifadə olunur. Könüllü AI konfiqurasiyası `AI_PROVIDER` (`gemini` və ya `openai`), `AI_MODEL`, `AI_API_KEY` ilə verilir; `compose.yaml` bu dəyişənləri konteynerə ötürür.

- Real rejim: backend prosesinə `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` dəyərlərini mühitdən və ya izlənməyən `.env`-dən verin, `mvnw.cmd spring-boot:run` işlədin. Lokal HTTP üçün `APP_AUTH_COOKIE_SECURE=false` və frontend origin-i üçün `APP_ALLOWED_ORIGINS`.
- Yaddaş az olan Windows maşınında testlər üçün: `$env:JAVA_TOOL_OPTIONS='-Xmx768m -XX:ReservedCodeCacheSize=96m -XX:+UseSerialGC -XX:TieredStopAtLevel=1'` (wrapper boşluqlu yolda `-DargLine` dəyərini düzgün ötürmür).
- Login limiti IP üzrə 15 dəqiqədə 5 cəhddir və yaddaşdadır. Real E2E qrupları arasında disposable backend-i yenidən başladın.
- `main` budaqlarına toxunulmayıb. Merge və production deploy edilməyib. Redis, OTP, e-poçt, parol bərpası, paylanmış limit, WebSocket və monitorinq 6–8-ci mərhələlərə saxlanılıb.
