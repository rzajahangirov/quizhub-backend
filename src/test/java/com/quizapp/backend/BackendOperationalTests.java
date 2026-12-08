package com.quizapp.backend;

import com.quizapp.backend.dtos.auth.request.RegisterRequestDto;
import com.quizapp.backend.dtos.quiz.QuizDtos;
import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.exception.ResourceNotFoundException;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.Container.ExecResult;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BackendOperationalTests extends PostgresTestSupport {
    @Autowired AuthService auth;
    @Autowired QuizService quizzes;
    @Autowired QuizVersionService versions;
    @Autowired QuestionService questions;
    @Autowired PlayService play;
    @Autowired AttemptService attempts;
    @Autowired AttemptRepository stored;
    @Autowired MockMvc mvc;
    @Autowired TransactionTemplate transactions;

    @Test
    void startsSavesAndSubmitsThirtyParallelAttemptsAndRestoresTheirBackup() throws Exception {
        UUID teacher = auth.register(new RegisterRequestDto("Teacher", UUID.randomUUID() + "@example.test",
                "A-strong-test-password")).id();
        UUID quiz = quizzes.create(teacher, new QuizDtos.CreateQuiz("Concurrent quiz", null, "QA")).id();
        var question = questions.create(teacher, quiz, new QuizDtos.QuestionInput("Question", null, List.of(
                new QuizDtos.OptionInput("A", true), new QuizDtos.OptionInput("B", false),
                new QuizDtos.OptionInput("C", false), new QuizDtos.OptionInput("D", false)), 0)).question();
        var published = versions.publish(teacher, quiz, 1);
        UUID correctOption = question.options().getFirst().id();

        int clients = 30;
        var completed = new ArrayList<Completed>();
        var barrier = new CyclicBarrier(clients);
        try (var executor = Executors.newFixedThreadPool(clients)) {
            var futures = new ArrayList<Future<Completed>>();
            for (int index = 0; index < clients; index++) {
                final String player = "Guest " + index;
                futures.add(executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    long started = System.nanoTime();
                    UUID id = play.start(published.code(), player).attemptId();
                    attempts.save(id, id, question.id(), correctOption);
                    var result = attempts.submit(id, id);
                    return new Completed(id, result.score(), System.nanoTime() - started);
                }));
            }
            for (var future : futures) {
                completed.add(future.get(30, TimeUnit.SECONDS));
            }
        }

        assertThat(completed).extracting(Completed::score).containsOnly(1);
        var saved = stored.findAllById(completed.stream().map(Completed::id).toList());
        assertThat(saved).hasSize(clients).allMatch(row -> row.getStatus() == AttemptStatus.SUBMITTED);
        var sorted = completed.stream().mapToLong(Completed::nanos).sorted().toArray();
        long p95 = TimeUnit.NANOSECONDS.toMillis(sorted[(int) Math.ceil(clients * 0.95) - 1]);
        System.out.printf("Local p95 for start, save, and submit combined: %d ms%n", p95);

        var db = database();
        String archive = "/tmp/quizhub-test.dump";
        String restoredDb = "quizhub_restore_" + UUID.randomUUID().toString().substring(0, 8);
        expectSuccess(db.execInContainer("pg_dump", "-U", db.getUsername(), "-Fc", "-f", archive, db.getDatabaseName()));
        expectSuccess(db.execInContainer("createdb", "-U", db.getUsername(), restoredDb));
        expectSuccess(db.execInContainer("pg_restore", "-U", db.getUsername(), "--exit-on-error", "--no-owner",
                "-d", restoredDb, archive));
        var restored = db.execInContainer("psql", "-X", "-At", "-U", db.getUsername(), "-d", restoredDb, "-c",
                "select count(*) from attempts a join attempt_answers aa on aa.attempt_id=a.id"
                        + " where a.status='SUBMITTED' and a.score=1 and aa.is_correct=true"
                        + " and a.quiz_version_id='" + published.versionId() + "'");
        expectSuccess(restored);
        assertThat(restored.getStdout().strip()).isEqualTo("30");
    }

    @Test
    void exposesOnlyTheConfiguredPublicHealthChecks() throws Exception {
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void documentsPublicTeacherGuestAndCookieSecuritySeparately() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/play/{code}'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/quizzes'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/attempts/{id}'].get.security[0].attemptBearer").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/auth/refresh'].post.security[0].refreshCookie").isArray());
    }

    @Test
    void concurrentStartWaitsForArchiveAndRejectsTheArchivedQuiz() throws Exception {
        UUID teacher = auth.register(new RegisterRequestDto("Teacher", UUID.randomUUID() + "@example.test",
                "A-strong-test-password")).id();
        UUID quiz = quizzes.create(teacher, new QuizDtos.CreateQuiz("Archive race", null, "QA")).id();
        questions.create(teacher, quiz, new QuizDtos.QuestionInput("Question", null, List.of(
                new QuizDtos.OptionInput("A", true), new QuizDtos.OptionInput("B", false),
                new QuizDtos.OptionInput("C", false), new QuizDtos.OptionInput("D", false)), 0));
        String code = versions.publish(teacher, quiz, 1).code();

        var archived = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var archive = executor.submit(() -> transactions.executeWithoutResult(status -> {
                versions.archive(teacher, quiz);
                archived.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Archive lock was not released");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
            }));
            try {
                assertThat(archived.await(5, TimeUnit.SECONDS)).isTrue();
                var start = executor.submit(() -> play.start(code, "Guest"));
                assertThatThrownBy(() -> start.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                release.countDown();
                archive.get(5, TimeUnit.SECONDS);
                assertThatThrownBy(() -> start.get(5, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                        .hasCauseInstanceOf(ResourceNotFoundException.class);
            } finally {
                release.countDown();
            }
        }
    }

    private static void expectSuccess(ExecResult result) {
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    }

    private record Completed(UUID id, int score, long nanos) {
    }
}
