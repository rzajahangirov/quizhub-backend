# QuizHub v2 — Backend çatdırılma vəziyyəti

## Budaq və müqavilə

- Budaq `feature/product-expansion-v2`, baza `3e49eba5faa7b6b088904c6081713cfc1dd8658b`. Hər iki başlanğıc iş qovluğu təmiz idi.
- Test olunan frontend mənbə commit-i `d1aa2310cbd1bdc4d1db938a82d1108fe8ed3ed2`, backend mənbə commit-i `8fc09cffdeeea845cec37cace29703b9709d4b40`. Bu status commit-i sənədləşdirmə üçündür.
- Frontend handoff `653fe83` ilə API `2.0.0-rc.1` donduruldu. İlkin SHA-256 `73d907bb4424412f88b82358f6c45ad87b0e7ed71dc24c102dc0de1cf80a7051`.
- İnteqrasiya [OpenAPI 2.0.0-rc.2](api/product-expansion-v2.openapi.yaml) ilə uzlaşdırılıb. SHA-256 `a9e3cd3315c07f2114f997ef76951766cc9588139de3f513c70c0c0fe62dd4c2`. Hər iki nüsxə eynidir. 98 yolun JSON strukturu, lokal istinadları və path parametrləri yoxlanıb.
- [Spesifikasiya](PRODUCT_EXPANSION_V2.md) mənbə sənədi ilə eynidir. [API qərarları](PRODUCT_EXPANSION_DECISIONS.md) və [canlı protokol](api/live-events.md) seçilən davranışı izah edir.

## Miqrasiyalar

| ID | Dəyişiklik |
|---|---|
| V6–V7 | Rollar, tələbə profili, açıq kataloq siyasəti, reytinq, seçilmişlər və hesabla bağlı cəhd |
| V8–V9 | Tipli suallar və cavablar, xal və regrade tarixçəsi, işarələmə, sual bankı |
| V10 | Bir viktorina üzrə unikal sıralama krediti və nailiyyətlər |
| V11 | Sinif, üzvlər, sabit tapşırıq alıcıları və paralel cəhd limiti |
| V12 | Canlı sessiyalar, turlar, iştirakçılar və qəbul edilən cavablar |
| V13 | Bildiriş, moderasiya, kateqoriya/etiket, media, CSV önbaxışı, AI işləri |

V1–V5 üzərində hazırlanmış iki viktorina və iki cəhd olan ayrıca PostgreSQL veritabanı V13-ə keçdi. Hər iki say yüksəltmədən dərhal sonra əvvəlki dəyərdə qaldı. Testcontainers təmiz sxemi də yaratdı. [DBML əlaqələri](product-expansion-v2.dbml) və [əməliyyat parametrləri](PRODUCT_OPERATIONS.md).

## Yoxlama

Başlanğıc backend yoxlaması 34 test, frontend yoxlaması 10 vahid test və iki real Chrome v1 ssenarisi ilə keçdi. Frontend handoff 10 vahid test, production build və beş mock Chrome ssenarisi ilə təsdiqləndi. Backend işi həmin handoff GitHub-a göndərildikdən sonra başladı.

| Əmr | Nəticə |
|---|---|
| `mvnw.cmd -o -B -ntp verify` | 45 keçdi, 0 uğursuz, 0 buraxıldı. PostgreSQL Testcontainers və vahid testlər. |
| `npm test` | 10 keçdi, 0 uğursuz. |
| `npm run build` | TypeScript yoxlaması və Vite production build keçdi. |
| `npm run test:e2e -- --config playwright.mock.config.ts --workers=1` | 5 keçdi, 0 uğursuz, 0 buraxıldı. Ayrı fixture rejimi. |
| `npm run test:e2e -- e2e/quizhub.spec.ts --workers=1` | 2 keçdi, 0 uğursuz, 0 buraxıldı. Real Chrome, qonaq/resume/CSV və server taymeri. |
| `npm run test:e2e -- e2e/product-expansion.spec.ts --workers=1` | 3 keçdi, 0 uğursuz, 0 buraxıldı. Real Chrome, mobil reytinq və məşq, CSV/XLSX/PDF, sinif qiyməti və canlı reconnect. |

Mock və real Chrome yoxlamaları ayrı icra edildi. Real rejim lokal PostgreSQL və server API-si ilə işləyirdi. 4 paralel işçi ilə kataloq və sıralamaya 12 lokal sorğunun hamısı HTTP 200 qaytardı. Bu ölçüdə median 134,5 ms, maksimum 293 ms oldu.

## Qəbul meyarları

| ID | Status | Sübut və qalan hissə |
|---|---|---|
| V2-001 | DONE | Hər iki baza SHA-sı, təmiz iş qovluqları, v1 API və miqrasiyalar sənədləşdirilib. |
| V2-002 | DONE | Tələbə, müəllim və admin marşrutları ayrılıb. Qonaq axını və rol rədd cavabları yoxlanıb. |
| V2-003 | DONE | Tələbə qeydiyyatı, hesabla bağlı cəhd, tarixçə, giriş və cəhd tokeninin yenilənməsi yoxlanıb. |
| V2-004 | PARTIAL | Açıq dərc edilmiş kataloq, kateqoriya, dil, səviyyə, rejim və etiket filtrləri işləyir. Müddət və sual tipi filtrləri qalır. |
| V2-005 | DONE | Seçilmişlər və tamamlanmış cəhddən sonra bir hesab reytinqi serverdə yoxlanır. |
| V2-006 | PARTIAL | Müəllimə məxsus bank, sual reviziyası və müstəqil qaralama surəti yoxlanıb. Bank üzrə toplu idxal və köçürmə qalır. |
| V2-007 | DONE | Yeddi tip üçün validasiya və server hesablaması, əvvəlki dördvariantlı sual üzrə geriyə uyğunluq yoxlanıb. |
| V2-008 | DONE | Çəkilər, qismən esse xalı, boş cavab, keçid həddi və rəsmi statistikadan gözləyən qiymətin çıxarılması yoxlanıb. |
| V2-009 | PARTIAL | Tarix aralığı, parol, cəhd limiti, hovuz, icmal gecikməsi və dərc edilmiş parametrlər işləyir. Bütün sərhəd kombinasiyalarının testi qalır. |
| V2-010 | PARTIAL | Məşq, cavabın saxlanması, işarələmə, bərpa, rəy və server kilidi yoxlanıb. Mətn sahələri fokusdan çıxanda saxlanır. Debounce qalır. |
| V2-011 | PARTIAL | Real dövr göstəriciləri, tarixçə, kateqoriya, UTC aktivlik və məqsədlər işləyir. Sinif/tapşırıq filtrləri və hər viktorina üzrə şəxsi rekord qalır. |
| V2-012 | PARTIAL | Altı SQL metrikası, opt-in/opt-out, səhifələmə, minimum nümunə, sabit tie-break və öz mövqeyi işləyir. Tam tie-break və dövr sərhədləri matrisi qalır. |
| V2-013 | DONE | Paralel yekunlaşmada bir viktorina üzrə bir kredit, qonaq istisnası və moderasiya filtri yoxlanıb. |
| V2-014 | PARTIAL | UTC streak, günlük məqsəd və idempotent nailiyyətlər işləyir. Gün dəyişməsi və bütün nailiyyət hədləri üçün test matrisi qalır. |
| V2-015 | DONE | Dəvət rotasiyası, təsdiq, sinifdən çıxış, təkrar qoşulma və üzvlük izolyasiyası yoxlanıb. |
| V2-016 | DONE | Dərc edilmiş versiya və alıcılar sabitlənir. Paralel start, limit və şəxsi nəticə yoxlanıb. |
| V2-017 | PARTIAL | BEST/LATEST, EXCUSED, gecikmə, esse reviziyası, düzəliş tarixi, bildiriş və CSV işləyir. Sinif üzrə XLSX/PDF və ətraflı drill-down qalır. |
| V2-018 | DONE | PIN/QR, iştirakçı limiti, yalnız host idarəsi və iştirakçı tokeni ilə bərpa işləyir. |
| V2-019 | DONE | Server deadline, idempotent cavab, gec cavabın rəddi, reveal, next, finish və cancel keçidləri saxlanır. |
| V2-020 | DONE | İki Chrome iştirakçısı, yenidən qoşulma və saxlanılmış podium. Realtime üçün HTTP polling seçilib. |
| V2-021 | PARTIAL | Versiya, tarix, rejim, sinif/tapşırıq filtrləri və normallaşdırılmış müddət/xal hesabatı. Suallar üzrə variant paylanması və müqayisə ekranı qalır. |
| V2-022 | PARTIAL | CSV şablonu, önbaxış və atomik idxal, real müəllim XLSX/PDF və sinif CSV. Sinif üçün digər fayl formatları və bank idxalı qalır. |
| V2-023 | PARTIAL | PNG/JPEG yükləmə, müəllim və cəhd üzrə qorunan görüntü, istinad edilən şəkil üçün silmə rəddi. WebP və canlı oyun media görünüşü qalır. |
| V2-024 | PARTIAL | Razılıq bildirişi, üç məhdud hadisə tipi, müəllim timeline və 30 günlük saxlanma müddəti. Ehtimal edilən təkrar bağlantı və unusual timing siqnalları qalır. |
| V2-025 | PARTIAL | Tapşırıq, qiymət və nailiyyət dedupe, şəxsi inbox, oxundu və hamısını oxu işləyir. Canlı dəvət bildirişi qalır. |
| V2-026 | PARTIAL | Mövzu və PDF/DOCX təklifi, önbaxış, müəllim tətbiqi, deterministik provayder testi və HTTP 503. Real provayder yoxlaması açar tələb edir. Könüllü qiymət və analitika köməyi qalır. |
| V2-027 | PARTIAL | Ayrı admin rolu, şəxsi məlumatı məhdud baxış, şikayət və açıq viktorina moderasiyası. Hesab dayandırma və tam moderasiya brauzer ssenarisi qalır. |
| V2-028 | DONE | V1–V5 bazasının V13-ə yüksəldilməsi və aşağıdakı testlər ayrı mühitdə yoxlanıb. |
| V2-029 | DONE | Hər iki feature budağının mənbə və status commitləri GitHub-a göndərilir. Sahibin review mərhələsi qalır. |

## Lokal rejim

CSV idxalı üçün Commons CSV 1.14.1, XLSX ixracı üçün Apache POI 6.0.0, PDF ixracı və mətn çıxarışı üçün PDFBox 3.0.8 istifadə olunur. Könüllü AI konfiqurasiyası backend mühitində `AI_PROVIDER`, `AI_MODEL` və `AI_API_KEY` ilə verilir.

- Mock frontend üçün `npm ci` işlədin, PowerShell-də `$env:VITE_PRODUCT_V2_MOCK='true'` təyin edin və `npm run dev` başladın. Test fixture hesabları `student@quizhub.test` və `teacher@quizhub.test` ünvanlarından, fixture parolu `fixture-only-passphrase` dəyərindən istifadə edir.
- Real rejim üçün backend prosesində `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` və `JWT_SECRET` dəyərlərini mühitdən və ya Git-in izləmədiyi lokal `.env` faylından verin. `mvnw.cmd spring-boot:run` işlədin. Frontend-də `$env:VITE_PRODUCT_V2_MOCK='false'`, `$env:QUIZHUB_PROXY_TARGET='http://127.0.0.1:8080'` və `npm run dev` istifadə edin. Ayrı Compose bazası üçün `mvnw.cmd -DskipTests package` işlədin. `DB_PASSWORD` və `JWT_SECRET` dəyərlərini mühitdə təyin edib `docker compose -p quizhub-v2-local up --build -d` ilə başladın.
- Review üçün rollar və moderasiya, tarix sərhədləri, export məzmunu və real AI konfiqurasiyası yoxlanmalıdır. API açarsız işləyən rejim üçün xarici çağırış sayı sıfırdır.
- `main` budaqları baza commitlərində qaldı. Merge və production deploy edilmədi. Təxirə salınan təhlükəsizlik və infrastruktur məsələləri bu təhvilə daxil edilməyib.
