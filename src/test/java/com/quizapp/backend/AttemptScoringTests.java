package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.exception.BusinessRuleException;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@AutoConfigureMockMvc
class AttemptScoringTests extends PostgresTestSupport {
    @Autowired AuthService auth;
    @Autowired QuizService quizzes;
    @Autowired QuestionService questions;
    @Autowired QuizVersionService versions;
    @Autowired PlayService play;
    @Autowired AttemptService attempts;
    @Autowired AttemptRepository stored;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;

    @Test
    void concurrentDuplicateSubmitsReturnTheSameScoreAndReview() throws Exception {
        Fixture fixture = fixture(false);
        UUID id = play.start(fixture.code(), "Guest").attemptId();
        assertThatThrownBy(() -> attempts.submit(id, id)).isInstanceOf(BusinessRuleException.class);
        attempts.save(id, id, fixture.first().id(), fixture.first().options().getFirst().id());
        attempts.save(id, id, fixture.second().id(), fixture.second().options().get(1).id());

        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return attempts.submit(id, id);
            });
            var second = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return attempts.submit(id, id);
            });
            var result = first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(result);
            assertThat(result.status()).isEqualTo(AttemptStatus.SUBMITTED);
            assertThat(result.score()).isEqualTo(1);
            assertThat(result.percent()).isEqualByComparingTo("50.00");
            assertThat(result.correctCount()).isEqualTo(1);
            assertThat(result.incorrectCount()).isEqualTo(1);
            assertThat(result.unansweredCount()).isZero();
            assertThat(result.review().getFirst().correctOptionId()).isEqualTo(fixture.first().options().getFirst().id());
        }
    }

    @Test
    void expiredSaveIsRejectedAndPersistsTimeoutWithUnansweredQuestions() {
        Fixture fixture = fixture(true);
        UUID id = play.start(fixture.code(), "Guest").attemptId();
        attempts.save(id, id, fixture.first().id(), fixture.first().options().getFirst().id());
        Instant deadline = pastDeadline(id);

        assertThatThrownBy(() -> attempts.save(id, id, fixture.second().id(), fixture.second().options().getFirst().id()))
                .isInstanceOf(ConflictException.class);
        assertThat(stored.findById(id).orElseThrow().getStatus()).isEqualTo(AttemptStatus.TIMED_OUT);
        var result = attempts.result(id, id);
        assertThat(result.score()).isEqualTo(1);
        assertThat(result.unansweredCount()).isEqualTo(1);
        assertThat(result.durationSec()).isEqualTo(30);
        assertThat(result.finishedAt()).isEqualTo(deadline);
        assertThat(result.review()).isNull();
    }

    @Test
    void workerFinalizesTimedAttemptsAndAbandonsOldUntimedAttempts() {
        UUID timed = play.start(fixture(true).code(), "Guest").attemptId();
        pastDeadline(timed);
        UUID untimed = play.start(fixture(false).code(), "Guest").attemptId();
        jdbc.update("update attempts set started_at = now() - interval '25 hours' where id = ?", untimed);

        attempts.expireDue();
        assertThat(stored.findById(timed).orElseThrow().getStatus()).isEqualTo(AttemptStatus.TIMED_OUT);
        assertThat(stored.findById(untimed).orElseThrow().getStatus()).isEqualTo(AttemptStatus.ABANDONED);
        assertThatThrownBy(() -> attempts.result(untimed, untimed)).isInstanceOf(ConflictException.class);
    }

    private Instant pastDeadline(UUID id) {
        Instant deadline = clock.instant().minusSeconds(1).truncatedTo(ChronoUnit.MICROS);
        jdbc.update("update attempts set started_at = ?, expires_at = ? where id = ?",
                Timestamp.from(deadline.minusSeconds(30)), Timestamp.from(deadline), id);
        return deadline;
    }

    private Fixture fixture(boolean timed) {
        UUID owner = auth.register(new RegisterRequestDto("Teacher", UUID.randomUUID() + "@example.test",
                "A-strong-test-password")).id();
        UUID quiz = quizzes.create(owner, new QuizDtos.CreateQuiz("Scoring", null, "QA")).id();
        int revision = 0;
        if (timed) {
            var patch = new QuizDtos.PatchDraft();
            patch.setRevision(revision);
            patch.setTimeLimitSec(30);
            patch.setShowAnswerReview(false);
            revision = quizzes.patch(owner, quiz, patch).revision();
        }
        var first = questions.create(owner, quiz, question("First", revision));
        var second = questions.create(owner, quiz, question("Second", first.revision()));
        return new Fixture(versions.publish(owner, quiz, second.revision()).code(), first.question(), second.question());
    }

    private static QuizDtos.QuestionInput question(String text, int revision) {
        return new QuizDtos.QuestionInput(text, "Explanation", List.of(new QuizDtos.OptionInput("A", true),
                new QuizDtos.OptionInput("B", false), new QuizDtos.OptionInput("C", false),
                new QuizDtos.OptionInput("D", false)), revision);
    }

    private record Fixture(String code, QuizDtos.QuestionView first, QuizDtos.QuestionView second) {
    }
}
