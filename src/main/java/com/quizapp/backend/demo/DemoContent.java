package com.quizapp.backend.demo;

import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;

import java.math.BigDecimal;
import java.util.List;

import static com.quizapp.backend.dtos.product.QuizPolicy.Difficulty.EASY;
import static com.quizapp.backend.dtos.product.QuizPolicy.Difficulty.HARD;
import static com.quizapp.backend.dtos.product.QuizPolicy.Difficulty.MEDIUM;
import static com.quizapp.backend.dtos.product.QuizPolicy.Mode.ASSESSMENT;
import static com.quizapp.backend.dtos.product.QuizPolicy.Mode.PRACTICE;
import static com.quizapp.backend.dtos.product.QuizPolicy.Review.IMMEDIATE;
import static com.quizapp.backend.dtos.product.QuizPolicy.Review.NEVER;
import static com.quizapp.backend.dtos.product.QuizPolicy.Visibility.CLASSROOM;
import static com.quizapp.backend.dtos.product.QuizPolicy.Visibility.PUBLIC;
import static com.quizapp.backend.dtos.product.QuizPolicy.Visibility.UNLISTED;

/** Azerbaijani sample content: one teacher, three students and the quizzes they use. */
final class DemoContent {
    private DemoContent() {}

    /** Skill is the chance of a correct answer; days move finished public attempts into the past for streaks and charts. */
    record Person(String key, String name, String email, String alias, double skill, List<Integer> days) {}

    enum Kind { CLASSIC, TYPED }

    record Question(Kind kind, TypedQuestion.Type type, String text, int points, List<String> options, List<String> correct,
                    Boolean answer, BigDecimal target, BigDecimal tolerance, List<String> accepted,
                    List<TypedQuestion.Pair> pairs, String rubric, String explanation, boolean image) {

        /** Legacy four-option question; the first option is the correct one. */
        static Question classic(String text, String... options) {
            return new Question(Kind.CLASSIC, null, text, 1, List.of(options), List.of(), null, null, null, null, null, null, null, false);
        }

        static Question single(String text, int points, String explanation, boolean image, String... options) {
            return typed(TypedQuestion.Type.SINGLE_CHOICE, text, points, List.of(options), List.of(), null, null, null, null, null, null, explanation, image);
        }

        static Question multiple(String text, int points, List<String> options, List<String> correct) {
            return typed(TypedQuestion.Type.MULTIPLE_CHOICE, text, points, options, correct, null, null, null, null, null, null, null, false);
        }

        static Question trueFalse(String text, boolean answer) {
            return typed(TypedQuestion.Type.TRUE_FALSE, text, 1, List.of(), List.of(), answer, null, null, null, null, null, null, false);
        }

        static Question numeric(String text, int points, String target, String tolerance) {
            return typed(TypedQuestion.Type.NUMERIC, text, points, List.of(), List.of(), null, new BigDecimal(target),
                    new BigDecimal(tolerance), null, null, null, null, false);
        }

        static Question shortAnswer(String text, List<String> accepted, String explanation) {
            return typed(TypedQuestion.Type.SHORT_ANSWER, text, 1, List.of(), List.of(), null, null, null, accepted, null, null, explanation, false);
        }

        static Question matching(String text, int points, TypedQuestion.Pair... pairs) {
            return typed(TypedQuestion.Type.MATCHING, text, points, List.of(), List.of(), null, null, null, null, List.of(pairs), null, null, false);
        }

        static Question essay(String text, int points, String rubric) {
            return typed(TypedQuestion.Type.ESSAY, text, points, List.of(), List.of(), null, null, null, null, null, rubric, null, false);
        }

        private static Question typed(TypedQuestion.Type type, String text, int points, List<String> options, List<String> correct,
                                      Boolean answer, BigDecimal target, BigDecimal tolerance, List<String> accepted,
                                      List<TypedQuestion.Pair> pairs, String rubric, String explanation, boolean image) {
            return new Question(Kind.TYPED, type, text, points, options, correct, answer, target, tolerance, accepted, pairs,
                    rubric, explanation, image);
        }
    }

    record Settings(QuizPolicy.Visibility visibility, QuizPolicy.Mode mode, QuizPolicy.Difficulty difficulty,
                    QuizPolicy.Review review, Boolean ranked, Boolean ratings, Boolean practiceFeedback,
                    Integer timeLimitSec, BigDecimal passingPercent, List<String> tags) {}

    record Quiz(String key, String title, String category, String description, Settings settings, boolean draft,
                List<Question> questions) {
        Question question(String text) {
            return questions.stream().filter(item -> item.text().equals(text)).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Unknown demo question: " + text));
        }
    }

    static final Person TEACHER = new Person("aysel", "Aysel Məmmədova", "aysel.mammadova@demo.test", null, 0, List.of());

    static final List<Person> STUDENTS = List.of(
            new Person("kamran", "Kamran Quliyev", "kamran.quliyev@demo.test", "Kamran", .82, List.of(0, 1, 2, 3, 4)),
            new Person("nigar", "Nigar Həsənova", "nigar.hasanova@demo.test", "NigarStar", .95, List.of(1, 3, 6, 9, 12)),
            new Person("leyla", "Leyla İsmayılova", "leyla.ismayilova@demo.test", "Leyla", .74, List.of(0, 1, 2, 10, 15)));

    static final List<String> ESSAYS = List.of(
            "Xəzərin əsas problemləri neft çirklənməsi, səviyyənin enməsi və balıq ehtiyatlarının azalmasıdır. Səbəblər sənaye "
                    + "tullantıları və brakonyerlikdir. Həll üçün təmizləyici qurğular və ciddi nəzarət lazımdır.",
            "Dənizə axıdılan çirkab suları ən böyük təhlükədir. Çaylar vasitəsilə gələn tullantılar da artır. Mən hesab edirəm ki, "
                    + "ölkələr birgə monitorinq aparmalıdır.",
            "Xəzər dənizində plastik tullantılar çoxdur. Sahildə təmizlik aksiyaları keçirmək olar.");

    static final List<Quiz> QUIZZES = List.of(
            new Quiz("geo", "Azərbaycan coğrafiyası", "Coğrafiya", "Çaylar, dağlar və şəhərlər haqqında qısa test.",
                    new Settings(PUBLIC, ASSESSMENT, EASY, NEVER, true, true, null, null, null, List.of("coğrafiya", "azərbaycan")), false,
                    List.of(Question.classic("Azərbaycanın paytaxtı hansı şəhərdir?", "Bakı", "Gəncə", "Sumqayıt", "Şəki"),
                            Question.classic("Azərbaycanın ən uzun çayı hansıdır?", "Kür", "Araz", "Samur", "Qanıx"),
                            Question.classic("Bazardüzü zirvəsi hansı dağ sistemindədir?", "Böyük Qafqaz", "Kiçik Qafqaz", "Talış dağları", "Zəngəzur"),
                            Question.classic("Göygöl milli parkı hansı şəhərə yaxındır?", "Gəncə", "Lənkəran", "Quba", "Naxçıvan"),
                            Question.classic("Xəzər dənizi Azərbaycanın hansı tərəfindədir?", "Şərq", "Qərb", "Şimal", "Cənub"),
                            Question.single("Şəkildəki zolaqlar hansı ölkənin bayrağının rənglərini göstərir?", 1, null, true,
                                    "Azərbaycan", "Türkiyə", "Gürcüstan", "Özbəkistan"))),
            new Quiz("math", "Riyaziyyat: kəsrlər və faizlər", "Riyaziyyat", "Kəsrlər, faizlər və onluq kəsrlər üzrə 6 sual. Vaxt: 10 dəqiqə.",
                    new Settings(PUBLIC, ASSESSMENT, MEDIUM, NEVER, true, true, null, 600, new BigDecimal("60"), List.of("riyaziyyat", "kəsrlər")), false,
                    List.of(Question.single("Bir bütünün 3/4 hissəsi neçə faizdir?", 1, null, false, "75%", "34%", "43%", "80%"),
                            Question.multiple("Hansı kəsrlər 1/2-yə bərabərdir?", 2, List.of("2/4", "3/6", "2/3", "4/10"), List.of("2/4", "3/6")),
                            Question.numeric("120-nin 25%-i neçədir?", 2, "30", "0"),
                            Question.trueFalse("0,5 və 1/2 eyni ədəddir.", true),
                            Question.numeric("2/5 kəsrini onluq kəsr kimi yazın.", 1, "0.4", "0.001"),
                            Question.single("Hansı kəsr ən böyükdür?", 1, null, false, "3/4", "2/3", "5/8", "7/12"))),
            new Quiz("lit", "Ədəbiyyat: Nizami Gəncəvi", "Ədəbiyyat", "Məşq rejimi: hər cavabdan sonra izahı görürsən.",
                    new Settings(PUBLIC, PRACTICE, EASY, IMMEDIATE, null, true, true, null, null, List.of("ədəbiyyat", "nizami")), false,
                    List.of(Question.shortAnswer("Nizami Gəncəvinin beş poemadan ibarət əsəri necə adlanır?", List.of("Xəmsə", "Xamsa"),
                                    "\"Xəmsə\" ərəbcə \"beşlik\" deməkdir."),
                            Question.matching("Poemaları mövzuları ilə uyğunlaşdırın.", 3,
                                    new TypedQuestion.Pair("Leyli və Məcnun", "Məhəbbət"),
                                    new TypedQuestion.Pair("İskəndərnamə", "Müdrik hökmdar"),
                                    new TypedQuestion.Pair("Yeddi gözəl", "Bəhram Gur")),
                            Question.single("Nizami Gəncəvi hansı əsrdə yaşamışdır?", 1, "Şair təxminən 1141–1209-cu illərdə yaşamışdır.", false,
                                    "XII əsr", "X əsr", "XV əsr", "XVIII əsr"),
                            Question.trueFalse("\"Sirlər xəzinəsi\" Xəmsənin ilk poemasıdır.", true),
                            Question.multiple("Hansı əsərlər Xəmsəyə daxildir?", 2,
                                    List.of("Xosrov və Şirin", "Yeddi gözəl", "Kitabi-Dədə Qorqud", "Koroğlu"), List.of("Xosrov və Şirin", "Yeddi gözəl")))),
            new Quiz("info", "İnformatika əsasları", "İnformatika", "Kompüter və internetin əsas anlayışları. Vaxt: 5 dəqiqə.",
                    new Settings(PUBLIC, ASSESSMENT, HARD, NEVER, true, true, null, 300, null, List.of("informatika")), false,
                    List.of(Question.classic("Bir baytda neçə bit var?", "8", "4", "16", "32"),
                            Question.classic("HTML nə üçün istifadə olunur?", "Veb səhifənin strukturu", "Verilənlər bazası", "Əməliyyat sistemi", "Şəbəkə kabeli"),
                            Question.classic("Hansı ədəd ikilik say sistemində yazılıb?", "1011", "1021", "1210", "2101"),
                            Question.classic("CPU nəyin qısaltmasıdır?", "Central Processing Unit", "Computer Personal Unit", "Central Program Utility", "Core Power Unit"),
                            Question.classic("Hansı proqramlaşdırma dili deyil?", "HTTP", "Python", "Java", "C++"))),
            new Quiz("essay", "Xəzər dənizinin ekologiyası", "Ekologiya", "Sinif tapşırığı: iki qısa sual və bir esse.",
                    new Settings(CLASSROOM, ASSESSMENT, MEDIUM, IMMEDIATE, null, null, null, null, null, List.of("ekologiya")), false,
                    List.of(Question.classic("Xəzər dənizi hansı növ su hövzəsidir?", "Göl", "Okean", "Körfəz", "Çay"),
                            Question.classic("Xəzərə tökülən ən böyük çay hansıdır?", "Volqa", "Kür", "Ural", "Terek"),
                            Question.essay("Xəzər dənizinin ekoloji problemlərini və həll yollarını izah edin.", 10,
                                    "Problemləri adlandırır (4), səbəbləri izah edir (3), real həll təklif edir (3)."))),
            new Quiz("physics", "Fizika: hərəkət və qüvvə", "Fizika", "Hazırlanan qaralama.",
                    new Settings(UNLISTED, ASSESSMENT, MEDIUM, IMMEDIATE, null, null, null, null, null, null), true,
                    List.of(Question.classic("Sürətin BS vahidi hansıdır?", "m/s", "km", "N", "kq"),
                            Question.classic("Qüvvə hansı cihazla ölçülür?", "Dinamometr", "Termometr", "Barometr", "Ampermetr"))),
            new Quiz("history", "Tarix: Azərbaycan Xalq Cümhuriyyəti", "Tarix", "1918–1920-ci illər haqqında 5 sual.",
                    new Settings(PUBLIC, ASSESSMENT, MEDIUM, NEVER, true, true, null, null, null, List.of("tarix", "axc")), false,
                    List.of(Question.classic("Azərbaycan Xalq Cümhuriyyəti hansı ildə elan edilmişdir?", "1918", "1920", "1991", "1905"),
                            Question.classic("AXC-nin ilk paytaxtı hansı şəhər olub?", "Gəncə", "Bakı", "Şuşa", "Naxçıvan"),
                            Question.classic("İstiqlal Bəyannaməsi hansı gün qəbul edilib?", "28 may", "18 oktyabr", "20 yanvar", "15 iyun"),
                            Question.classic("Məhəmməd Əmin Rəsulzadə hansı qurumun sədri olub?", "Milli Şura", "Nazirlər Şurası", "Hərbi nazirlik", "Bakı Duması"),
                            Question.classic("AXC dövründə hansı universitet təsis edilib?", "Bakı Dövlət Universiteti", "ADA Universiteti", "Xəzər Universiteti",
                                    "Bakı Ali Neft Məktəbi"))),
            new Quiz("chem", "Kimya: maddələr və elementlər", "Kimya", "Yalnız kodla qoşulmaq olar. Cavab icmalı dərhal açılır.",
                    new Settings(UNLISTED, ASSESSMENT, EASY, IMMEDIATE, null, null, null, null, null, List.of("kimya")), false,
                    List.of(Question.classic("Suyun kimyəvi formulu hansıdır?", "H2O", "CO2", "O2", "NaCl"),
                            Question.classic("Hansı element nəcib qazdır?", "Neon", "Natrium", "Kalium", "Kalsium"),
                            Question.classic("Dövri sistemdə birinci element hansıdır?", "Hidrogen", "Helium", "Litium", "Oksigen"),
                            Question.classic("Xörək duzunun kimyəvi adı nədir?", "Natrium xlorid", "Kalium nitrat", "Kalsium karbonat", "Maqnezium oksid"),
                            Question.classic("pH dəyəri 7 olan məhlul necə adlanır?", "Neytral", "Turş", "Qələvi", "Duzlu"))));
}
