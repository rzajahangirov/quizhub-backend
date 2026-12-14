package com.quizapp.backend.demo;

import com.quizapp.backend.demo.DemoContent.Person;
import com.quizapp.backend.demo.DemoContent.Question;
import com.quizapp.backend.demo.DemoContent.Quiz;
import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.service.Achievements;
import com.quizapp.backend.service.AttemptService;
import com.quizapp.backend.service.AuthService;
import com.quizapp.backend.service.ClassAssignments;
import com.quizapp.backend.service.Classrooms;
import com.quizapp.backend.service.LearnerService;
import com.quizapp.backend.service.LiveSessions;
import com.quizapp.backend.service.ManualGradingService;
import com.quizapp.backend.service.MediaAssets;
import com.quizapp.backend.service.PlayService;
import com.quizapp.backend.service.ProductModeration;
import com.quizapp.backend.service.QuestionBanks;
import com.quizapp.backend.service.QuestionService;
import com.quizapp.backend.service.QuizService;
import com.quizapp.backend.service.QuizVersionService;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static com.quizapp.backend.demo.DemoContent.ESSAYS;
import static com.quizapp.backend.demo.DemoContent.QUIZZES;
import static com.quizapp.backend.demo.DemoContent.STUDENTS;
import static com.quizapp.backend.demo.DemoContent.TEACHER;

/**
 * Creates Azerbaijani demo data on startup when APP_DEMO_DATA_ENABLED=true: one teacher, three students, eight quizzes,
 * finished and unfinished attempts spread over past days, guest attempts, a classroom with assignments and essays,
 * a question bank, ratings, a report, a finished live quiz and a live lobby. All four accounts use APP_DEMO_DATA_PASSWORD.
 * <p>
 * Everything goes through the domain services, so scoring, ranked credits and notifications follow the normal rules.
 * The whole seed is one transaction: a failure leaves no partial data and the next start tries again. It does nothing
 * when any demo account already exists. Never enable it on production.
 */
@Component
@ConditionalOnProperty(name = "app.demo-data.enabled", havingValue = "true")
public class DemoDataInitializer implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);
    private static final List<String> PUBLIC_PLAYS = List.of("geo", "math", "info", "history", "lit");

    private final AuthService auth;
    private final LearnerService learners;
    private final QuizService quizzes;
    private final QuestionService questions;
    private final QuizVersionService versions;
    private final MediaAssets media;
    private final QuestionBanks banks;
    private final PlayService play;
    private final AttemptService attempts;
    private final Classrooms rooms;
    private final ClassAssignments assignments;
    private final ManualGradingService grading;
    private final LiveSessions live;
    private final ProductModeration moderation;
    private final Achievements achievements;
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final EntityManager entities;
    private final Clock clock;
    private final String password;

    public DemoDataInitializer(AuthService auth, LearnerService learners, QuizService quizzes, QuestionService questions,
                               QuizVersionService versions, MediaAssets media, QuestionBanks banks, PlayService play,
                               AttemptService attempts, Classrooms rooms, ClassAssignments assignments,
                               ManualGradingService grading, LiveSessions live, ProductModeration moderation,
                               Achievements achievements, JdbcClient jdbc, TransactionTemplate transactions,
                               EntityManager entities, Clock clock, @Value("${app.demo-data.password:}") String password) {
        this.auth = auth;
        this.learners = learners;
        this.quizzes = quizzes;
        this.questions = questions;
        this.versions = versions;
        this.media = media;
        this.banks = banks;
        this.play = play;
        this.attempts = attempts;
        this.rooms = rooms;
        this.assignments = assignments;
        this.grading = grading;
        this.live = live;
        this.moderation = moderation;
        this.achievements = achievements;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.entities = entities;
        this.clock = clock;
        this.password = password;
    }

    private record Authored(Quiz quiz, UUID id, String code, UUID versionId) {}

    @Override
    public void run(ApplicationArguments args) {
        int bytes = password == null ? 0 : password.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 12 || bytes > 72) {
            log.error("Demo data skipped: APP_DEMO_DATA_PASSWORD must be 12 to 72 UTF-8 bytes");
            return;
        }
        if (alreadyPresent()) {
            log.info("Demo data already present; nothing to create");
            return;
        }
        try {
            transactions.executeWithoutResult(status -> seed());
            log.info("Demo data created: teacher {}, students {}", TEACHER.email(),
                    STUDENTS.stream().map(Person::email).toList());
        } catch (RuntimeException failure) {
            log.error("Demo data could not be created; the transaction was rolled back", failure);
        }
    }

    private boolean alreadyPresent() {
        List<String> emails = new ArrayList<>(STUDENTS.stream().map(Person::email).toList());
        emails.add(TEACHER.email());
        return jdbc.sql("select count(*) from users where lower(email) in (:emails)").param("emails", emails)
                .query(Long.class).single() > 0;
    }

    private void seed() {
        UUID teacher = step(() -> auth.register(new RegisterRequestDto(TEACHER.name(), TEACHER.email(), password)).id());
        Map<String, UUID> students = new LinkedHashMap<>();
        for (Person student : STUDENTS) {
            UUID id = step(() -> learners.register(new RegisterRequestDto(student.name(), student.email(), password)).id());
            step(() -> learners.update(id, new LearnerDtos.Profile(student.alias(), true, LearnerDtos.Goal.QUIZZES, 2)));
            students.put(student.key(), id);
        }

        Map<String, Authored> authored = new LinkedHashMap<>();
        for (Quiz quiz : QUIZZES) authored.put(quiz.key(), author(teacher, quiz));
        questionBank(teacher, authored.get("geo").quiz());

        Map<String, List<UUID>> finished = new LinkedHashMap<>();
        for (Person student : STUDENTS) {
            List<UUID> own = new ArrayList<>();
            for (String key : PUBLIC_PLAYS) {
                Authored quiz = authored.get(key);
                var started = step(() -> play.startStudent(quiz.code(), students.get(student.key()), null));
                own.add(answer(quiz.quiz(), started.attemptId(), started.questions(), student.skill(), student.key() + key, true, null, null));
            }
            finished.put(student.key(), own);
        }
        Authored geo = authored.get("geo");
        var retry = step(() -> play.startStudent(geo.code(), students.get("leyla"), null));
        finished.get("leyla").add(answer(geo.quiz(), retry.attemptId(), retry.questions(), .95, "leyla-retry", true, null, null));
        Authored chem = authored.get("chem");
        var unfinished = step(() -> play.startStudent(chem.code(), students.get("kamran"), null));
        answer(chem.quiz(), unfinished.attemptId(), unfinished.questions(), .9, "kamran-chem", false, 2, null);
        for (var guest : List.of(Map.entry("Aydın", .8), Map.entry("Günay", .6), Map.entry("Fərid", .4))) {
            var started = step(() -> play.start(chem.code(), guest.getKey()));
            answer(chem.quiz(), started.attemptId(), started.questions(), guest.getValue(), "guest" + guest.getKey(), true, null, null);
        }

        for (int index = 0; index < STUDENTS.size(); index++) {
            UUID student = students.get(STUDENTS.get(index).key());
            for (String key : List.of("geo", "math", "history")) {
                int rating = 5 - ((index + key.length()) % 3);
                step(() -> learners.rate(student, authored.get(key).id(), new LearnerDtos.Rating(rating)));
            }
        }
        for (String key : List.of("lit", "info")) act(() -> learners.bookmark(students.get("kamran"), authored.get(key).id(), true));
        act(() -> moderation.report(students.get("leyla"), authored.get("history").id(),
                new ProductModeration.Report(ProductModeration.ReportReason.MISLEADING)));

        UUID room = classroom(teacher, students, authored);
        liveQuizzes(teacher, room, authored);
        backdate(finished);
        for (UUID student : students.values()) step(() -> achievements.list(student));
    }

    private Authored author(UUID teacher, Quiz quiz) {
        var created = step(() -> quizzes.create(teacher, new QuizDtos.CreateQuiz(quiz.title(), null, quiz.category())));
        var patch = new QuizDtos.PatchDraft();
        patch.setRevision(created.draft().revision());
        patch.setDescription(quiz.description());
        patch.setLanguage("AZ");
        var settings = quiz.settings();
        patch.setVisibility(settings.visibility());
        patch.setMode(settings.mode());
        patch.setDifficulty(settings.difficulty());
        patch.setReviewPolicy(settings.review());
        if (settings.ranked() != null) patch.setRankedEnabled(settings.ranked());
        if (settings.ratings() != null) patch.setRatingsEnabled(settings.ratings());
        if (settings.practiceFeedback() != null) patch.setPracticeFeedback(settings.practiceFeedback());
        if (settings.timeLimitSec() != null) patch.setTimeLimitSec(settings.timeLimitSec());
        if (settings.passingPercent() != null) patch.setPassingPercent(settings.passingPercent());
        if (settings.tags() != null) patch.setTags(settings.tags());
        int revision = step(() -> quizzes.patch(teacher, created.id(), patch)).revision();
        for (int index = 0; index < quiz.questions().size(); index++) {
            Question question = quiz.questions().get(index);
            UUID mediaId = question.image() ? step(() -> media.upload(teacher, flagImage())).id() : null;
            QuizDtos.QuestionInput input = input(question, index, revision, mediaId);
            revision = step(() -> questions.create(teacher, created.id(), input)).revision();
        }
        if (quiz.draft()) return new Authored(quiz, created.id(), null, null);
        int finalRevision = revision;
        var published = step(() -> versions.publish(teacher, created.id(), finalRevision));
        return new Authored(quiz, created.id(), published.code(), published.versionId());
    }

    /** The first listed option is correct; options rotate so the key is not always "A". */
    private static List<QuizDtos.OptionInput> rotated(List<String> options, int index) {
        return IntStream.range(0, options.size()).mapToObj(i -> (i + index % options.size()) % options.size())
                .map(i -> new QuizDtos.OptionInput(options.get(i), i == 0)).toList();
    }

    private static QuizDtos.QuestionInput input(Question question, int index, int revision, UUID mediaId) {
        if (question.kind() == DemoContent.Kind.CLASSIC) {
            return new QuizDtos.QuestionInput(question.text(), null, rotated(question.options(), index), revision);
        }
        return QuizDtos.QuestionInput.from(typed(question, index, mediaId, null), revision);
    }

    private static TypedQuestion typed(Question question, int index, UUID mediaId, QuizPolicy.Difficulty difficulty) {
        TypedQuestion.Type type = question.type() == null ? TypedQuestion.Type.SINGLE_CHOICE : question.type();
        List<QuizDtos.OptionInput> options = switch (type) {
            case SINGLE_CHOICE -> rotated(question.options(), index);
            case MULTIPLE_CHOICE -> question.options().stream()
                    .map(text -> new QuizDtos.OptionInput(text, question.correct().contains(text))).toList();
            case TRUE_FALSE -> List.of(new QuizDtos.OptionInput("Doğru", question.answer()),
                    new QuizDtos.OptionInput("Yanlış", !question.answer()));
            default -> null;
        };
        Boolean caseSensitive = type == TypedQuestion.Type.SHORT_ANSWER ? Boolean.FALSE : null;
        return new TypedQuestion(type, question.text(), question.points(), difficulty, question.explanation(), options,
                question.accepted(), caseSensitive, question.target(), question.tolerance(), null, question.pairs(),
                question.rubric(), null, mediaId);
    }

    private void questionBank(UUID teacher, Quiz geography) {
        var bank = step(() -> banks.create(teacher, new QuestionBanks.Input("Coğrafiya sual bankı", "Gələcək testlər üçün suallar", null)));
        for (int index = 0; index < 4; index++) {
            Question question = geography.questions().get(index);
            TypedQuestion item = typed(question, index, null, QuizPolicy.Difficulty.EASY);
            step(() -> banks.add(teacher, bank.id(), item));
        }
    }

    /** Answers in order; a seeded random decides which answers are right, so every run produces the same data. */
    private UUID answer(Quiz quiz, UUID attemptId, List<AttemptDtos.Question> shown, double skill, String seed,
                        boolean submit, Integer answerCount, String essay) {
        Random random = new Random(seed.hashCode());
        List<AttemptDtos.Question> answered = answerCount == null ? shown : shown.subList(0, answerCount);
        for (AttemptDtos.Question question : answered) {
            Question key = quiz.question(question.text());
            boolean right = random.nextDouble() < skill;
            if (key.kind() == DemoContent.Kind.CLASSIC) {
                UUID option = choice(question, key, right, random);
                step(() -> attempts.save(attemptId, attemptId, question.id(), option));
            } else {
                TypedQuestion.Answer value = typedAnswer(question, key, right, random, essay);
                step(() -> attempts.save(attemptId, attemptId, question.id(), value));
            }
        }
        if (submit) step(() -> attempts.submit(attemptId, attemptId));
        return attemptId;
    }

    private static UUID option(AttemptDtos.Question question, String text) {
        return question.options().stream().filter(option -> option.text().equals(text)).findFirst()
                .map(AttemptDtos.Choice::id).orElseThrow(() -> new IllegalStateException("Missing option " + text));
    }

    private static UUID choice(AttemptDtos.Question question, Question key, boolean right, Random random) {
        String correct = key.options().getFirst();
        if (right) return option(question, correct);
        var wrong = question.options().stream().filter(option -> !option.text().equals(correct)).toList();
        return wrong.get(random.nextInt(wrong.size())).id();
    }

    private static TypedQuestion.Answer typedAnswer(AttemptDtos.Question question, Question key, boolean right, Random random,
                                                    String essay) {
        TypedQuestion.Type type = key.type();
        return switch (type) {
            case SINGLE_CHOICE -> new TypedQuestion.Answer(type, choice(question, key, right, random), null, null, null, null);
            case TRUE_FALSE -> new TypedQuestion.Answer(type, option(question, right == key.answer() ? "Doğru" : "Yanlış"),
                    null, null, null, null);
            case MULTIPLE_CHOICE -> {
                List<String> picked = right ? key.correct() : List.of(key.correct().getFirst(),
                        key.options().stream().filter(text -> !key.correct().contains(text)).findFirst().orElseThrow());
                yield new TypedQuestion.Answer(type, null, picked.stream().map(text -> option(question, text)).toList(), null, null, null);
            }
            case NUMERIC -> new TypedQuestion.Answer(type, null, null, null,
                    right ? key.target() : key.target().add(BigDecimal.valueOf(3)), null);
            case SHORT_ANSWER -> new TypedQuestion.Answer(type, null, null, right ? key.accepted().getFirst() : "Divan", null, null);
            case MATCHING -> new TypedQuestion.Answer(type, null, null, null, null, matching(question, key, right));
            case ESSAY -> new TypedQuestion.Answer(type, null, null, essay == null ? "Qısa cavab." : essay, null, null);
        };
    }

    private static Map<UUID, UUID> matching(AttemptDtos.Question question, Question key, boolean right) {
        List<UUID> lefts = new ArrayList<>();
        List<UUID> targets = new ArrayList<>();
        for (TypedQuestion.Pair pair : key.pairs()) {
            lefts.add(question.left().stream().filter(item -> item.text().equals(pair.left())).findFirst().orElseThrow().id());
            targets.add(question.right().stream().filter(item -> item.text().equals(pair.right())).findFirst().orElseThrow().id());
        }
        Map<UUID, UUID> pairs = new LinkedHashMap<>();
        for (int i = 0; i < lefts.size(); i++) pairs.put(lefts.get(i), targets.get(right ? i : (i + 1) % targets.size()));
        return pairs;
    }

    private UUID classroom(UUID teacher, Map<String, UUID> students, Map<String, Authored> authored) {
        var room = step(() -> rooms.create(teacher, new Classrooms.Input("10-A sinfi", "Coğrafiya və ekologiya dərsləri", Classrooms.Join.OPEN)));
        for (UUID student : students.values()) step(() -> rooms.join(student, new Classrooms.Invitation(room.inviteCode())));
        Instant due = clock.instant().plus(Duration.ofDays(3));
        Authored math = authored.get("math");
        var mathTask = step(() -> assignments.create(teacher, room.id(), new ClassAssignments.Input("Kəsrlər: ev tapşırığı",
                "Testi bir dəfə işləyin.", math.versionId(), null, due, null, 2, ClassAssignments.Policy.BEST)));
        step(() -> assignments.state(teacher, mathTask.id(), ClassAssignments.Status.PUBLISHED));
        Authored essay = authored.get("essay");
        var essayTask = step(() -> assignments.create(teacher, room.id(), new ClassAssignments.Input("Xəzər esse tapşırığı",
                "Esse 5–8 cümlə olsun.", essay.versionId(), null, due, null, 1, ClassAssignments.Policy.LATEST)));
        step(() -> assignments.state(teacher, essayTask.id(), ClassAssignments.Status.PUBLISHED));
        for (Person student : STUDENTS) {
            var started = step(() -> assignments.start(students.get(student.key()), mathTask.id()));
            answer(math.quiz(), started.attemptId(), started.questions(), student.skill(), student.key() + "task", true, null, null);
        }
        for (int index = 0; index < STUDENTS.size(); index++) {
            Person student = STUDENTS.get(index);
            var started = step(() -> assignments.start(students.get(student.key()), essayTask.id()));
            answer(essay.quiz(), started.attemptId(), started.questions(), student.skill(), student.key() + "essay", true, null,
                    ESSAYS.get(index));
        }
        // Two essays are graded and one stays pending, so the teacher's grading queue has work in it.
        var pending = step(() -> grading.list(teacher, "PENDING", 0, 50)).getContent();
        List<String> feedback = List.of("Çox yaxşı, həll yolları konkretdir.", "Yaxşı, səbəbləri daha ətraflı yazın.");
        List<Integer> points = List.of(9, 7);
        for (int index = 0; index < Math.min(2, pending.size()); index++) {
            var item = pending.get(index);
            var input = new ManualGradingService.GradeInput(item.revision(), BigDecimal.valueOf(points.get(index)),
                    feedback.get(index), "İlk qiymət");
            act(() -> grading.apply(teacher, item.id(), input));
        }
        return room.id();
    }

    private void liveQuizzes(UUID teacher, UUID room, Map<String, Authored> authored) {
        Authored geo = authored.get("geo");
        var session = step(() -> live.create(teacher, new LiveSessions.Create(geo.versionId(), 30, 20, true)));
        record Player(LiveSessions.Joined joined, double skill, Random random) {}
        List<Player> players = new ArrayList<>();
        for (Person student : STUDENTS) {
            var joined = step(() -> live.join(session.pin(), new LiveSessions.Join(student.alias()), null));
            players.add(new Player(joined, student.skill(), new Random(("live" + student.key()).hashCode())));
        }
        UUID id = session.id();
        var snapshot = step(() -> live.host(teacher, id));
        long startSequence = snapshot.sequence();
        snapshot = step(() -> live.command(teacher, id, LiveSessions.Action.START, null, startSequence));
        while (true) {
            UUID round = snapshot.roundId();
            for (Player player : players) {
                var view = step(() -> live.participant(id, player.joined().participantToken(), false));
                Question key = geo.quiz().question(view.question().text());
                boolean right = player.random().nextDouble() < player.skill();
                TypedQuestion.Answer value = key.kind() == DemoContent.Kind.CLASSIC
                        ? new TypedQuestion.Answer(TypedQuestion.Type.SINGLE_CHOICE, choice(view.question(), key, right, player.random()),
                                null, null, null, null)
                        : typedAnswer(view.question(), key, right, player.random(), null);
                act(() -> live.answer(id, round, player.joined().participantToken(), value));
            }
            // The server closes a round itself once everyone has answered.
            snapshot = step(() -> live.host(teacher, id));
            if (snapshot.state() == LiveSessions.State.QUESTION_OPEN) {
                long sequence = snapshot.sequence();
                snapshot = step(() -> live.command(teacher, id, LiveSessions.Action.CLOSE, round, sequence));
            }
            long revealSequence = snapshot.sequence();
            snapshot = step(() -> live.command(teacher, id, LiveSessions.Action.REVEAL, round, revealSequence));
            if (snapshot.lastRound()) break;
            long nextSequence = snapshot.sequence();
            snapshot = step(() -> live.command(teacher, id, LiveSessions.Action.NEXT, null, nextSequence));
        }
        long finishSequence = snapshot.sequence();
        step(() -> live.command(teacher, id, LiveSessions.Action.FINISH, null, finishSequence));

        var lobby = step(() -> live.create(teacher, new LiveSessions.Create(authored.get("info").versionId(), 20, 30, true)));
        step(() -> live.invite(teacher, lobby.id(), new LiveSessions.Invite(room)));
    }

    /** Moves finished public attempts into the past so streaks, history and trend charts have something to show. */
    private void backdate(Map<String, List<UUID>> finished) {
        for (Person student : STUDENTS) {
            List<UUID> own = finished.get(student.key());
            for (int index = 0; index < own.size(); index++) {
                int days = student.days().get(index % student.days().size());
                if (days == 0) continue;
                UUID attempt = own.get(index);
                jdbc.sql("""
                        update attempts set started_at = started_at - make_interval(days => :days),
                            finished_at = finished_at - make_interval(days => :days), expires_at = expires_at - make_interval(days => :days)
                        where id = :id""").param("days", days).param("id", attempt).update();
                jdbc.sql("""
                        update attempt_answers set answered_at = answered_at - make_interval(days => :days),
                            first_answered_at = first_answered_at - make_interval(days => :days)
                        where attempt_id = :id""").param("days", days).param("id", attempt).update();
                jdbc.sql("update ranked_credits set finished_at = finished_at - make_interval(days => :days) where attempt_id = :id")
                        .param("days", days).param("id", attempt).update();
            }
        }
        entities.clear();
    }

    /** Each step behaves like a separate request: pending JPA writes reach SQL readers and no stale entity survives. */
    private <T> T step(Supplier<T> action) {
        T result = action.get();
        entities.flush();
        entities.clear();
        return result;
    }

    private void act(Runnable action) {
        step(() -> {
            action.run();
            return null;
        });
    }

    /** A 240×120 PNG with three horizontal stripes in the Azerbaijani flag colors. */
    private static MultipartFile flagImage() {
        var image = new BufferedImage(240, 120, BufferedImage.TYPE_INT_RGB);
        int[] colors = {0x00B5E2, 0xEF3340, 0x509E2F};
        for (int y = 0; y < 120; y++) {
            for (int x = 0; x < 240; x++) image.setRGB(x, y, colors[y / 40]);
        }
        var bytes = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", bytes);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return new InMemoryFile("bayraq.png", "image/png", bytes.toByteArray());
    }

    private record InMemoryFile(String filename, String type, byte[] content) implements MultipartFile {
        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return filename; }
        @Override public String getContentType() { return type; }
        @Override public boolean isEmpty() { return content.length == 0; }
        @Override public long getSize() { return content.length; }
        @Override public byte[] getBytes() { return content.clone(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(content); }
        @Override public void transferTo(File destination) throws IOException { Files.write(destination.toPath(), content); }
    }
}
