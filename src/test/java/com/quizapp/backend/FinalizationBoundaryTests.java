package com.quizapp.backend;

import com.quizapp.backend.dtos.attempt.AttemptDtos;
import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.product.LearnerDtos;
import com.quizapp.backend.dtos.product.QuizPolicy;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.entity.Quiz;
import com.quizapp.backend.entity.QuizVersion;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.repository.CatalogReader;
import com.quizapp.backend.repository.LearnerRepository;
import com.quizapp.backend.repository.LearningReader;
import com.quizapp.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Deterministic boundary coverage for product expansion finalization: quiz settings windows (V2-009),
 * global ranking periods, ties and samples (V2-012), UTC streaks and badge thresholds (V2-014) and
 * advisory integrity signals (V2-024). Time-dependent rules run against fixed instants instead of sleeps.
 */
@SpringBootTest
class FinalizationBoundaryTests extends PostgresTestSupport {
    private static final List<QuizDtos.OptionInput> OPTIONS = List.of(new QuizDtos.OptionInput("A", true),
            new QuizDtos.OptionInput("B", false), new QuizDtos.OptionInput("C", false), new QuizDtos.OptionInput("D", false));

    @Autowired AuthService auth;
    @Autowired LearnerRepository profiles;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired PlayService play;
    @Autowired AttemptService attempts;
    @Autowired AttemptRepository attemptRows;
    @Autowired QuizDraftAccess access;
    @Autowired ProductQuizRules rules;
    @Autowired LearningReader learning;
    @Autowired CatalogReader catalog;
    @Autowired Achievements achievements;
    @Autowired PasswordEncoder passwords;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private record Published(UUID quizId, UUID versionId, String code) {}

    // V2-012: rolling windows start exactly asOf minus N days, THIS_MONTH at 00:00 UTC on day one, and
    // credits finished after asOf never leak into any period.
    @Test
    void rankingPeriodsIncludeExactUtcBoundariesAndIgnoreLaterCredits() {
        var set = quizSet(7);
        Instant asOf = Instant.parse("2031-03-15T12:00:00Z");
        UUID learner = student(true);
        List<Instant> finishes = Stream.of("2031-03-08T12:00:00Z", "2031-03-08T11:59:59.999999Z",
                "2031-03-01T00:00:00Z", "2031-02-28T23:59:59.999999Z", "2031-02-13T12:00:00Z",
                "2031-02-13T11:59:59.999999Z", "2031-03-15T12:00:00.000001Z").map(Instant::parse).toList();
        for (int i = 0; i < finishes.size(); i++) {
            credit(learner, set.get(i), finishes.get(i), 10, 10, 5, 5);
        }
        var ranks = new Scoreboards(jdbc, Clock.fixed(asOf, ZoneOffset.UTC));
        assertThat(ownQuizzes(ranks, learner, Scoreboards.Period.LAST_7_DAYS)).isEqualTo(1);
        assertThat(ownQuizzes(ranks, learner, Scoreboards.Period.THIS_MONTH)).isEqualTo(3);
        assertThat(ownQuizzes(ranks, learner, Scoreboards.Period.LAST_30_DAYS)).isEqualTo(5);
        assertThat(ownQuizzes(ranks, learner, Scoreboards.Period.ALL_TIME)).isEqualTo(6);

        var week = ranks.board(Scoreboards.Metric.RANK_POINTS, Scoreboards.Period.LAST_7_DAYS, 0, 20);
        assertThat(week.asOf()).isEqualTo(asOf);
        assertThat(week.periodStart()).isEqualTo(Instant.parse("2031-03-08T12:00:00Z"));
        assertThat(week.rows()).extracting(Scoreboards.Rank::alias).containsExactly(alias(learner));
        assertThat(ranks.board(Scoreboards.Metric.RANK_POINTS, Scoreboards.Period.THIS_MONTH, 0, 20).periodStart())
                .isEqualTo(Instant.parse("2031-03-01T00:00:00Z"));
        assertThat(ranks.board(Scoreboards.Metric.RANK_POINTS, Scoreboards.Period.ALL_TIME, 0, 20).periodStart()).isNull();
    }

    // V2-012: every metric resolves equal primaries through its documented tie-break chain and finally the
    // account UUID; ratios are compared unrounded; minimum samples are enforced; pages never overlap.
    @Test
    void everyMetricBreaksTiesDeterministicallyAndEnforcesMinimumSamples() {
        var set = quizSet(4);

        Instant jan = Instant.parse("2032-01-14T10:00:00Z");
        UUID r1 = ranked(set, jan, c(10, 10, 10, 10));
        UUID r2 = ranked(set, jan, c(10, 10, 10, 9));
        UUID r3 = ranked(set, jan, c(5, 10, 5, 5), c(5, 10, 5, 5));
        UUID r4 = ranked(set, jan.plusSeconds(3600), c(10, 10, 10, 10));
        UUID r5 = ranked(set, jan.plusSeconds(3600), c(10, 10, 10, 10));
        assertOrder("2032-01-15T00:00:00Z", Scoreboards.Metric.RANK_POINTS, concat(List.of(r3, r1), byUuid(r4, r5), List.of(r2)));

        Instant feb = Instant.parse("2032-02-14T10:00:00Z");
        UUID m1 = ranked(set, feb, c(5, 10, 1, 1), c(5, 10, 1, 1), c(5, 10, 1, 1));
        UUID m2 = ranked(set, feb, c(10, 10, 1, 1), c(10, 10, 1, 1), c(0, 10, 1, 0));
        UUID m3 = ranked(set, feb, c(10, 10, 1, 1), c(10, 10, 1, 1));
        UUID m4 = ranked(set, feb.plusSeconds(3600), c(5, 10, 1, 1), c(5, 10, 1, 1), c(5, 10, 1, 1));
        UUID m5 = ranked(set, feb.plusSeconds(3600), c(5, 10, 1, 1), c(5, 10, 1, 1), c(5, 10, 1, 1));
        assertOrder("2032-02-15T00:00:00Z", Scoreboards.Metric.MOST_QUIZZES, concat(List.of(m2, m1), byUuid(m4, m5), List.of(m3)));

        Instant mar = Instant.parse("2032-03-14T10:00:00Z");
        UUID a1 = ranked(set, mar, c(10, 10, 30, 10));
        UUID a2 = ranked(set, mar, c(10, 10, 30, 12));
        UUID a3 = ranked(set, mar, c(6, 10, 15, 5), c(6, 10, 15, 5));
        UUID a4 = ranked(set, mar, c(0, 10, 31, 0));
        UUID a5 = ranked(set, mar, c(10, 10, 30, 10));
        List<UUID> answered = concat(List.of(a4, a2, a3), byUuid(a1, a5));
        assertOrder("2032-03-15T00:00:00Z", Scoreboards.Metric.MOST_ANSWERED, answered);
        var marchRanks = new Scoreboards(jdbc, Clock.fixed(Instant.parse("2032-03-15T00:00:00Z"), ZoneOffset.UTC));
        var pages = new ArrayList<Scoreboards.Rank>();
        for (int page = 0; page < 3; page++) {
            var board = marchRanks.board(Scoreboards.Metric.MOST_ANSWERED, Scoreboards.Period.LAST_7_DAYS, page, 2);
            assertThat(board.total()).isEqualTo(5);
            pages.addAll(board.rows());
        }
        assertThat(pages).extracting(Scoreboards.Rank::rank).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(pages).extracting(Scoreboards.Rank::alias).containsExactlyElementsOf(answered.stream().map(this::alias).toList());
        assertThat(marchRanks.own(a3, Scoreboards.Metric.MOST_ANSWERED, Scoreboards.Period.LAST_7_DAYS).row()).isEqualTo(pages.get(2));

        Instant apr = Instant.parse("2032-04-14T10:00:00Z");
        UUID c1 = ranked(set, apr, c(10, 10, 40, 20));
        UUID c2 = ranked(set, apr, c(10, 10, 25, 20));
        UUID c3 = ranked(set, apr, c(10, 10, 20, 10), c(5, 10, 20, 10));
        UUID c4 = ranked(set, apr, c(0, 10, 100, 21));
        UUID c5 = ranked(set, apr, c(10, 10, 40, 20));
        assertOrder("2032-04-15T00:00:00Z", Scoreboards.Metric.MOST_CORRECT, concat(List.of(c4, c2, c3), byUuid(c1, c5)));

        Instant may = Instant.parse("2032-05-14T10:00:00Z");
        UUID b1 = ranked(set, may, c(5, 10, 7, 6), c(5, 10, 7, 6), c(5, 10, 6, 6));
        UUID b2 = ranked(set, may, c(5, 10, 14, 12), c(5, 10, 13, 12), c(5, 10, 13, 12));
        UUID b3 = ranked(set, may, c(10, 10, 7, 6), c(5, 10, 7, 6), c(5, 10, 6, 6));
        UUID b4 = ranked(set, may, c(10, 10, 7, 7), c(10, 10, 6, 6), c(10, 10, 6, 6));
        UUID b5 = ranked(set, may, c(10, 10, 15, 15), c(10, 10, 15, 15));
        UUID b6 = ranked(set, may, c(5, 10, 7, 7), c(5, 10, 7, 7), c(5, 10, 6, 6));
        // 20000/30000 and 6667/10000 both round to 66.67%; only an unrounded ratio ranks b8 first.
        UUID b7 = ranked(set, may, c(5, 10, 10000, 6667), c(5, 10, 10000, 6667), c(5, 10, 10000, 6666));
        UUID b8 = ranked(set, may, c(5, 10, 4000, 2667), c(5, 10, 3000, 2000), c(5, 10, 3000, 2000));
        var mayRanks = assertOrder("2032-05-15T00:00:00Z", Scoreboards.Metric.BEST_ACCURACY, List.of(b6, b2, b3, b1, b8, b7));
        for (UUID insufficient : List.of(b4, b5)) {
            assertThat(mayRanks.own(insufficient, Scoreboards.Metric.BEST_ACCURACY, Scoreboards.Period.LAST_7_DAYS).reason())
                    .isEqualTo(Scoreboards.Reason.INSUFFICIENT_SAMPLE);
        }

        Instant jun = Instant.parse("2032-06-14T10:00:00Z");
        UUID v1 = ranked(set, jun, c(8, 10, 1, 1), c(8, 10, 1, 1), c(8, 10, 1, 1));
        UUID v2 = ranked(set, jun, c(8, 10, 1, 1), c(8, 10, 1, 1), c(8, 10, 1, 1), c(8, 10, 1, 1));
        UUID v3 = ranked(set, jun, c(10, 10, 1, 1), c(10, 10, 1, 1));
        UUID v4 = ranked(set, jun, c(9, 10, 1, 1), c(9, 10, 1, 1), c(6, 10, 1, 1));
        UUID v5 = ranked(set, jun, c(10, 10, 1, 1), c(10, 10, 1, 1), c(9, 10, 1, 1));
        var juneRanks = assertOrder("2032-06-15T00:00:00Z", Scoreboards.Metric.BEST_AVERAGE, concat(List.of(v5, v2), byUuid(v1, v4)));
        assertThat(juneRanks.own(v3, Scoreboards.Metric.BEST_AVERAGE, Scoreboards.Period.LAST_7_DAYS).reason())
                .isEqualTo(Scoreboards.Reason.INSUFFICIENT_SAMPLE);
    }

    // V2-014: streaks count UTC calendar days of finalized completions; pending and abandoned attempts never
    // bridge a gap or award badges; each badge is awarded once exactly at its threshold.
    @Test
    void streaksFollowUtcDaysAndBadgesAwardOnceAtExactThresholds() {
        var quiz = quizSet(1).getFirst();
        UUID learner = student(false);
        completed(learner, quiz, "2031-05-01T23:59:59.999999Z", 1);
        completed(learner, quiz, "2031-05-02T00:00:00Z", 1);
        attempt(learner, quiz, Instant.parse("2031-05-03T08:00:00Z"), "SUBMITTED", "PENDING", 100, 2, 2);
        attempt(learner, quiz, Instant.parse("2031-05-03T09:00:00Z"), "ABANDONED", null, null, null, null);
        assertThat(badges(learner)).containsExactly("FIRST_QUIZ");

        completed(learner, quiz, "2031-05-03T12:00:00Z", 1);
        completed(learner, quiz, "2031-05-03T13:00:00Z", 1);
        assertThat(badges(learner)).containsExactlyInAnyOrder("FIRST_QUIZ", "THREE_DAY_STREAK");

        for (String day : List.of("05", "06", "07", "08")) {
            completed(learner, quiz, "2031-05-" + day + "T10:00:00Z", 1);
        }
        completed(learner, quiz, "2031-05-09T10:00:00Z", 1);
        assertThat(badges(learner)).doesNotContain("TEN_QUIZZES", "SEVEN_DAY_STREAK");
        completed(learner, quiz, "2031-05-09T11:00:00Z", 1);
        assertThat(badges(learner)).contains("TEN_QUIZZES").doesNotContain("HUNDRED_CORRECT");

        completed(learner, quiz, "2031-05-09T12:00:00Z", 89);
        assertThat(badges(learner)).doesNotContain("HUNDRED_CORRECT");
        completed(learner, quiz, "2031-05-09T13:00:00Z", 1);
        assertThat(badges(learner)).contains("HUNDRED_CORRECT");

        completed(learner, quiz, "2031-05-10T10:00:00Z", 1);
        assertThat(badges(learner)).doesNotContain("SEVEN_DAY_STREAK");
        completed(learner, quiz, "2031-05-11T10:00:00Z", 1);
        var awarded = achievements.list(learner);
        assertThat(awarded).extracting(Achievements.Award::code).containsExactlyInAnyOrder(
                "FIRST_QUIZ", "THREE_DAY_STREAK", "TEN_QUIZZES", "HUNDRED_CORRECT", "SEVEN_DAY_STREAK");
        assertThat(achievements.list(learner)).isEqualTo(awarded);
        assertThat(jdbc.sql("select count(*) from notifications where recipient_id = :id and type = 'ACHIEVEMENT_EARNED'")
                .param("id", learner).query(Long.class).single()).isEqualTo(awarded.size());

        var profile = new LearnerDtos.Profile(alias(learner), false, LearnerDtos.Goal.QUIZZES, 1);
        assertThat(progress(learner, profile, "2031-05-11T23:59:59.999999Z").streak()).isEqualTo(7);
        assertThat(progress(learner, profile, "2031-05-12T00:00:00Z").streak()).isEqualTo(7);
        assertThat(progress(learner, profile, "2031-05-13T00:00:00Z").streak()).isZero();
        assertThat(progress(learner, profile, "2031-05-04T12:00:00Z").streak()).isEqualTo(3);
        assertThat(progress(learner, profile, "2031-05-03T23:00:00Z").goalProgress()).isEqualTo(2);
    }

    // V2-009: the availability window is [availableFrom, availableUntil); code join never opens classroom-only
    // or moderated public quizzes; the password is checked on start but not on the public preview.
    @Test
    void joinWindowIsStartInclusiveEndExclusiveAndPasswordProtected() {
        Instant opens = Instant.parse("2031-09-01T08:00:00Z");
        Instant closes = Instant.parse("2031-09-01T09:00:00Z");
        var windowed = version(policy(QuizPolicy.Visibility.PUBLIC, opens, closes, false), false, null);
        assertUnavailable(windowed, opens.minus(1, ChronoUnit.MICROS));
        rules.requireJoin(windowed, opens, null, true);
        rules.requireJoin(windowed, closes.minus(1, ChronoUnit.MICROS), null, true);
        assertUnavailable(windowed, closes);
        rules.requireJoin(version(policy(QuizPolicy.Visibility.PUBLIC, opens, null, false), false, null),
                Instant.parse("2099-01-01T00:00:00Z"), null, true);
        assertUnavailable(version(policy(QuizPolicy.Visibility.UNLISTED, null, closes, false), false, null), closes);
        assertUnavailable(version(policy(QuizPolicy.Visibility.CLASSROOM, null, null, false), false, null), opens);
        assertUnavailable(version(policy(QuizPolicy.Visibility.PUBLIC, null, null, false), true, null), opens);

        var locked = version(policy(QuizPolicy.Visibility.UNLISTED, null, null, true), false, passwords.encode("Correct horse"));
        for (String wrong : new String[]{null, "Wrong horse", "x".repeat(73)}) {
            assertThatThrownBy(() -> rules.requireJoin(locked, opens, wrong, true)).isInstanceOf(BusinessRuleException.class);
        }
        rules.requireJoin(locked, opens, "Correct horse", true);
        rules.requireJoin(locked, opens, null, false);
    }

    // V2-009: a HARD close clips the timer, SOFT keeps it; account attempt limits apply per student in
    // assessment mode while guest display names are not identities; pools fix the denominator at draw time.
    @Test
    void closePolicyAttemptLimitAndPoolShapeEveryStart() {
        UUID teacher = register("Author");
        Instant closes = Instant.now().plusSeconds(300).truncatedTo(ChronoUnit.SECONDS);
        var hard = publish(teacher, 1, s -> {
            s.setTimeLimitSec(600);
            s.setAvailableUntil(closes);
            s.setClosePolicy(QuizPolicy.Close.HARD);
        });
        assertThat(play.start(hard.code(), "Hard close").expiresAt()).isEqualTo(closes);
        var soft = publish(teacher, 1, s -> {
            s.setTimeLimitSec(600);
            s.setAvailableUntil(closes);
            s.setClosePolicy(QuizPolicy.Close.SOFT);
        });
        var softStart = play.start(soft.code(), "Soft close");
        assertThat(softStart.expiresAt()).isEqualTo(softStart.serverTime().plusSeconds(600));

        var limited = publish(teacher, 1, s -> s.setAttemptLimit(1));
        UUID learner = student(false);
        play.startStudent(limited.code(), learner, null);
        assertThatThrownBy(() -> play.startStudent(limited.code(), learner, null)).isInstanceOf(ConflictException.class);
        play.startStudent(limited.code(), student(false), null);
        play.start(limited.code(), "Guest");
        play.start(limited.code(), "Guest");

        var pooled = publish(teacher, 5, s -> s.setPoolSize(3));
        var drawn = play.start(pooled.code(), "Pool");
        assertThat(drawn.questions()).hasSize(3).extracting(q -> q.id()).doesNotHaveDuplicates();
        assertThat(drawn.quiz().totalQuestions()).isEqualTo(3);
        assertThat(jdbc.sql("select max_points from attempts where id = :id").param("id", drawn.attemptId())
                .query(Integer.class).single()).isEqualTo(3);

        assertThatThrownBy(() -> publish(teacher, 1, s -> s.setReviewPolicy(QuizPolicy.Review.AFTER_CLOSE)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> publish(teacher, 1, s -> {
            s.setAvailableFrom(closes);
            s.setAvailableUntil(closes);
        })).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> publish(teacher, 2, s -> s.setPoolSize(3))).isInstanceOf(BusinessRuleException.class);
    }

    // V2-024: parallel page connections and implausibly fast first answers produce bounded advisory events;
    // a page reload, a disabled policy and normal pacing produce none, and grading is unaffected.
    @Test
    void presenceAndTimingSignalsStayAdvisoryBoundedAndOptIn() {
        UUID teacher = register("Author");
        var watched = publish(teacher, 6, s -> s.setIntegrityEnabled(true));
        var dual = play.start(watched.code(), "Two tabs").attemptId();
        var reload = play.start(watched.code(), "Reload").attemptId();
        var capped = play.start(watched.code(), "Many tabs").attemptId();
        var plain = play.start(publish(teacher, 1, null).code(), "Plain").attemptId();
        var clock = new MutableClock(Instant.now().plusSeconds(1).truncatedTo(ChronoUnit.MICROS));
        Instant base = clock.instant();
        var signals = new IntegrityEvents(jdbc, attemptRows, access, clock);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID replacement = UUID.randomUUID();

        heartbeat(signals, clock, base, dual, first);
        heartbeat(signals, clock, base.plusSeconds(1), dual, second);
        heartbeat(signals, clock, base.plusSeconds(20), dual, first);
        assertThat(events(dual)).containsExactly("DUPLICATE_CONNECTION");
        heartbeat(signals, clock, base.plusSeconds(40), dual, second);
        assertThat(events(dual)).containsExactly("DUPLICATE_CONNECTION");

        heartbeat(signals, clock, base, reload, first);
        heartbeat(signals, clock, base.plusSeconds(20), reload, first);
        heartbeat(signals, clock, base.plusSeconds(22), reload, replacement);
        heartbeat(signals, clock, base.plusSeconds(42), reload, replacement);
        heartbeat(signals, clock, base.plusSeconds(44), reload, replacement);
        assertThat(events(reload)).isEmpty();
        assertThat(jdbc.sql("select last_seen from attempt_presence where attempt_id = :id and connection_id = :c")
                .param("id", reload).param("c", replacement).query(OffsetDateTime.class).single().toInstant())
                .isEqualTo(base.plusSeconds(42));

        for (int i = 0; i < 5; i++) {
            heartbeat(signals, clock, base.plusSeconds(i), capped, UUID.randomUUID());
        }
        assertThat(jdbc.sql("select count(*) from attempt_presence where attempt_id = :id").param("id", capped)
                .query(Long.class).single()).isEqualTo(4);
        assertThatThrownBy(() -> heartbeat(signals, clock, base, plain, first)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> transactions.executeWithoutResult(status ->
                signals.heartbeat(UUID.randomUUID(), dual, new IntegrityEvents.Presence(first))))
                .isInstanceOf(ResourceNotFoundException.class);

        var timed = play.start(watched.code(), "Timing");
        var question = timed.questions().getFirst();
        UUID correct = question.options().stream().filter(choice -> choice.text().equals("A")).findFirst().orElseThrow().id();
        attempts.save(timed.attemptId(), timed.attemptId(), question.id(), correct);
        Instant observed = firstAnswered(timed.attemptId(), question.id());
        assertThat(observed).isNotNull();
        UUID other = question.options().stream().filter(choice -> !choice.id().equals(correct)).findFirst().orElseThrow().id();
        attempts.save(timed.attemptId(), timed.attemptId(), question.id(), other);
        attempts.save(timed.attemptId(), timed.attemptId(), question.id(), correct);
        assertThat(firstAnswered(timed.attemptId(), question.id())).isEqualTo(observed);

        spaceFirstAnswers(timed.attemptId(), base, 300, 300, 300, 300, 300);
        signals.observeTiming(timed.attemptId(), base.plusSeconds(2));
        signals.observeTiming(timed.attemptId(), base.plusSeconds(3));
        assertThat(events(timed.attemptId())).containsExactly("UNUSUAL_ANSWER_TIMING");
        assertThat(attempts.submit(timed.attemptId(), timed.attemptId()).score()).isEqualTo(1);

        var paced = play.start(watched.code(), "Paced").attemptId();
        spaceFirstAnswers(paced, base, 300, 300, 400, 300, 300);
        signals.observeTiming(paced, base.plusSeconds(2));
        var few = play.start(watched.code(), "Few").attemptId();
        spaceFirstAnswers(few, base, 100, 100, 100, 100);
        signals.observeTiming(few, base.plusSeconds(2));
        assertThat(events(paced)).isEmpty();
        assertThat(events(few)).isEmpty();

        var unwatched = play.start(publish(teacher, 1, null).code(), "Unwatched");
        var plainQuestion = unwatched.questions().getFirst();
        attempts.save(unwatched.attemptId(), unwatched.attemptId(), plainQuestion.id(), plainQuestion.options().getFirst().id());
        assertThat(firstAnswered(unwatched.attemptId(), plainQuestion.id())).isNull();
    }

    // V2-009: with AFTER_CLOSE review the result keeps its score but withholds every answer key until the published
    // closing time; once that time has passed the same result releases the review and the score is unchanged.
    @Test
    void delayedReviewWithholdsAnswerKeysUntilTheQuizCloses() {
        UUID teacher = register("Author");
        Instant closes = Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.SECONDS);
        var quiz = publish(teacher, 2, s -> {
            s.setAvailableUntil(closes);
            s.setReviewPolicy(QuizPolicy.Review.AFTER_CLOSE);
        });
        var started = play.start(quiz.code(), "Reviewer");
        UUID id = started.attemptId();
        for (var question : started.questions()) {
            String pick = question.position() == 1 ? "A" : "B";
            attempts.save(id, id, question.id(), question.options().stream().filter(o -> o.text().equals(pick)).findFirst().orElseThrow().id());
        }
        var submitted = attempts.submit(id, id);
        assertThat(submitted.score()).isEqualTo(1);
        assertThat(submitted.review()).isNull();
        assertThat(submitted.reviewReleaseAt()).isEqualTo(closes);
        var hidden = attempts.result(id, id);
        assertThat(hidden.review()).isNull();
        assertThat(hidden.percent()).isEqualByComparingTo("50");

        Instant closed = Instant.now().minusSeconds(1).truncatedTo(ChronoUnit.SECONDS);
        jdbc.sql("update quiz_versions set product_settings = jsonb_set(product_settings, '{availableUntil}', to_jsonb(cast(:at as text))) where id = :id")
                .param("at", closed.toString()).param("id", quiz.versionId()).update();
        var released = attempts.result(id, id);
        assertThat(released.reviewReleaseAt()).isEqualTo(closed);
        assertThat(released.review()).hasSize(2).allSatisfy(item -> assertThat(item.correctOptionId()).isNotNull());
        assertThat(released.review()).extracting(AttemptDtos.Review::correct).containsExactlyInAnyOrder(true, false);
        assertThat(released.score()).isEqualTo(1);
        assertThat(released.percent()).isEqualByComparingTo("50");
    }

    // V2-004: duration buckets split exactly at 300 and 900 seconds; untimed quizzes form their own bucket and
    // combine with the question-type filter on the current public version.
    @Test
    void catalogDurationBucketsSplitExactlyAtFiveAndFifteenMinutes() {
        UUID teacher = register("Author");
        String prefix = "Duration " + UUID.randomUUID().toString().substring(0, 8);
        for (Integer seconds : new Integer[]{300, 301, 900, 901, null}) {
            publish(teacher, 1, s -> {
                s.setTitle(prefix + " " + (seconds == null ? "untimed" : seconds));
                s.setVisibility(QuizPolicy.Visibility.PUBLIC);
                s.setTimeLimitSec(seconds);
            });
        }
        assertThat(catalogTitles(prefix, CatalogReader.Duration.SHORT, "")).containsExactly(prefix + " 300");
        assertThat(catalogTitles(prefix, CatalogReader.Duration.MEDIUM, "")).containsExactly(prefix + " 301", prefix + " 900");
        assertThat(catalogTitles(prefix, CatalogReader.Duration.LONG, "")).containsExactly(prefix + " 901");
        assertThat(catalogTitles(prefix, CatalogReader.Duration.UNTIMED, "")).containsExactly(prefix + " untimed");
        assertThat(catalogTitles(prefix, CatalogReader.Duration.MEDIUM, "SINGLE_CHOICE")).hasSize(2);
        assertThat(catalogTitles(prefix, CatalogReader.Duration.MEDIUM, "NUMERIC")).isEmpty();
        assertThat(catalogTitles(prefix, null, "")).hasSize(5);
    }

    // V2-011: one record per logical quiz across versions; the best finalized percent wins, an earlier finish breaks
    // ties, then the attempt id; pending and abandoned attempts never become records.
    @Test
    void personalRecordsKeepTheBestFinalizedAttemptPerLogicalQuiz() {
        UUID teacher = register("Author");
        var first = publish(teacher, 1, null);
        var draft = versions.draft(teacher, first.quizId());
        var second = versions.publish(teacher, first.quizId(), draft.revision());
        var secondVersion = new Published(first.quizId(), second.versionId(), second.code());
        var other = publish(teacher, 1, null);
        UUID learner = student(false);
        attempt(learner, first, Instant.parse("2031-06-01T10:00:00Z"), "SUBMITTED", "FINALIZED", 1, 1, 2);
        UUID earlierBest = attempt(learner, first, Instant.parse("2031-06-02T10:00:00Z"), "SUBMITTED", "FINALIZED", 2, 2, 2);
        attempt(learner, secondVersion, Instant.parse("2031-06-03T10:00:00Z"), "SUBMITTED", "FINALIZED", 2, 2, 2);
        attempt(learner, secondVersion, Instant.parse("2031-06-01T00:00:00Z"), "SUBMITTED", "PENDING", 2, 2, 2);
        attempt(learner, first, Instant.parse("2031-05-31T00:00:00Z"), "ABANDONED", null, null, null, null);
        Instant same = Instant.parse("2031-06-04T10:00:00Z");
        UUID tiedA = attempt(learner, other, same, "SUBMITTED", "FINALIZED", 1, 1, 1);
        UUID tiedB = attempt(learner, other, same, "SUBMITTED", "FINALIZED", 1, 1, 1);

        var records = learning.records(learner, 0, 20).getContent();
        assertThat(records).hasSize(2);
        var best = records.stream().filter(item -> item.quizId().equals(first.quizId())).findFirst().orElseThrow();
        assertThat(best.attemptId()).isEqualTo(earlierBest);
        assertThat(best.versionNumber()).isEqualTo(1);
        assertThat(best.percent()).isEqualByComparingTo("100");
        var tied = records.stream().filter(item -> item.quizId().equals(other.quizId())).findFirst().orElseThrow();
        assertThat(tied.attemptId()).isEqualTo(byUuid(tiedA, tiedB).getFirst());
        assertThat(learning.records(student(false), 0, 20).getContent()).isEmpty();
    }

    private List<String> catalogTitles(String prefix, CatalogReader.Duration duration, String type) {
        var filter = new CatalogReader.Filter(prefix, "", "", "", "", "", LearnerDtos.Sort.title, duration, type);
        return catalog.list(filter, 0, 20).getContent().stream().map(LearnerDtos.CatalogQuiz::title).toList();
    }

    private void heartbeat(IntegrityEvents signals, MutableClock clock, Instant at, UUID attempt, UUID connection) {
        clock.set(at);
        transactions.executeWithoutResult(status -> signals.heartbeat(attempt, attempt, new IntegrityEvents.Presence(connection)));
    }

    private List<String> events(UUID attempt) {
        return jdbc.sql("select event_type from attempt_events where attempt_id = :id order by occurred_at, event_type")
                .param("id", attempt).query(String.class).list();
    }

    private Instant firstAnswered(UUID attempt, UUID question) {
        return jdbc.sql("select first_answered_at from attempt_answers where attempt_id = :id and question_id = :q")
                .param("id", attempt).param("q", question).query(OffsetDateTime.class).optional()
                .map(OffsetDateTime::toInstant).orElse(null);
    }

    /** Sets server-observed first-answer instants on consecutive questions using the given gaps in milliseconds. */
    private void spaceFirstAnswers(UUID attempt, Instant start, long... gaps) {
        var ids = jdbc.sql("select question_id from attempt_answers where attempt_id = :id order by question_position")
                .param("id", attempt).query(UUID.class).list();
        jdbc.sql("update attempt_answers set first_answered_at = null where attempt_id = :id").param("id", attempt).update();
        Instant at = start;
        for (int i = 0; i <= gaps.length; i++) {
            jdbc.sql("update attempt_answers set first_answered_at = :at where attempt_id = :id and question_id = :q")
                    .param("at", at.atOffset(ZoneOffset.UTC)).param("id", attempt).param("q", ids.get(i)).update();
            if (i < gaps.length) {
                at = at.plusMillis(gaps[i]);
            }
        }
    }

    private Scoreboards assertOrder(String asOf, Scoreboards.Metric metric, List<UUID> expected) {
        var ranks = new Scoreboards(jdbc, Clock.fixed(Instant.parse(asOf), ZoneOffset.UTC));
        var board = ranks.board(metric, Scoreboards.Period.LAST_7_DAYS, 0, 100);
        assertThat(board.total()).as(metric + " total").isEqualTo(expected.size());
        assertThat(board.rows()).as(metric + " order").extracting(Scoreboards.Rank::alias)
                .containsExactlyElementsOf(expected.stream().map(this::alias).toList());
        return ranks;
    }

    private long ownQuizzes(Scoreboards ranks, UUID learner, Scoreboards.Period period) {
        return ranks.own(learner, Scoreboards.Metric.MOST_QUIZZES, period).row().quizzes();
    }

    private static int[] c(int earned, int max, int answered, int correct) {
        return new int[]{earned, max, answered, correct};
    }

    /** Creates an opted-in learner whose credits on distinct quizzes all finish at {@code at} or just before it. */
    private UUID ranked(List<Published> set, Instant at, int[]... credits) {
        UUID learner = student(true);
        for (int i = 0; i < credits.length; i++) {
            int[] value = credits[i];
            credit(learner, set.get(i), at.minusSeconds(i), value[0], value[1], value[2], value[3]);
        }
        return learner;
    }

    private void credit(UUID learner, Published quiz, Instant finished, int earned, int max, int answered, int correct) {
        UUID attempt = attempt(learner, quiz, finished, "SUBMITTED", "FINALIZED", 0, earned, max);
        jdbc.sql("""
                insert into ranked_credits (student_id, quiz_id, attempt_id, earned_points, max_points, answered, correct, finished_at)
                values (:student, :quiz, :attempt, :earned, :max, :answered, :correct, :finished)
                """).param("student", learner).param("quiz", quiz.quizId()).param("attempt", attempt)
                .param("earned", BigDecimal.valueOf(earned)).param("max", max).param("answered", answered)
                .param("correct", correct).param("finished", finished.atOffset(ZoneOffset.UTC)).update();
    }

    private void completed(UUID learner, Published quiz, String finished, int correct) {
        attempt(learner, quiz, Instant.parse(finished), "SUBMITTED", "FINALIZED", correct, 1, 2);
    }

    /** Inserts a historical account attempt directly so that UTC boundaries can be placed to the microsecond. */
    private UUID attempt(UUID learner, Published quiz, Instant finished, String status, String grading,
                         Integer score, Integer earned, Integer max) {
        UUID id = UUID.randomUUID();
        boolean graded = score != null;
        jdbc.sql("""
                insert into attempts (id, quiz_version_id, player_name, access_token_hash, access_expires_at, status, score,
                    total_questions, duration_sec, started_at, finished_at, student_id, grading_status, earned_points, max_points)
                values (:id, :version, 'Boundary fixture', :hash, :finished + interval '7 days', cast(:status as attempt_status),
                    :score, 100, :duration, :finished - interval '1 minute', :finished, :student, :grading, :earned, :max)
                """).param("id", id).param("version", quiz.versionId())
                .param("hash", UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""))
                .param("finished", finished.atOffset(ZoneOffset.UTC)).param("status", status)
                .param("score", score, Types.INTEGER).param("duration", graded ? 60 : null, Types.INTEGER)
                .param("student", learner).param("grading", grading, Types.VARCHAR)
                .param("earned", earned == null ? null : BigDecimal.valueOf(earned), Types.NUMERIC)
                .param("max", max, Types.INTEGER).update();
        return id;
    }

    private List<String> badges(UUID learner) {
        return achievements.list(learner).stream().map(Achievements.Award::code).toList();
    }

    private LearnerDtos.Progress progress(UUID learner, LearnerDtos.Profile profile, String asOf) {
        return learning.progress(learner, 30, Instant.parse(asOf).atOffset(ZoneOffset.UTC), profile, null, null);
    }

    private List<Published> quizSet(int count) {
        UUID teacher = register("Author");
        var set = new ArrayList<Published>();
        for (int i = 0; i < count; i++) {
            set.add(publish(teacher, 1, null));
        }
        return set;
    }

    private Published publish(UUID teacher, int count, Consumer<QuizDtos.PatchDraft> configure) {
        var quiz = quizzes.create(teacher, new QuizDtos.CreateQuiz("Boundary " + UUID.randomUUID(), null, "Boundaries"));
        int revision = 0;
        if (configure != null) {
            var settings = new QuizDtos.PatchDraft();
            settings.setRevision(0);
            configure.accept(settings);
            revision = quizzes.patch(teacher, quiz.id(), settings).revision();
        }
        for (int i = 0; i < count; i++) {
            revision = questions.create(teacher, quiz.id(), new QuizDtos.QuestionInput("Question " + i, null, OPTIONS, revision)).revision();
        }
        var published = versions.publish(teacher, quiz.id(), revision);
        return new Published(quiz.id(), published.versionId(), published.code());
    }

    private static QuizPolicy policy(QuizPolicy.Visibility visibility, Instant opens, Instant closes, boolean password) {
        return new QuizPolicy(visibility, QuizPolicy.Mode.ASSESSMENT, QuizPolicy.Difficulty.MEDIUM, "EN",
                opens == null ? null : opens.toString(), closes == null ? null : closes.toString(), QuizPolicy.Review.NEVER,
                QuizPolicy.Close.SOFT, null, null, null, false, false, false, List.of(), password, false);
    }

    private static QuizVersion version(QuizPolicy policy, boolean moderated, String passwordHash) {
        var quiz = new Quiz();
        quiz.setPublicHidden(moderated);
        var version = new QuizVersion();
        version.setQuiz(quiz);
        version.setProductSettings(policy);
        version.setAccessPasswordHash(passwordHash);
        return version;
    }

    private void assertUnavailable(QuizVersion version, Instant at) {
        assertThatThrownBy(() -> rules.requireJoin(version, at, null, false)).isInstanceOf(ResourceNotFoundException.class);
    }

    private static List<UUID> byUuid(UUID... ids) {
        // PostgreSQL orders uuid values bytewise, which matches the lowercase textual order.
        return Stream.of(ids).sorted(Comparator.comparing(UUID::toString)).toList();
    }

    @SafeVarargs
    private static List<UUID> concat(List<UUID>... parts) {
        return Stream.of(parts).flatMap(List::stream).toList();
    }

    private String alias(UUID learner) {
        return "Rank-" + learner.toString().substring(0, 12);
    }

    private UUID student(boolean optIn) {
        UUID id = register("Learner");
        jdbc.sql("update users set role = 'STUDENT' where id = :id").param("id", id).update();
        profiles.create(id);
        profiles.update(id, new LearnerDtos.Profile(alias(id), optIn, LearnerDtos.Goal.QUIZZES, 1));
        return id;
    }

    private UUID register(String name) {
        return auth.register(new RegisterRequestDto(name, UUID.randomUUID() + "@example.test", "Strong-fixture-password")).id();
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        void set(Instant value) {
            now = value;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
